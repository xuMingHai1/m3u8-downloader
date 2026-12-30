// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.net.InetSocketAddress
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class DownloaderTest {
    private fun fixture(block: suspend (HttpServer, String, Path) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val dir = Files.createTempDirectory("m3u8-test")
        try {
            server.start()
            runBlocking(Dispatchers.IO) {
                block(server, "http://127.0.0.1:${server.address.port}", dir.resolve("video.mp4"))
            }
        } finally {
            server.stop(0)
            dir.toFile().deleteRecursively()
        }
    }

    @Test
    fun refusesOverwriteAndDoesNotExposeUrls() = fixture { server, base, output ->
        server.createContext("/") { exchange -> exchange.use { it.sendResponseHeaders(403, -1) } }
        val task = Downloader()
        task.download("$base/?token=secret", output)
        assertEquals(DownloadState.Failed("服务器返回 HTTP 403"), task.state.value)
        output.writeText("keep")
        task.download(base, output)
        assertEquals("keep", output.readText())
        assertIs<DownloadState.Failed>(task.state.value)
        task.reset()
        assertEquals(DownloadState.Idle, task.state.value)
    }

    @Test
    fun cancelsPendingRequest() = fixture { server, base, output ->
        val started = CompletableDeferred<Unit>()
        server.createContext("/") { started.complete(Unit) }
        val task = Downloader()
        coroutineScope {
            val job = launch { task.download(base, output) }
            withTimeout(5.seconds) {
                started.await()
                job.cancelAndJoin()
            }
        }
        assertEquals(DownloadState.Cancelled, task.state.value)
        assertFalse(Files.exists(output))
    }

    @Test
    fun missingFfmpegFailsBeforeFetchingSegments() = fixture { server, base, output ->
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            exchange.use {
                val data = "#EXTM3U\n#EXTINF:1,\na.ts\n#EXT-X-ENDLIST".toByteArray()
                it.sendResponseHeaders(200, data.size.toLong())
                it.responseBody.write(data)
            }
        }
        val task = Downloader(output.resolveSibling("missing-ffmpeg").toString())
        task.download(base, output)
        assertIs<DownloadState.Failed>(task.state.value)
        assertEquals(1, requests.get())
        assertFalse(Files.exists(output))
    }

    @Test
    fun downloadsEncryptedMediaAndRetries() = fixture { server, base, output ->
        val plain = generateVideo(output.resolveSibling("fixture.ts"))
        val key = ByteArray(16) { it.toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        val iv = IvParameterSpec(ByteArray(16).apply { this[15] = 7 })
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), iv)
        val encrypted = cipher.doFinal(plain)
        val attempts = AtomicInteger()
        val requests = AtomicInteger()
        val task = Downloader()
        server.createContext("/") { exchange ->
            exchange.use {
                if (it.requestURI.path.endsWith(".ts") && requests.incrementAndGet() == 2) {
                    task.setPaused(true)
                }
                val body = when (it.requestURI.path) {
                    "/start" -> {
                        it.responseHeaders.add("Location", "/vod/index.m3u8")
                        it.sendResponseHeaders(302, -1)
                        return@use
                    }

                    "/vod/index.m3u8" -> """
                        #EXTM3U
                        #EXT-X-MEDIA-SEQUENCE:7
                        #EXT-X-KEY:METHOD=AES-128,URI="key"
                        #EXTINF:1,
                        first.ts
                        #EXT-X-KEY:METHOD=NONE
                        #EXTINF:1,
                        second.ts
                        #EXT-X-ENDLIST
                    """.trimIndent().toByteArray()

                    "/vod/key" -> key
                    "/vod/first.ts" -> {
                        if (attempts.incrementAndGet() == 1) {
                            it.sendResponseHeaders(503, -1)
                            return@use
                        }
                        encrypted
                    }

                    "/vod/second.ts" -> plain
                    else -> error("意外请求")
                }
                it.sendResponseHeaders(200, body.size.toLong())
                it.responseBody.write(body)
            }
        }
        coroutineScope {
            val job = launch { task.download("$base/start", output) }
            withTimeout(10.seconds) {
                val paused = task.state.first { it is DownloadState.Receiving && it.paused && it.done == 2 }
                assertIs<DownloadState.Receiving>(paused)
                assertEquals(2L * plain.size, paused.bytes)
                assertTrue(paused.bytesPerSecond > 0)
                assertFalse(Files.exists(output))
                task.setPaused(false)
                job.join()
            }
        }
        assertEquals(2, attempts.get())
        assertEquals(DownloadState.Completed, task.state.value)
        assertEquals("ftyp", output.readBytes().decodeToString(4, 8))
        assertEquals(2, output.parent.listDirectoryEntries().size)
    }
}
