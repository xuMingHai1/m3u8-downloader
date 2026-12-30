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
    @Test
    fun recordsEventsAndDoesNotEchoRequestsExceptionsOrPaths() = fixture { server, base ->
        server.createContext("/private-token") { exchange ->
            exchange.use { it.sendResponseHeaders(403, -1) }
        }
        val task = assertNotNull(add("$base/private-token?key=test-secret", dir.resolve("private-name.mp4")))
        assertEquals(DownloadState.Failed("服务器返回 HTTP 403"), task.state.first { it.isFinished })
        TaskLog(task.id).failure(Event.FAILED, IOException("proxy-pass\nAES: secret-key\n$base"))
        val path = Path.of(System.getProperty("m3u8.log.dir", "target/desktop/test-logs"), "download.log")
        val lines = path.readLines().filter { "task=\"${task.id}\"" in it }
        for (event in listOf("QUEUED", "PARSING", "HTTP_FAILED", "FAILED")) {
            assertTrue(lines.any { " $event " in it }, event)
        }
        assertTrue(lines.any { "status=\"403\"" in it && "resource=\"PLAYLIST\"" in it })
        assertTrue(lines.any { "cause=\"IOException\"" in it })
        val content = path.readText()
        for (sensitive in listOf(base, "private-token", "test-secret", "private-name", "proxy-pass", "secret-key")) {
            assertFalse(sensitive in content)
        }
    }
}
