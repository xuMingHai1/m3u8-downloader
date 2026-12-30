// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import xyz.xuminghai.downloader.playlist.Quality
import java.nio.file.Path

// 仅用于可直接展示给用户的错误。外部异常由调用方转换为不含敏感信息的说明。
internal class DownloadFailure(message: String, val retryable: Boolean = false) : Exception(message)

sealed interface DownloadState {
    data object Idle : DownloadState
    data object Queued : DownloadState
    data object Parsing : DownloadState
    data class Selecting(val options: List<Quality>) : DownloadState
    data class Receiving(
        val done: Int,
        val total: Int,
        val paused: Boolean = false,
        val bytes: Long = 0,
        val bytesPerSecond: Double = 0.0,
        val settled: Boolean = false
    ) : DownloadState

    data class WaitingForRetry(val reason: String, val done: Int, val total: Int) : DownloadState
    data object Saving : DownloadState
    data class Saved(val manifest: Path) : DownloadState
    data object Merging : DownloadState
    data object Completed : DownloadState
    data object Cancelled : DownloadState
    data class Failed(val reason: String) : DownloadState
}

internal val DownloadState.isFinished: Boolean
    get() = this is DownloadState.Failed || this is DownloadState.Saved ||
        this == DownloadState.Completed || this == DownloadState.Cancelled

internal val DownloadState.canSave: Boolean
    get() = when (this) {
        is DownloadState.Receiving -> paused && settled && done > 0
        is DownloadState.WaitingForRetry -> done > 0
        else -> false
    }
