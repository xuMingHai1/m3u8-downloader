// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import java.nio.file.Files
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.readBytes
import kotlin.io.path.writeBytes
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class RecoveryTest : QueueFixture() {
    @Test
    fun ignoresLateCommandsAfterCancellingSelection() = fixture(1) { server, base ->
        val calls = AtomicInteger()
        server.createContext("/master") {
            it.reply("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=2000000\nvod".encodeToByteArray())
        }
        server.createContext("/vod") {
            calls.incrementAndGet()
            it.close()
        }
        val output = dir.resolve("cancelled.mp4")
        val task = assertNotNull(add("$base/master", output))
        task.state.first { it is DownloadState.Selecting }
        task.cancel()
        assertEquals(DownloadState.Cancelled, task.state.first { it.isFinished })
        task.select(0)
        task.retry()
        task.save()
        assertEquals(DownloadState.Cancelled, task.state.value)
        assertEquals(0, calls.get())
        val next = assertNotNull(add("$base/missing", output))
        assertIs<DownloadState.Failed>(next.state.first { it.isFinished })
    }

    @Test
    fun releasesSlotWhileSelectingAndUsesBothRedirectBases() = fixture(1) { server, base ->
        val bytes = video()
        val unselected = AtomicInteger()
        server.createContext("/start") { exchange ->
            exchange.use {
                it.responseHeaders.add("Location", "/master/index.m3u8")
                it.sendResponseHeaders(302, -1)
            }
        }
        server.createContext("/master/index.m3u8") {
            it.reply(
                """
                #EXTM3U
                #EXT-X-STREAM-INF:BANDWIDTH=2000000,RESOLUTION=1280x720,CODECS="avc1,mp4a"
                low.m3u8
                #EXT-X-STREAM-INF:BANDWIDTH=8000000,RESOLUTION=1920x1080
                high.m3u8
            """.trimIndent().toByteArray()
            )
        }
        server.createContext("/master/high.m3u8") {
            unselected.incrementAndGet()
            it.close()
        }
        server.createContext("/master/low.m3u8") { exchange ->
            exchange.use {
                it.responseHeaders.add("Location", "/vod/media.m3u8")
                it.sendResponseHeaders(302, -1)
            }
        }
        server.createContext("/vod/media.m3u8") { it.reply(playlist("clip.ts")) }
        server.createContext("/vod/clip.ts") { it.reply(bytes) }

        val task = assertNotNull(add("$base/start", dir.resolve("selected.mp4")))
        val state = task.state.first { it is DownloadState.Selecting || it.isFinished }
        assertIs<DownloadState.Selecting>(state)
        assertEquals(listOf("1920x1080", "1280x720"), state.options.map { it.resolution })
        task.select(42)
        assertEquals(state, task.state.value)
        val other = assertNotNull(add("$base/missing", dir.resolve("other.mp4")))
        assertEquals(DownloadState.Failed("服务器返回 HTTP 404"), other.state.first { it.isFinished })
        task.select(1)
        task.select(0)
        assertEquals(DownloadState.Completed, task.state.first { it.isFinished })
        assertEquals(0, unselected.get())
        assertEquals("ftyp", task.output.readBytes().decodeToString(4, 8))
    }

    @Test
    fun savesOnPauseAndRestoresVerifiedPartsInANewQueue() = fixture { server, base ->
        val bytes = video()
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val calls = AtomicInteger()
        val path = dir.resolve("private-name.mp4")
        val url = "$base/list?token=hidden-token"
        server.createContext("/list") { it.reply(playlist("clip.ts?token=hidden-token")) }
        server.createContext("/clip.ts") {
            calls.incrementAndGet()
            started.complete(Unit)
            release.await(10, TimeUnit.SECONDS)
            it.reply(bytes)
        }
        val task = assertNotNull(add(url, path))
        try {
            started.await()
            task.setPaused(true)
            task.save()
            assertFalse(task.state.value.canSave)
        } finally {
            release.countDown()
        }
        task.state.first { it.canSave }
        task.save()
        val saved = assertIs<DownloadState.Saved>(task.state.first { it.isFinished })
        close()
        assertFalse(Files.exists(path))
        val manifest = saved.manifest.readBytes().decodeToString()
        assertFalse("hidden-token" in manifest || "private-name" in manifest || "127.0.0.1" in manifest)
        val part = saved.manifest.resolveSibling("0.ts")
        assertTrue(Files.isRegularFile(part))

        coroutineScope {
            val restarted = DownloadQueue(this)
            try {
                val mismatch = assertNotNull(restarted.add("$base/list?token=changed", path, resume = saved.manifest))
                assertIs<DownloadState.Failed>(mismatch.state.first { it.isFinished })
                assertFalse(Files.exists(path))
                val matching = assertNotNull(restarted.add(url, path, resume = saved.manifest))
                assertEquals(DownloadState.Completed, matching.state.first { it.isFinished })
                assertEquals(1, calls.get())
                assertTrue(Files.isRegularFile(part))
                part.writeBytes(ByteArray(bytes.size))
                val repaired = assertNotNull(restarted.add(url, dir.resolve("repaired.mp4"), resume = saved.manifest))
                assertEquals(DownloadState.Completed, repaired.state.first { it.isFinished })
                assertEquals(2, calls.get())
                assertTrue(part.readBytes().all { it == 0.toByte() })
            } finally {
                restarted.close()
            }
        }
    }

    @Test
    fun retriesMissingPartAfterSavingFailedRound() = fixture { server, base ->
        val bytes = video()
        val received = AtomicInteger()
        val retries = AtomicInteger()
        server.createContext("/list") { it.reply(playlist("ok", "retry")) }
        server.createContext("/ok") {
            received.incrementAndGet()
            it.reply(bytes)
        }
        server.createContext("/retry") { exchange ->
            if (retries.incrementAndGet() <= 3) exchange.use { it.sendResponseHeaders(503, -1) }
            else exchange.reply(bytes)
        }
        val task = assertNotNull(add("$base/list", dir.resolve("video.mp4")))
        task.state.first { it.canSave }
        task.save()
        val saved = assertIs<DownloadState.Saved>(task.state.first { it.isFinished })
        val resumed = assertNotNull(add("$base/list", task.output, resume = saved.manifest))
        assertEquals(DownloadState.Completed, resumed.state.first { it.isFinished })
        assertEquals(1, received.get())
        assertEquals(4, retries.get())
    }
}
