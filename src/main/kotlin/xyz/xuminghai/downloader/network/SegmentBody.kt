// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.network

import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.Segment
import xyz.xuminghai.downloader.logging.Resource
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.APPEND
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec

internal fun decrypt(input: InputStream, key: ByteArray, segment: Segment): InputStream {
    val iv = segment.initializationVector()
    val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
    cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
    return CipherInputStream(input, cipher)
}

private val strongETag = Regex("\"[!#-~]*\"")

// 仅对具有强 ETag 的未加密分片续传，避免拼接不同版本的数据。
internal suspend fun DownloadHttpClient.downloadSegment(uri: URI, path: Path) {
    var validator: String? = null
    var offset = 0L
    var source: URI? = null
    var expectedSize = -1L
    request(uri, Resource.SEGMENT, {
        header("Accept-Encoding", "identity")
        offset = if (validator != null && Files.exists(path)) Files.size(path) else 0L
        if (offset > 0) {
            header("Range", "bytes=$offset-")
            header("If-Range", requireNotNull(validator))
        }
    }) { response ->
        if (response.code == 416) {
            validator = null
            throw IOException("分片范围失效")
        }
        val tag = response.header("ETag")
        val length = response.body.contentLength()
        if (!(response.header("Content-Encoding") ?: "identity").equals("identity", true)) {
            throw DownloadFailure("分片编码不支持范围传输")
        }
        if (response.code == 206) {
            val range = response.header("Content-Range").orEmpty()
            val total = range.substringAfterLast('/').toLongOrNull()
            if (offset == 0L || source != response.request.url.toUri() || (tag != null && tag != validator) ||
                total == null || total <= offset || range != "bytes $offset-${total - 1}/$total" ||
                (expectedSize >= 0 && total != expectedSize) || (length >= 0 && length != total - offset)
            ) {
                validator = null
                throw IOException("分片范围不匹配")
            }
            expectedSize = total
            Files.newOutputStream(path, APPEND).use { body(response).copyTo(it) }
            if (Files.size(path) != total) {
                validator = null
                throw IOException("分片长度不匹配")
            }
        } else {
            // 服务端可忽略 Range 或返回新版完整内容。先截断旧文件，再登记新版本。
            validator = null
            Files.newOutputStream(path).use {
                source = response.request.url.toUri()
                expectedSize = length
                validator = tag?.takeIf(strongETag::matches)
                body(response).copyTo(it)
            }
        }
        Unit
    }
}
