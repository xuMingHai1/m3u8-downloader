// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.storage

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.PlaylistDocument
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.security.MessageDigest
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile

internal const val MANIFEST = "index.m3u8resume"
private const val VERSION = 1
private const val HASH_BYTES = 32
private const val BUFFER_SIZE = 64 * 1024

// 只写文件格式版本、列表指纹和按序排列的长度及摘要。进度文件不能指定要读取的文件名或远程地址。
internal class ProgressStore(document: PlaylistDocument) {
    private val identity = MessageDigest.getInstance("SHA-256").run {
        update(document.base.toASCIIString().encodeToByteArray())
        update(0.toByte())
        digest(document.content)
    }

    suspend fun save(work: Workspace): Path = withContext(Dispatchers.IO) {
        work.recheck()
        if (work.sizes.none { it > 0 }) throw DownloadFailure("没有可保存的完整分片", retryable = true)
        Files.deleteIfExists(work.dir.resolve("merged.mp4"))
        Files.deleteIfExists(work.dir.resolve("segments.txt"))
        val buffer = ByteArray(BUFFER_SIZE)
        DataOutputStream(Files.newOutputStream(work.dir.resolve(MANIFEST)).buffered()).use { output ->
            output.writeInt(VERSION)
            output.write(identity)
            output.writeInt(work.sizes.size)
            work.sizes.forEachIndexed { index, size ->
                ensureActive()
                output.writeLong(size)
                if (size > 0) output.write(hashAndCopy(work.part(index), buffer))
                else Files.deleteIfExists(work.part(index))
            }
        }
        ensureActive()
        work.retain()
    }

    suspend fun restore(manifest: Path, work: Workspace) = withContext(Dispatchers.IO) {
        if (manifest.fileName.toString() != MANIFEST || !manifest.isRegularFile(NOFOLLOW_LINKS)) {
            throw DownloadFailure("请选择有效的 $MANIFEST 进度文件")
        }
        try {
            DataInputStream(Files.newInputStream(manifest, NOFOLLOW_LINKS).buffered()).use { input ->
                if (input.readInt() != VERSION || !input.readNBytes(HASH_BYTES).contentEquals(identity) ||
                    input.readInt() != work.sizes.size
                ) {
                    throw DownloadFailure("进度与当前媒体列表不匹配，请检查地址和清晰度")
                }
                val buffer = ByteArray(BUFFER_SIZE)
                for (index in work.sizes.indices) {
                    ensureActive()
                    val size = input.readLong()
                    if (size < 0) throw DownloadFailure("进度文件格式错误")
                    if (size == 0L) continue
                    val hash = ByteArray(HASH_BYTES).also(input::readFully)
                    val source = manifest.resolveSibling("$index.ts")
                    if (!source.isRegularFile(NOFOLLOW_LINKS) || source.fileSize() != size) continue
                    val copy = work.part(index)
                    val actual = Files.newOutputStream(copy).use { hashAndCopy(source, buffer, it) }
                    if (hash.contentEquals(actual) && copy.fileSize() == size) {
                        work.sizes[index] = size
                    } else {
                        Files.deleteIfExists(copy)
                    }
                }
                if (input.read() != -1) throw DownloadFailure("进度文件格式错误")
            }
        } catch (_: IOException) {
            throw DownloadFailure("读取进度失败，请检查进度文件和可用空间")
        }
    }

    // 在本次保存或恢复的 IO 作用域内复用缓冲区，每个块都响应取消。
    private fun CoroutineScope.hashAndCopy(path: Path, buffer: ByteArray, output: OutputStream? = null): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path, NOFOLLOW_LINKS).use { input ->
            while (true) {
                ensureActive()
                val count = input.read(buffer)
                if (count < 0) break
                digest.update(buffer, 0, count)
                output?.write(buffer, 0, count)
            }
        }
        return digest.digest()
    }
}
