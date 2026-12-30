// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.DownloadState.Receiving
import xyz.xuminghai.downloader.canSave
import xyz.xuminghai.downloader.logging.Event
import xyz.xuminghai.downloader.logging.TaskLog

// 只有下载协程推进阶段。来自界面的命令必须与当前阶段匹配，过期的点击直接忽略。
internal class DownloadControl(private val log: TaskLog) {
    private val status = MutableStateFlow<DownloadState>(DownloadState.Idle)
    val state = status.asStateFlow()
    val paused: Boolean get() = (state.value as? Receiving)?.paused == true
    var selection: Int? = null
        private set

    @Synchronized
    fun reset() {
        selection = null
        status.value = DownloadState.Idle
    }

    fun show(next: DownloadState) {
        status.value = next
    }

    fun setPaused(paused: Boolean) {
        while (true) {
            val current = state.value as? Receiving ?: return
            if (current.paused == paused) return
            if (status.compareAndSet(current, current.copy(paused = paused))) {
                log.event(if (paused) Event.PAUSED else Event.RESUMED, current.done, current.total)
                return
            }
        }
    }

    @Synchronized
    fun select(index: Int) {
        val current = state.value as? DownloadState.Selecting ?: return
        if (index !in current.options.indices) return
        selection = index
        // 先发布选项，再唤醒等待者。并发取消已经结束任务时，不能回到排队状态。
        if (status.compareAndSet(current, DownloadState.Queued)) log.event(Event.SELECTED)
    }

    fun retry() {
        val current = state.value as? DownloadState.WaitingForRetry ?: return
        if (status.compareAndSet(current, DownloadState.Queued)) log.event(Event.RETRY)
    }

    fun save() {
        val current = state.value
        if (current.canSave) status.compareAndSet(current, DownloadState.Saving)
    }

    fun received(size: Long, average: (Long) -> Double) {
        status.update { state ->
            check(state is Receiving)
            val bytes = state.bytes + size
            state.copy(done = state.done + 1, bytes = bytes, bytesPerSecond = average(bytes))
        }
    }

    // 与最后一个暂停命令竞争。只有全部收尾才能保存进度或开始合并。
    fun beginMerge(): Boolean {
        while (true) {
            val current = state.value as? Receiving ?: return false
            if (current.paused || current.done != current.total) {
                if (status.compareAndSet(current, current.copy(settled = true))) return false
            } else {
                if (status.compareAndSet(current, DownloadState.Merging)) return true
            }
        }
    }

    suspend fun awaitCommand() {
        while (true) {
            val current = status.first {
                it is DownloadState.Saving || it is DownloadState.Queued || (it is Receiving && !it.paused)
            }
            if (current !is Receiving || status.compareAndSet(current, DownloadState.Queued)) return
        }
    }
}
