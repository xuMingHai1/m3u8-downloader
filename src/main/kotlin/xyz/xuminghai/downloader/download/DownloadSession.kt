// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.isFinished
import xyz.xuminghai.downloader.logging.Event
import xyz.xuminghai.downloader.logging.TaskLog
import xyz.xuminghai.downloader.parsePlaylist
import xyz.xuminghai.downloader.playlist.Variant
import xyz.xuminghai.downloader.playlist.parseVariants
import xyz.xuminghai.downloader.storage.ProgressStore
import xyz.xuminghai.downloader.storage.Workspace
import xyz.xuminghai.downloader.storage.requireNewOutput
import java.io.IOException
import java.net.URI
import java.nio.file.Path

internal class DownloadRequest(
    val url: String,
    val target: Path,
    val proxy: String = "",
    val resume: Path? = null
)

internal class DownloadSession(
    private val request: DownloadRequest,
    private val control: DownloadControl,
    private val log: TaskLog,
    private val merger: MediaMerger,
    private val slots: Semaphore?,
    private val openSource: () -> MediaSource
) {
    private var variants: List<Variant> = emptyList()
    private var media: PreparedMedia? = null

    private class PreparedMedia(
        val files: Workspace,
        val progress: ProgressStore,
        val transfer: SegmentTransfer
    )

    suspend fun run() {
        try {
            while (true) {
                try {
                    if (slots == null) runRound() else slots.withPermit { runRound() }
                } catch (failure: DownloadFailure) {
                    if (slots == null || !failure.retryable) throw failure
                    log.failure(Event.WAITING_FOR_RETRY, failure)
                    val sizes = media?.files?.sizes
                    control.show(
                        DownloadState.WaitingForRetry(
                            failure.message.orEmpty(), sizes?.count { it > 0 } ?: 0, sizes?.size ?: 0
                        )
                    )
                }
                if (control.state.value.isFinished) return
                // 暂停、选择清晰度和等待重试都不能占用并发名额。
                control.awaitCommand()
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { media?.files?.cleanup(log) }
        }
    }

    private suspend fun runRound() = withContext(Dispatchers.IO) {
        if (control.state.value == DownloadState.Saving) {
            saveProgress(checkNotNull(media))
            return@withContext
        }
        requireNewOutput(request.target)
        val files = openSource().use { source ->
            val current = media ?: prepare(source) ?: return@withContext
            current.transfer.receive(source, control, log)
            current.files
        }
        if (control.beginMerge()) merge(files)
    }

    private suspend fun prepare(source: MediaSource): PreparedMedia? {
        control.show(DownloadState.Parsing)
        log.event(Event.PARSING)
        val address = control.selection?.let { variants[it].playlist } ?: URI.create(request.url.trim())
        val document = source.playlist(address)
        val text = document.content.decodeToString(throwOnInvalidSequence = true)
        if (slots != null && variants.isEmpty()) {
            variants = parseVariants(text, document.base)
            if (variants.isNotEmpty()) {
                control.show(DownloadState.Selecting(variants.map { it.quality }))
                log.event(Event.SELECT_QUALITY, total = variants.size)
                return null
            }
        }
        val segments = parsePlaylist(text)
        merger.checkAvailable()
        val files = Workspace(request.target, segments.size)
        try {
            val progress = ProgressStore(document)
            request.resume?.let {
                progress.restore(it, files)
                log.event(Event.RESTORED, files.sizes.count { size -> size > 0 }, segments.size)
            }
            return PreparedMedia(files, progress, SegmentTransfer(document.base, segments, files)).also { media = it }
        } finally {
            if (media == null) files.cleanup(log)
        }
    }

    private suspend fun saveProgress(current: PreparedMedia) {
        val files = current.files
        val manifest = try {
            current.progress.save(files)
        } catch (_: IOException) {
            throw DownloadFailure("进度保存失败，请检查文件权限和可用空间", retryable = true)
        }
        control.show(DownloadState.Saved(manifest))
        log.event(Event.SAVED, files.sizes.count { it > 0 }, files.sizes.size)
    }

    private suspend fun merge(files: Workspace) {
        log.event(Event.MERGING, total = files.sizes.size)
        merger.merge(files.dir, files.sizes.size)
        currentCoroutineContext().ensureActive()
        // 发布和成功状态之间不挂起，以免成功的移动被报告为取消。
        files.publish()
        control.show(DownloadState.Completed)
        log.event(Event.COMPLETED, total = files.sizes.size, bytes = files.sizes.sum())
    }
}
