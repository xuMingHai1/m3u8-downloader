// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.logging

import io.github.oshai.kotlinlogging.KotlinLogging
import io.github.oshai.kotlinlogging.Level
import kotlin.time.TimeSource

private val logger = KotlinLogging.logger("xyz.xuminghai.downloader.events")

internal enum class Resource { PLAYLIST, KEY, SEGMENT }

internal enum class Event {
    QUEUED, PARSING, SELECT_QUALITY, SELECTED, RECEIVING, PAUSED, RESUMED, RETRY, WAITING_FOR_RETRY,
    RESTORED, SAVED, MERGING, COMPLETED, CANCELLED, FAILED, CLEANUP_FAILED
}

// 只记录受控事件、数值、异常类型和源码位置。Throwable 可能含 URL、路径或响应正文，禁止传给后端。
internal class TaskLog(val id: Long) {
    private val started = TimeSource.Monotonic.markNow()

    private fun log(level: Level, name: String, fields: MutableMap<String, Any>.() -> Unit) {
        logger.at(level) {
            message = name
            payload = buildMap<String, Any>(5) {
                put("task", id)
                put("elapsedMs", started.elapsedNow().inWholeMilliseconds)
                fields()
            }
        }
    }

    fun event(event: Event, done: Int? = null, total: Int? = null, bytes: Long? = null) {
        log(Level.INFO, event.name) {
            done?.let { put("done", it) }
            total?.let { put("total", it) }
            bytes?.let { put("bytes", it) }
        }
    }

    fun failure(event: Event, error: Throwable) {
        val level = if (event == Event.WAITING_FOR_RETRY) Level.WARN else Level.ERROR
        log(level, event.name) {
            put("cause", error.javaClass.simpleName)
            error.stackTrace.firstOrNull { it.className.startsWith("xyz.xuminghai.downloader.") }?.let {
                put("source", "${it.fileName}:${it.lineNumber}")
            }
        }
    }

    fun http(resource: Resource, attempt: Int, status: Int?, retry: Boolean, error: Throwable? = null) {
        log(if (retry) Level.WARN else Level.ERROR, if (retry) "HTTP_RETRY" else "HTTP_FAILED") {
            put("resource", resource)
            put("attempt", attempt)
            status?.let { put("status", it) }
            error?.let { put("cause", it.javaClass.simpleName) }
        }
    }

    fun ffmpeg(exit: Int) {
        log(if (exit == 0) Level.INFO else Level.ERROR, "FFMPEG_EXIT") { put("exit", exit) }
    }
}
