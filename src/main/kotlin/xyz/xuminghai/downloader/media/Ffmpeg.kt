// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.media

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.download.MediaMerger
import xyz.xuminghai.downloader.logging.TaskLog
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal fun ffmpegExecutable(): String {
    System.getenv("FFMPEG_PATH")?.takeIf { it.isNotBlank() }?.let { return it }
    val location = Path.of(Ffmpeg::class.java.protectionDomain.codeSource.location.toURI())
    val app = if (Files.isDirectory(location)) location.resolveSibling("app") else location.parent
    val binary = if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg"
    return app.resolve("ffmpeg").resolve(binary).takeIf { Files.isRegularFile(it) }?.toString() ?: "ffmpeg"
}

internal fun ffmpegCommand(executable: String, vararg arguments: String): ProcessBuilder {
    val builder = ProcessBuilder(executable, *arguments)
    val directory = Path.of(executable).parent
    if (directory != null && directory.isAbsolute && System.getenv("FFMPEG_PATH").isNullOrBlank()) {
        val variable = if (System.getProperty("os.name").startsWith("Mac")) "DYLD_LIBRARY_PATH" else "LD_LIBRARY_PATH"
        builder.environment()[variable] = directory.toString()
    }
    return builder
}

internal class Ffmpeg(private val executable: String, private val log: TaskLog) : MediaMerger {
    override suspend fun checkAvailable() = withContext(Dispatchers.IO) {
        val command = ffmpegCommand(executable, "-version")
        val exit = runAndReap(probe = true) { command.startSilently() }
        if (exit != 0) throw DownloadFailure("FFmpeg 自检失败")
    }

    override suspend fun merge(dir: Path, count: Int) = withContext(Dispatchers.IO) {
        val merged = dir.resolve("merged.mp4")
        Files.deleteIfExists(merged)
        Files.newBufferedWriter(dir.resolve("segments.txt")).use { writer ->
            repeat(count) { writer.write("file '$it.ts'\n") }
        }
        val command = ffmpegCommand(
            executable, "-nostdin", "-v", "error", "-protocol_whitelist", "file",
            "-f", "concat", "-safe", "1", "-i", "segments.txt", "-c", "copy", "merged.mp4"
        ).directory(dir.toFile())
        val exit = runAndReap(probe = false) { command.startSilently() }
        log.ffmpeg(exit)
        if (exit != 0 || !Files.isRegularFile(merged) || Files.size(merged) == 0L) {
            throw DownloadFailure("FFmpeg 合并失败，请检查媒体格式和磁盘空间", retryable = true)
        }
    }
}

internal fun ProcessBuilder.startSilently(): Process =
    redirectOutput(ProcessBuilder.Redirect.DISCARD).redirectError(ProcessBuilder.Redirect.DISCARD).start()

// 在同一 IO 作用域内取得并释放进程。父协程取消时不能再通过可取消的切换去回收它。
internal suspend fun runAndReap(probe: Boolean, start: () -> Process): Int = withContext(Dispatchers.IO) {
    val process = try {
        start()
    } catch (_: IOException) {
        if (probe) throw DownloadFailure("找不到 FFmpeg，请设置 FFMPEG_PATH 后重新启动")
        throw DownloadFailure("无法启动 FFmpeg，请检查 FFmpeg 和目录权限", retryable = true)
    }
    try {
        runInterruptible {
            if (probe && !process.waitFor(10, TimeUnit.SECONDS)) throw DownloadFailure("FFmpeg 自检失败")
            process.waitFor()
        }
    } finally {
        if (process.isAlive) process.destroyForcibly().waitFor()
    }
}
