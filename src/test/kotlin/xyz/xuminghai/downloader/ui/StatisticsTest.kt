// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runTest
import xyz.xuminghai.downloader.DownloadQueue
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class StatisticsTest {
    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun samplesEachSecondAndBoundsHistoryWithVirtualTime() = runTest {
        val queue = DownloadQueue(backgroundScope)
        val snapshots = statistics(queue).take(62).toList()
        assertEquals(62_000L, currentTime)
        assertEquals(60, snapshots.last().history.size)
        assertEquals(0.0, snapshots.last().peak)
        queue.close()
    }

    @Test
    fun formDebugStringDoesNotRevealUserInput() {
        val draft = Draft("https://secret/list", "secret:80", Path.of("secret.mp4"))
        assertFalse("secret" in draft.toString())
    }
}
