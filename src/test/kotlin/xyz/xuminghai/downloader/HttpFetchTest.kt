// SPDX-FileCopyrightText: 2024 xuMingHai
// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import xyz.xuminghai.downloader.download.inputError
import xyz.xuminghai.downloader.network.downloadSegment
import xyz.xuminghai.downloader.network.fetch
import xyz.xuminghai.downloader.network.httpClient
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.DeflaterOutputStream
import java.util.zip.GZIPOutputStream
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.seconds

class HttpFetchTest {
    private fun serve(block: suspend (HttpServer, URI) -> Unit) {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try {
            runBlocking { block(server, URI("http://127.0.0.1:${server.address.port}/")) }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cancelsWhileStreamingBody() = serve { server, base ->
        val firstByte = CompletableDeferred<Int>()
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                it.sendResponseHeaders(200, 0)
                it.responseBody.write(42)
                it.responseBody.flush()
                release.await(10, TimeUnit.SECONDS)
            }
        }
        httpClient("").use { client ->
            coroutineScope {
                val job = launch {
                    client.fetch(base) { _, input ->
                        firstByte.complete(input.read())
                        input.read()
                    }
                }
                try {
                    withTimeout(5.seconds) {
                        assertEquals(42, firstByte.await())
                        job.cancelAndJoin()
                    }
                    assertTrue(job.isCancelled)
                } finally {
                    release.countDown()
                }
            }
        }
    }

    @Test
    fun limits503RetriesEvenWithImmediateRetryAfter() = serve { server, base ->
        val attempts = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                attempts.incrementAndGet()
                it.responseHeaders.set("Retry-After", "0")
                it.sendResponseHeaders(503, -1)
            }
        }
        httpClient("").use { client ->
            val failure = assertFailsWith<DownloadFailure> { client.playlist(base) }
            assertEquals("服务器返回 HTTP 503", failure.message)
        }
        assertEquals(3, attempts.get())
    }

    @Test
    fun refusesRedirectWithCredentials() = serve { server, base ->
        val attempts = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                attempts.incrementAndGet()
                it.responseHeaders.set("Location", "http://user:secret@${base.authority}/next")
                it.sendResponseHeaders(302, -1)
            }
        }
        httpClient("").use { client ->
            val failure = assertFailsWith<DownloadFailure> { client.playlist(base) }
            assertEquals("服务器返回 HTTP 302", failure.message)
        }
        assertEquals(1, attempts.get())
    }

    @Test
    fun validatesFormWithoutEchoingSensitiveInput() {
        assertEquals(null, inputError("https://example.org/list?token=secret", "127.0.0.1:8080"))
        assertEquals("播放列表地址格式错误", inputError("http://bad host/?token=secret", ""))
        for (url in listOf("file:///secret", "http://secret@host", "https://host:65536/", "http://host:0")) {
            assertEquals("需要有效的 HTTP 或 HTTPS 地址", inputError(url, ""))
        }
        assertEquals("HTTP 代理应为主机:端口", inputError("https://host", "secret@host:80"))
    }

    @Test
    fun rejectsInvalidProxyBeforeConnecting() {
        for (proxy in listOf("host", "host:0", "host:65536", "user:secret@host:80", "host:90/path")) {
            assertFailsWith<DownloadFailure> { httpClient(proxy).close() }
        }
    }

    @Test
    fun routesThroughProxyAndDecodesResponses() = serve { server, base ->
        server.createContext("/") { exchange ->
            exchange.use {
                val encoding = it.requestURI.path.drop(1)
                val bytes = ByteArrayOutputStream()
                val zip = if (encoding == "gzip") GZIPOutputStream(bytes) else DeflaterOutputStream(bytes)
                zip.use { stream -> stream.write(it.requestURI.toString().toByteArray()) }
                it.responseHeaders.set("Content-Encoding", encoding)
                it.sendResponseHeaders(200, bytes.size().toLong())
                bytes.writeTo(it.responseBody)
            }
        }
        httpClient(base.authority).use { client ->
            for (encoding in listOf("gzip", "deflate")) {
                val uri = URI("http://example.invalid/$encoding")
                assertEquals(uri.toString(), client.fetch(uri) { _, body -> body.readAllBytes().decodeToString() })
            }
        }
    }

    @Test
    fun resumesOnlyMatchingByteRanges(@TempDir dir: Path) = serve { server, base ->
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                it.responseHeaders.set("ETag", "\"v1\"")
                if (requests.incrementAndGet() == 1) {
                    it.sendResponseHeaders(200, 6)
                    it.responseBody.write("abc".toByteArray())
                    it.responseBody.flush()
                } else if (it.requestHeaders.getFirst("Range") == "bytes=3-" &&
                    it.requestHeaders.getFirst("If-Range") == "\"v1\""
                ) {
                    it.responseHeaders.set("Content-Range", "bytes 3-5/6")
                    it.sendResponseHeaders(206, 3)
                    it.responseBody.write("def".toByteArray())
                } else {
                    it.sendResponseHeaders(400, -1)
                }
            }
        }
        val path = dir.resolve("segment.ts")
        httpClient("").use { it.downloadSegment(base, path) }
        assertEquals(2, requests.get())
        assertEquals("abcdef", path.readText())
    }

    @Test
    fun replacesPreviousBytesWhenRangeIsIgnored(@TempDir dir: Path) = serve { server, base ->
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                val initial = requests.incrementAndGet() == 1
                if (!initial && (it.requestHeaders.getFirst("Range") != "bytes=3-" ||
                        it.requestHeaders.getFirst("If-Range") != "\"v1\"")
                ) {
                    it.sendResponseHeaders(400, -1)
                    return@use
                }
                it.responseHeaders.set("ETag", if (initial) "\"v1\"" else "\"v2\"")
                it.sendResponseHeaders(200, 6)
                it.responseBody.write((if (initial) "old" else "abcdef").toByteArray())
                it.responseBody.flush()
            }
        }
        val path = dir.resolve("segment.ts")
        val meter = TransferMeter(0)
        httpClient("", meter).use { it.downloadSegment(base, path) }
        assertEquals(2, requests.get())
        assertEquals("abcdef", path.readText())
        assertEquals(9 * 8.0, meter.sampleBitsPerSecond(1_000_000_000))
    }

    @Test
    fun fallsBackToFullRequestOnRangeConflict(@TempDir dir: Path) = serve { server, base ->
        val conflicts = listOf("length", "etag", "offset", "unsatisfiable")
        for (conflict in conflicts) {
            val requests = AtomicInteger()
            server.createContext("/$conflict") { exchange ->
                exchange.use {
                    val range = it.requestHeaders.getFirst("Range")
                    it.responseHeaders.set("ETag", "\"same\"")
                    when (requests.incrementAndGet()) {
                        1 -> {
                            it.sendResponseHeaders(200, 6)
                            it.responseBody.write("old".toByteArray())
                            it.responseBody.flush()
                        }

                        2 -> {
                            if (range != "bytes=3-") {
                                it.sendResponseHeaders(400, -1)
                                return@use
                            }
                            if (conflict == "unsatisfiable") {
                                it.sendResponseHeaders(416, -1)
                                return@use
                            }
                            if (conflict == "etag") it.responseHeaders.set("ETag", "\"other\"")
                            val part = when (conflict) {
                                "length" -> "bytes 3-4/5"
                                "offset" -> "bytes 4-5/6"
                                else -> "bytes 3-5/6"
                            }
                            val body = if (conflict == "etag") "bad" else "xx"
                            it.responseHeaders.set("Content-Range", part)
                            it.sendResponseHeaders(206, body.length.toLong())
                            it.responseBody.write(body.toByteArray())
                        }

                        else -> {
                            if (range != null || it.requestHeaders.getFirst("If-Range") != null) {
                                it.sendResponseHeaders(400, -1)
                                return@use
                            }
                            it.sendResponseHeaders(200, 6)
                            it.responseBody.write("abcdef".toByteArray())
                        }
                    }
                }
            }
            val path = dir.resolve("$conflict.ts")
            httpClient("").use { it.downloadSegment(base.resolve(conflict), path) }
            assertEquals(3, requests.get(), conflict)
            assertEquals("abcdef", path.readText(), conflict)
        }
    }

    @Test
    fun neverResumesWithWeakValidator(@TempDir dir: Path) = serve { server, base ->
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                if (it.requestHeaders.getFirst("Range") != null || it.requestHeaders.getFirst("If-Range") != null) {
                    it.sendResponseHeaders(400, -1)
                    return@use
                }
                it.responseHeaders.set("ETag", "W/\"v1\"")
                it.sendResponseHeaders(200, 6)
                it.responseBody.write((if (requests.incrementAndGet() == 1) "abc" else "abcdef").toByteArray())
                it.responseBody.flush()
            }
        }
        val path = dir.resolve("segment.ts")
        httpClient("").use { it.downloadSegment(base, path) }
        assertEquals(2, requests.get())
        assertEquals("abcdef", path.readText())
    }

    @Test
    fun discardsInconsistentPartialResponse(@TempDir dir: Path) = serve { server, base ->
        val requests = AtomicInteger()
        server.createContext("/") { exchange ->
            exchange.use {
                if (requests.incrementAndGet() == 1) {
                    it.responseHeaders.set("Content-Range", "bytes 1-2/3")
                    it.sendResponseHeaders(206, 2)
                    it.responseBody.write("XX".toByteArray())
                } else {
                    it.sendResponseHeaders(200, 3)
                    it.responseBody.write("abc".toByteArray())
                }
            }
        }
        val path = dir.resolve("segment.ts")
        httpClient("").use { it.downloadSegment(base, path) }
        assertEquals(2, requests.get())
        assertEquals("abc", path.readText())
    }
}
