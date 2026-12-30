// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import kotlinx.coroutines.Deferred
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.DownloadState.Receiving
import xyz.xuminghai.downloader.Segment
import xyz.xuminghai.downloader.logging.Event
import xyz.xuminghai.downloader.logging.TaskLog
import xyz.xuminghai.downloader.storage.Workspace
import java.net.URI
import java.util.concurrent.atomic.AtomicInteger
import kotlin.io.path.fileSize
import kotlin.time.TimeSource

internal class SegmentTransfer(
    private val base: URI,
    private val segments: List<Segment>,
    private val work: Workspace
) {
    private val keys = mutableMapOf<URI, Deferred<ByteArray>>()
    private val started = TimeSource.Monotonic.markNow()
    private val initialBytes = work.sizes.sum()

    private fun average(bytes: Long): Double =
        (bytes - initialBytes).coerceAtLeast(0) * 1e9 / started.elapsedNow().inWholeNanoseconds.coerceAtLeast(1)

    suspend fun receive(source: MediaSource, control: DownloadControl, log: TaskLog) = coroutineScope {
        work.recheck()
        val done = work.sizes.count { it > 0 }
        val bytes = work.sizes.sum()
        control.show(Receiving(done, segments.size, bytes = bytes, bytesPerSecond = average(bytes)))
        log.event(Event.RECEIVING, done, segments.size, bytes)

        // 同一轮共用一次请求，上一轮失败的密钥必须重新获取。
        keys.entries.removeIf { it.value.isCancelled }
        val next = AtomicInteger()
        repeat(minOf(MAX_WORKERS, segments.size - done)) {
            launch {
                while (isActive && !control.paused) {
                    val index = next.getAndIncrement()
                    val segment = segments.getOrNull(index) ?: break
                    if (work.sizes[index] > 0) continue
                    val key = segment.key?.let { spec ->
                        val uri = base.resolve(spec.uri)
                        synchronized(keys) {
                            keys.getOrPut(uri) { this@coroutineScope.async { source.key(uri) } }
                        }.await()
                    }
                    val path = work.part(index)
                    source.segment(base.resolve(segment.uri), path, segment, key)
                    val size = path.fileSize()
                    if (size == 0L) throw DownloadFailure("收到空分片")
                    work.sizes[index] = size
                    control.received(size, ::average)
                }
            }
        }
    }

    private companion object {
        const val MAX_WORKERS = 8
    }
}
