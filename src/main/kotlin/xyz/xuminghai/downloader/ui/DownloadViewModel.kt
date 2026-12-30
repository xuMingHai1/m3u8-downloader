// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.stateIn
import xyz.xuminghai.downloader.DownloadQueue
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.DownloadTask
import xyz.xuminghai.downloader.download.inputError
import java.nio.file.Path
import kotlin.time.Duration.Companion.seconds

internal data class Draft(
    val url: String = "",
    val proxy: String = "",
    val file: Path? = null,
    val resume: Path? = null,
    val error: String? = null
) {
    val ready: Boolean get() = url.isNotBlank() && file != null
    override fun toString() = "Draft(ready=$ready)"
}

internal data class Statistics(
    val history: List<Double> = List(60) { 0.0 },
    val bytes: Long = 0,
    val peak: Double = 0.0,
    val completed: Int = 0,
    val waiting: Int = 0,
    val failed: Int = 0
)

internal fun statistics(queue: DownloadQueue) = flow {
    var stats = Statistics()
    while (true) {
        delay(1.seconds)
        val rate = queue.sampleBitsPerSecond()
        val states = queue.tasks.value.map { it.state.value }
        stats = Statistics(
            history = stats.history.drop(1) + rate,
            bytes = queue.totalBytes,
            peak = maxOf(stats.peak, rate),
            completed = states.count { it == DownloadState.Completed },
            waiting = states.count { it is DownloadState.WaitingForRetry },
            failed = states.count { it is DownloadState.Failed }
        )
        emit(stats)
    }
}

internal sealed interface TaskAction {
    data class Pause(val paused: Boolean) : TaskAction
    data class Select(val index: Int) : TaskAction
    data object Cancel : TaskAction
    data object Save : TaskAction
    data object Retry : TaskAction
    data object Restart : TaskAction
    data object Remove : TaskAction
}

internal class DownloadViewModel : ViewModel() {
    private val queue = DownloadQueue(viewModelScope)
    private val editing = MutableStateFlow(Draft())
    val draft = editing.asStateFlow()
    val tasks = queue.tasks
    val parallelism = queue.parallelism
    val statistics = statistics(queue).stateIn(viewModelScope, SharingStarted.Eagerly, Statistics())

    fun edit(value: Draft) {
        editing.value = value.copy(error = null)
    }

    fun submit(): Boolean {
        val input = editing.value
        val output = input.file ?: return false
        val url = input.url.trim()
        val proxy = input.proxy.trim()
        val error = inputError(url, proxy)
        if (error != null || queue.add(url, output, proxy, input.resume) == null) {
            editing.value = input.copy(error = error ?: "该路径已有任务，请更换保存位置。")
            return false
        }
        editing.value = Draft()
        return true
    }

    fun act(task: DownloadTask, action: TaskAction): Boolean {
        when (action) {
            is TaskAction.Pause -> task.setPaused(action.paused)
            is TaskAction.Select -> task.select(action.index)
            TaskAction.Cancel -> task.cancel()
            TaskAction.Save -> task.save()
            TaskAction.Retry -> task.retry()
            TaskAction.Remove -> queue.remove(task)
            TaskAction.Restart -> {
                if (task.restart() == null) return false
                queue.remove(task)
            }
        }
        return true
    }

    suspend fun shutdown() = queue.close()
}
