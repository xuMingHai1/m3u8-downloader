// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import xyz.xuminghai.downloader.network.fetch
import xyz.xuminghai.downloader.network.httpClient
import xyz.xuminghai.downloader.ui.formatBitRate
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.time.Duration.Companion.seconds

class TransferMeterTest {
    @Test
    fun sumsClientsWhileStreamingBeforeDecompression(): Unit = runBlocking(Dispatchers.IO) {
        val meter = TransferMeter(0)
        val plain = ByteArray(8192) { 42 }
        val compressed = ByteArrayOutputStream().apply { GZIPOutputStream(this).use { it.write(plain) } }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val uri = URI("http://127.0.0.1:${server.address.port}/")
        val unblock = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                it.responseHeaders.set("Content-Encoding", "gzip")
                it.sendResponseHeaders(200, compressed.size.toLong())
                it.responseBody.write(compressed)
            }
        }
        server.start()
        try {
            withTimeout(5.seconds) {
                val ready = List(2) { CompletableDeferred<Unit>() }
                val tasks = ready.map { signal ->
                    async {
                        httpClient("", meter).use { client ->
                            client.fetch(uri) { _, input ->
                                val bytes = input.readAllBytes()
                                signal.complete(Unit)
                                unblock.await(5, TimeUnit.SECONDS)
                                bytes
                            }
                        }
                    }
                }
                try {
                    ready.awaitAll()
                    assertEquals(compressed.size * 2 * 8.0 / 1.5, meter.sampleBitsPerSecond(1_500_000_000))
                    assertEquals(0.0, meter.sampleBitsPerSecond(2_500_000_000))
                    assertEquals(compressed.size * 2L, meter.totalBytes)
                } finally {
                    unblock.countDown()
                }
                tasks.awaitAll().forEach { assertContentEquals(plain, it) }
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun countsSingleByteAndBulkReadsOnceAndUsesDecimalBitRates() {
        val meter = TransferMeter(0)
        meter.track(byteArrayOf(1, 2, 3).inputStream()).use {
            assertEquals(1, it.read())
            assertEquals(2, it.read(ByteArray(5)))
            assertEquals(-1, it.read())
        }
        assertEquals(24.0, meter.sampleBitsPerSecond(1_000_000_000))
        assertEquals("0 bit/s", formatBitRate(0.0))
        assertEquals("1.00 kbit/s", formatBitRate(1000.0))
        assertEquals("8.00 Mbit/s", formatBitRate(8e6))
        assertEquals("1.25 Gbit/s", formatBitRate(1.25e9))
    }
}
