// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.PlaylistDocument
import xyz.xuminghai.downloader.Segment
import xyz.xuminghai.downloader.TransferMeter
import xyz.xuminghai.downloader.download.MediaSource
import xyz.xuminghai.downloader.download.validateAddress
import xyz.xuminghai.downloader.logging.Resource
import xyz.xuminghai.downloader.logging.TaskLog
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import java.util.zip.InflaterInputStream
import kotlin.time.Duration.Companion.milliseconds

// 每轮下载共享一个连接池，所有分片协程结束后再释放。
internal class DownloadHttpClient(
    private val client: OkHttpClient,
    private val meter: TransferMeter?,
    val log: TaskLog
) : MediaSource {
    override suspend fun playlist(uri: URI): PlaylistDocument = fetch(uri) { base, stream ->
        val limit = 8 * 1024 * 1024
        val data = stream.readNBytes(limit + 1)
        if (data.size > limit) throw DownloadFailure("播放列表超过 8 MiB")
        PlaylistDocument(base, data)
    }

    override suspend fun key(uri: URI): ByteArray = fetch(uri, Resource.KEY) { _, stream ->
        stream.readNBytes(17).also {
            if (it.size != 16) throw DownloadFailure("AES-128 密钥长度错误")
        }
    }

    override suspend fun segment(uri: URI, destination: Path, segment: Segment, key: ByteArray?) {
        if (key == null) return downloadSegment(uri, destination)
        fetch(uri, Resource.SEGMENT) { _, stream ->
            decrypt(stream, key, segment).use { input ->
                Files.newOutputStream(destination).use { input.copyTo(it) }
            }
        }
    }

    fun body(response: Response): InputStream {
        val stream = response.body.byteStream()
        return meter?.track(stream) ?: stream
    }

    override fun close() {
        client.connectionPool.evictAll()
        client.dispatcher.executorService.shutdown()
    }

    // 在 IO 线程同步消费响应，取消时关闭连接，等待读写退出后才允许清理临时目录。
    suspend fun <T> execute(request: Request, read: (Response) -> T): T = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(request)
            continuation.invokeOnCancellation { call.cancel() }
            continuation.resumeWith(runCatching { call.execute().use(read) })
        }
    }
}

internal suspend fun <T> DownloadHttpClient.fetch(
    uri: URI,
    resource: Resource = Resource.PLAYLIST,
    read: (URI, InputStream) -> T
): T = request(uri, resource, { header("Accept-Encoding", "gzip, deflate") }) { response ->
    if (response.code != 200) throw DownloadFailure("服务器返回了意外的部分内容")
    val body = body(response)
    val decoded = when ((response.header("Content-Encoding") ?: "identity").lowercase()) {
        "identity" -> body
        "gzip" -> GZIPInputStream(body)
        "deflate" -> InflaterInputStream(body)
        else -> throw DownloadFailure("服务器返回了不支持的压缩格式")
    }
    decoded.use { read(response.request.url.toUri(), it) }
}

internal suspend fun <T> DownloadHttpClient.request(
    uri: URI,
    resource: Resource,
    configure: Request.Builder.() -> Unit,
    read: (Response) -> T
): T {
    validateAddress(uri)
    for (attempt in 1..MAX_ATTEMPTS) {
        var status = 0
        try {
            val request = Request.Builder().url(uri.toURL()).apply(configure).build()
            return execute(request) { response ->
                status = response.code
                when (val code = status) {
                    200, 206 -> read(response)
                    416 if request.header("Range") != null -> read(response)
                    408, 429, in 500..599 -> throw RetryableStatus(code)
                    else -> throw DownloadFailure("服务器返回 HTTP $code")
                }
            }
        } catch (e: DownloadFailure) {
            log.http(resource, attempt, status.takeIf { it > 0 }, retry = false, e)
            throw e
        } catch (e: IOException) {
            currentCoroutineContext().ensureActive()
            log.http(resource, attempt, status.takeIf { it > 0 }, attempt < MAX_ATTEMPTS, e)
            if (attempt == MAX_ATTEMPTS) {
                val reason = when (e) {
                    is RetryableStatus -> "服务器返回 HTTP ${e.code}"
                    is InterruptedIOException -> "请求超时"
                    else -> "网络或文件读写失败，已重试两次"
                }
                throw DownloadFailure(reason, retryable = true)
            }
        }
        delay((500L shl (attempt - 1)).milliseconds)
    }
    error("重试次数异常")
}

private const val MAX_ATTEMPTS = 3

private class RetryableStatus(val code: Int) : IOException()
