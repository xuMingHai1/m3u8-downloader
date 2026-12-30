// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import xyz.xuminghai.downloader.media.ffmpegCommand
import xyz.xuminghai.downloader.media.ffmpegExecutable
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.io.path.listDirectoryEntries
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

abstract class QueueFixture {
    @TempDir
    lateinit var dir: Path

    internal fun fixture(
        parallelism: Int = 2,
        block: suspend DownloadQueue.(HttpServer, String) -> Unit
    ): Unit = runBlocking {
        val executor = Executors.newVirtualThreadPerTaskExecutor()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = executor
        server.start()
        val queue = DownloadQueue(this, parallelism)
        try {
            withTimeout(20.seconds) { queue.block(server, "http://127.0.0.1:${server.address.port}") }
        } finally {
            queue.close()
            server.stop(0)
            executor.shutdownNow()
        }
        assertTrue(dir.listDirectoryEntries(".m3u8-*").isEmpty())
    }

    protected fun HttpExchange.reply(bytes: ByteArray) = use {
        it.sendResponseHeaders(200, bytes.size.toLong())
        it.responseBody.write(bytes)
    }

    protected fun playlist(vararg segments: String): ByteArray = segments.joinToString(
        separator = "\n", prefix = "#EXTM3U\n", postfix = "\n#EXT-X-ENDLIST"
    ) { "#EXTINF:1,\n$it" }.toByteArray()

    protected fun video(): ByteArray = generateVideo(dir.resolve("source.ts"))
}

internal fun generateVideo(file: Path): ByteArray {
    val process = ffmpegCommand(
        ffmpegExecutable(), "-nostdin", "-v", "error", "-f", "lavfi", "-i", "color=c=blue:s=160x90:d=1",
        "-c:v", "mpeg2video", "-f", "mpegts", file.toString()
    ).inheritIO().start()
    try {
        assertTrue(process.waitFor(10, TimeUnit.SECONDS))
        assertEquals(0, process.exitValue())
        return Files.readAllBytes(file)
    } finally {
        if (process.isAlive) process.destroyForcibly().waitFor()
    }
}
