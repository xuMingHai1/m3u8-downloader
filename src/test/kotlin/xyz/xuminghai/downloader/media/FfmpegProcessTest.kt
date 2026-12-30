// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.media

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds

class FfmpegProcessTest {
    @Test
    fun cancellationReapsTheActualEncoder(@TempDir dir: Path): Unit = runBlocking {
        val output = dir.resolve("in-progress.ts")
        val command = ffmpegCommand(
            ffmpegExecutable(), "-nostdin", "-re", "-f", "lavfi", "-i", "color=s=160x90:d=30",
            "-c:v", "mpeg2video", "-f", "mpegts", output.toString()
        )
        val started = CompletableDeferred<Process>()
        val job = async {
            runAndReap(probe = false) { command.startSilently().also { started.complete(it) } }
        }
        try {
            withTimeout(10.seconds) {
                while (!Files.exists(output)) delay(20.milliseconds)
                val process = started.await()
                assertTrue(process.isAlive)
                job.cancelAndJoin()
                assertFalse(process.isAlive)
            }
        } finally {
            job.cancelAndJoin()
        }
    }
}
