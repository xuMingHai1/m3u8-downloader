// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.io.path.listDirectoryEntries
import kotlin.io.path.readBytes
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadQueueTest : QueueFixture() {
    @Test
    fun limitsConcurrencyRejectsDuplicateTargetsAndCancelsIndependently() = fixture { server, base ->
        val active = CompletableDeferred<Unit>()
        val requested = ConcurrentLinkedQueue<String>()
        val release = CountDownLatch(1)
        server.createContext("/") { exchange ->
            exchange.use {
                val path = it.requestURI.path
                requested.add(path)
                if (path in listOf("/first", "/second")) {
                    if (requested.size == 2) active.complete(Unit)
                    release.await(10, TimeUnit.SECONDS)
                }
                it.sendResponseHeaders(403, -1)
            }
        }
        try {
            val first = assertNotNull(add("$base/first", dir.resolve("first.mp4")))
            val second = assertNotNull(add("$base/second", dir.resolve("second.mp4")))
            val third = assertNotNull(add("$base/third?token=secret", dir.resolve("third.mp4")))
            val fourth = assertNotNull(add("$base/fourth", dir.resolve("fourth.mp4")))
            assertNull(add("$base/duplicate", dir.resolve("x/../first.mp4")))
            remove(first)
            assertEquals(4, tasks.value.size)
            active.await()
            assertEquals(setOf("/first", "/second"), requested.toSet())
            assertEquals(DownloadState.Queued, third.state.value)
            fourth.cancel()
            fourth.state.first { it == DownloadState.Cancelled }
            first.cancel()
            first.state.first { it == DownloadState.Cancelled }
            val failure = third.state.first { it.isFinished }
            assertEquals(DownloadState.Failed("服务器返回 HTTP 403"), failure)
            assertEquals(DownloadState.Parsing, second.state.value)
            assertEquals(3, requested.size)
            remove(fourth)
            assertEquals(3, tasks.value.size)
            val replacement = assertNotNull(third.restart())
            assertEquals(failure, replacement.state.first { it.isFinished })
            close()
            assertEquals(DownloadState.Cancelled, second.state.value)
            assertNull(add(base, dir.resolve("late.mp4")))
            assertFalse("/fourth" in requested)
        } finally {
            release.countDown()
        }
    }

    @Test
    fun resumesOnlyMissingSegmentsAfterAutomaticRetriesAreExhausted() = fixture(1) { server, base ->
        val segment = video()
        val lists = AtomicInteger()
        val good = AtomicInteger()
        val bad = AtomicInteger()
        server.createContext("/vod") {
            lists.incrementAndGet()
            it.reply(playlist("good.ts", "bad.ts"))
        }
        server.createContext("/good.ts") {
            good.incrementAndGet()
            it.reply(segment)
        }
        server.createContext("/bad.ts") { exchange ->
            if (bad.incrementAndGet() <= 3) exchange.use { it.sendResponseHeaders(503, -1) }
            else exchange.reply(segment)
        }
        server.createContext("/another") { exchange -> exchange.use { it.sendResponseHeaders(404, -1) } }
        val task = assertNotNull(add("$base/vod", dir.resolve("result.mp4")))
        val other = assertNotNull(add("$base/another", dir.resolve("other.mp4")))
        val waiting = task.state.first { it is DownloadState.WaitingForRetry || it.isFinished }
        assertEquals(DownloadState.WaitingForRetry("服务器返回 HTTP 503", 1, 2), waiting)
        assertFalse(Files.exists(task.output))
        assertEquals(DownloadState.Failed("服务器返回 HTTP 404"), other.state.first { it.isFinished })
        assertNull(add("$base/another", task.output))
        task.retry()
        task.retry()
        assertEquals(DownloadState.Completed, task.state.first { it.isFinished })
        assertEquals(1, lists.get())
        assertEquals(1, good.get())
        assertEquals(4, bad.get())
        assertEquals("ftyp", task.output.readBytes().decodeToString(4, 8))
        assertTrue(sampleBitsPerSecond() > 0.0)
    }

    @Test
    fun pausedTaskReleasesSlotAfterInflightWorkAndQueuesAgain() = fixture(1) { server, base ->
        val segment = video()
        val transfer = CompletableDeferred<Unit>()
        val next = CompletableDeferred<Unit>()
        val releaseTransfer = CountDownLatch(1)
        val releaseNext = CountDownLatch(1)
        val requests = AtomicInteger()
        server.createContext("/list") { it.reply(playlist("video.ts")) }
        server.createContext("/video.ts") {
            requests.incrementAndGet()
            transfer.complete(Unit)
            releaseTransfer.await(10, TimeUnit.SECONDS)
            it.reply(segment)
        }
        server.createContext("/next") { exchange ->
            next.complete(Unit)
            releaseNext.await(10, TimeUnit.SECONDS)
            exchange.use { it.sendResponseHeaders(403, -1) }
        }
        try {
            val task = assertNotNull(add("$base/list", dir.resolve("video.mp4")))
            val other = assertNotNull(add("$base/next", dir.resolve("other.mp4")))
            transfer.await()
            task.setPaused(true)
            assertEquals(DownloadState.Queued, other.state.value)
            releaseTransfer.countDown()
            next.await()
            val [done, _, paused] = assertIs<DownloadState.Receiving>(task.state.value)
            assertTrue(paused)
            assertEquals(1, done)
            assertFalse(Files.exists(task.output))
            task.setPaused(false)
            task.state.first { it == DownloadState.Queued }
            releaseNext.countDown()
            assertIs<DownloadState.Failed>(other.state.first { it.isFinished })
            assertEquals(DownloadState.Completed, task.state.first { it.isFinished })
            assertEquals(1, requests.get())
        } finally {
            releaseTransfer.countDown()
            releaseNext.countDown()
        }
    }

    @Test
    fun retriesFailedKeyAndSharesSuccessfulKeyAcrossPause() = fixture(1) { server, base ->
        val key = ByteArray(16) { it.toByte() }
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(ByteArray(16)))
        val encrypted = cipher.doFinal(video())
        val keyRequests = AtomicInteger()
        val segmentRequests = AtomicInteger()
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        server.createContext("/list") {
            val text = buildString {
                appendLine("#EXTM3U")
                appendLine("#EXT-X-KEY:METHOD=AES-128,URI=\"key\",IV=0x0")
                repeat(10) { index -> appendLine("#EXTINF:1,\nsegments/$index.ts") }
                appendLine("#EXT-X-ENDLIST")
            }
            it.reply(text.toByteArray())
        }
        server.createContext("/key") { exchange ->
            if (keyRequests.incrementAndGet() <= 3) exchange.use { it.sendResponseHeaders(503, -1) }
            else exchange.reply(key)
        }
        server.createContext("/segments/") {
            segmentRequests.incrementAndGet()
            started.complete(Unit)
            release.await(10, TimeUnit.SECONDS)
            it.reply(encrypted)
        }
        server.createContext("/other") { exchange -> exchange.use { it.sendResponseHeaders(403, -1) } }
        try {
            val task = assertNotNull(add("$base/list", dir.resolve("encrypted.mp4")))
            val waiting = task.state.first { it is DownloadState.WaitingForRetry || it.isFinished }
            assertEquals(DownloadState.WaitingForRetry("服务器返回 HTTP 503", 0, 10), waiting)
            task.retry()
            started.await()
            task.setPaused(true)
            val other = assertNotNull(add("$base/other", dir.resolve("other.mp4")))
            release.countDown()
            other.state.first { it.isFinished }
            assertTrue(segmentRequests.get() in 1..8)
            task.setPaused(false)
            assertEquals(DownloadState.Completed, task.state.first { it.isFinished })
            assertEquals(4, keyRequests.get())
            assertEquals(10, segmentRequests.get())
        } finally {
            release.countDown()
        }
    }

    @Test
    fun closeWaitsForPausedActiveAndQueuedTasks() = fixture(1) { server, base ->
        val started = CompletableDeferred<Unit>()
        val next = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val unblock = CountDownLatch(1)
        val queuedCalls = AtomicInteger()
        server.createContext("/list") { it.reply(playlist("part.ts")) }
        server.createContext("/part.ts") {
            started.complete(Unit)
            release.await(10, TimeUnit.SECONDS)
            it.reply(byteArrayOf(42))
        }
        server.createContext("/next") { exchange ->
            next.complete(Unit)
            unblock.await(10, TimeUnit.SECONDS)
            exchange.close()
        }
        server.createContext("/queued") {
            queuedCalls.incrementAndGet()
            it.close()
        }
        try {
            val paused = assertNotNull(add("$base/list", dir.resolve("paused.mp4")))
            val active = assertNotNull(add("$base/next", dir.resolve("active.mp4")))
            val queued = assertNotNull(add("$base/queued", dir.resolve("queued.mp4")))
            started.await()
            paused.setPaused(true)
            release.countDown()
            next.await()
            close()
            for (task in listOf(paused, active, queued)) {
                assertEquals(DownloadState.Cancelled, task.state.value)
                assertFalse(Files.exists(task.output))
            }
            assertEquals(0, queuedCalls.get())
            assertTrue(dir.listDirectoryEntries().isEmpty())
        } finally {
            release.countDown()
            unblock.countDown()
        }
    }

    @Test
    fun failedMergeKeepsPartsAndRechecksThemUntilCancelled() = fixture { server, base ->
        val calls = AtomicInteger()
        server.createContext("/list") { it.reply(playlist("broken.ts")) }
        server.createContext("/broken.ts") {
            calls.incrementAndGet()
            it.reply("invalid media".toByteArray())
        }
        val task = assertNotNull(add("$base/list", dir.resolve("invalid.mp4")))
        suspend fun waitForFailure() {
            val state = task.state.first { it is DownloadState.WaitingForRetry || it.isFinished }
            val [reason, done, total] = assertIs<DownloadState.WaitingForRetry>(state)
            assertEquals(1, done)
            assertEquals(1, total)
            assertTrue(reason.contains("FFmpeg"))
            assertFalse(Files.exists(task.output))
        }
        waitForFailure()
        task.retry()
        waitForFailure()
        assertEquals(1, calls.get())
        val part = dir.listDirectoryEntries(".m3u8-*").single().resolve("0.ts")
        part.writeText("short")
        task.retry()
        waitForFailure()
        assertEquals(2, calls.get())
        task.cancel()
        assertEquals(DownloadState.Cancelled, task.state.first { it.isFinished })
        assertFalse(Files.exists(part))
    }
}
