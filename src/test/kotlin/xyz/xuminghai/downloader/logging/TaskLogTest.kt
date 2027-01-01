// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.logging

import kotlinx.coroutines.flow.first
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.QueueFixture
import xyz.xuminghai.downloader.isFinished
import java.io.IOException
import java.nio.file.Path
import kotlin.io.path.readLines
import kotlin.io.path.readText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class TaskLogTest : QueueFixture() {
    private val logFile = Path.of(System.getProperty("m3u8.log.dir", "target/desktop/test-logs"), "download.log")

    @Test
    fun preservesLevelsAndStructuredFieldsWithoutExceptionText() {
        val log = TaskLog(-System.currentTimeMillis())
        val error = IOException("sensitive-detail\nforged-event")
        log.event(Event.RECEIVING, done = 2, total = 5, bytes = 1024)
        log.failure(Event.WAITING_FOR_RETRY, error)
        log.http(Resource.SEGMENT, 3, null, retry = true, error = error)
        log.ffmpeg(0)
        log.ffmpeg(1)

        val content = logFile.readText()
        assertFalse("sensitive-detail" in content || "forged-event" in content)
        val lines = content.lines().filter { "task=\"${log.id}\"" in it }
        assertEquals(5, lines.size)
        assertTrue(lines.all { "elapsedMs=\"" in it })
        assertTrue("INFO  RECEIVING " in lines[0] && "done=\"2\" total=\"5\" bytes=\"1024\"" in lines[0])
        assertTrue("WARN  WAITING_FOR_RETRY " in lines[1] && "source=\"TaskLogTest.kt:" in lines[1])
        assertTrue("WARN  HTTP_RETRY " in lines[2] && "status=" !in lines[2])
        assertTrue("resource=\"SEGMENT\" attempt=\"3\" cause=\"IOException\"" in lines[2])
        assertTrue("INFO  FFMPEG_EXIT " in lines[3] && "exit=\"0\"" in lines[3])
        assertTrue("ERROR FFMPEG_EXIT " in lines[4] && "exit=\"1\"" in lines[4])
    }

    @Test
    fun recordsEventsAndDoesNotEchoRequestsExceptionsOrPaths() = fixture { server, base ->
        server.createContext("/private-token") { exchange ->
            exchange.use { it.sendResponseHeaders(403, -1) }
        }
        val task = assertNotNull(add("$base/private-token?key=test-secret", dir.resolve("private-name.mp4")))
        assertEquals(DownloadState.Failed("服务器返回 HTTP 403"), task.state.first { it.isFinished })
        TaskLog(task.id).failure(Event.FAILED, IOException("proxy-pass\nAES: secret-key\n$base"))
        val lines = logFile.readLines().filter { "task=\"${task.id}\"" in it }
        for (event in listOf("QUEUED", "PARSING", "HTTP_FAILED", "FAILED")) {
            assertTrue(lines.any { " $event " in it }, event)
        }
        assertTrue(lines.any { "status=\"403\"" in it && "resource=\"PLAYLIST\"" in it })
        assertTrue(lines.any { "cause=\"IOException\"" in it })
        val content = logFile.readText()
        for (sensitive in listOf(base, "private-token", "test-secret", "private-name", "proxy-pass", "secret-key")) {
            assertFalse(sensitive in content)
        }
    }
}
