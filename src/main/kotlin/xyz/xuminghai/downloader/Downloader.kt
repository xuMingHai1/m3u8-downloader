// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import xyz.xuminghai.downloader.download.DownloadControl
import xyz.xuminghai.downloader.download.DownloadRequest
import xyz.xuminghai.downloader.download.DownloadSession
import xyz.xuminghai.downloader.logging.Event
import xyz.xuminghai.downloader.logging.TaskLog
import xyz.xuminghai.downloader.media.Ffmpeg
import xyz.xuminghai.downloader.media.ffmpegExecutable
import xyz.xuminghai.downloader.network.httpClient
import java.io.IOException
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong

class Downloader(private val ffmpeg: String = ffmpegExecutable()) {
    private val running = Mutex()
    private val log = TaskLog(ids.incrementAndGet())
    internal val id get() = log.id
    private val control = DownloadControl(log)
    val state = control.state

    fun reset() {
        if (!running.tryLock()) return
        try {
            control.reset()
        } finally {
            running.unlock()
        }
    }

    fun setPaused(paused: Boolean) = control.setPaused(paused)
    internal fun retry() = control.retry()
    internal fun select(index: Int) = control.select(index)
    internal fun save() = control.save()

    suspend fun download(url: String, target: Path, proxy: String = "") =
        download(DownloadRequest(url, target.toAbsolutePath(), proxy), null)

    internal suspend fun download(request: DownloadRequest, pool: DownloadPool?) {
        check(running.tryLock()) { "下载任务正在运行" }
        try {
            control.reset()
            if (pool != null) {
                control.show(DownloadState.Queued)
                log.event(Event.QUEUED)
            }
            DownloadSession(request, control, log, Ffmpeg(ffmpeg, log), pool?.slots) {
                httpClient(request.proxy, pool?.meter, log)
            }.run()
        } catch (e: CancellationException) {
            if (!state.value.isFinished) {
                control.show(DownloadState.Cancelled)
                log.event(Event.CANCELLED)
            }
            throw e
        } catch (e: Exception) {
            log.failure(Event.FAILED, e)
            control.show(DownloadState.Failed(e.userMessage()))
        } finally {
            running.unlock()
        }
    }

    private companion object {
        val ids = AtomicLong()
    }
}

private fun Exception.userMessage() = when (this) {
    is DownloadFailure, is PlaylistException -> message.orEmpty()
    is IllegalArgumentException -> "请检查播放列表地址和保存路径"
    is CharacterCodingException -> "播放列表不是有效的 UTF-8 文本"
    is IOException -> "文件操作失败，请检查保存目录和磁盘空间"
    else -> "下载失败（${javaClass.simpleName}）"
}
