// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.logging

import org.slf4j.Logger
import org.slf4j.LoggerFactory
import org.slf4j.event.Level
import org.slf4j.spi.LoggingEventBuilder
import kotlin.time.TimeSource

internal enum class Resource { PLAYLIST, KEY, SEGMENT }

internal enum class Event {
    QUEUED, PARSING, SELECT_QUALITY, SELECTED, RECEIVING, PAUSED, RESUMED, RETRY, WAITING_FOR_RETRY,
    RESTORED, SAVED, MERGING, COMPLETED, CANCELLED, FAILED, CLEANUP_FAILED
}

// 只允许枚举和数值进入日志。Throwable 可能含完整 URL、路径或响应正文，禁止传给后端。
internal class TaskLog(val id: Long) {
    private val started = TimeSource.Monotonic.markNow()

    private fun entry(level: Level): LoggingEventBuilder = logger.atLevel(level)
        .addKeyValue("task", id)
        .addKeyValue("elapsedMs", started.elapsedNow().inWholeMilliseconds)

    fun event(event: Event, done: Int? = null, total: Int? = null, bytes: Long? = null) {
        val entry = entry(Level.INFO)
        done?.let { entry.addKeyValue("done", it) }
        total?.let { entry.addKeyValue("total", it) }
        bytes?.let { entry.addKeyValue("bytes", it) }
        entry.log(event.name)
    }

    fun failure(event: Event, error: Throwable) {
        val level = if (event == Event.WAITING_FOR_RETRY) Level.WARN else Level.ERROR
        val entry = entry(level).addKeyValue("cause", error.javaClass.simpleName)
        error.stackTrace.firstOrNull { it.className.startsWith("xyz.xuminghai.downloader.") }?.let {
            entry.addKeyValue("source", "${it.fileName}:${it.lineNumber}")
        }
        entry.log(event.name)
    }

    fun http(resource: Resource, attempt: Int, status: Int?, retry: Boolean, error: Throwable? = null) {
        val entry = entry(if (retry) Level.WARN else Level.ERROR)
            .addKeyValue("resource", resource)
            .addKeyValue("attempt", attempt)
        status?.let { entry.addKeyValue("status", it) }
        error?.let { entry.addKeyValue("cause", it.javaClass.simpleName) }
        entry.log(if (retry) "HTTP_RETRY" else "HTTP_FAILED")
    }

    fun ffmpeg(exit: Int) {
        entry(if (exit == 0) Level.INFO else Level.ERROR).addKeyValue("exit", exit).log("FFMPEG_EXIT")
    }

    private companion object {
        val logger: Logger = LoggerFactory.getLogger("xyz.xuminghai.downloader.events")
    }
}
