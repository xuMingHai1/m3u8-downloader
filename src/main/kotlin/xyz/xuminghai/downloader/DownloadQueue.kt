// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import xyz.xuminghai.downloader.download.DownloadRequest
import java.nio.file.Path

internal class DownloadPool(parallelism: Int) {
    val slots = Semaphore(parallelism)
    val meter = TransferMeter()
}

internal class DownloadTask(
    val id: Long,
    val output: Path,
    private val downloader: Downloader,
    private val job: Job,
    @Volatile private var restartAction: (() -> DownloadTask?)?
) {
    val state = downloader.state

    init {
        job.invokeOnCompletion {
            if (state.value == DownloadState.Completed || state.value is DownloadState.Saved) restartAction = null
        }
    }

    fun cancel() = job.cancel()
    fun setPaused(paused: Boolean) = downloader.setPaused(paused)
    fun retry() = downloader.retry()
    fun select(index: Int) = downloader.select(index)
    fun save() = downloader.save()
    fun restart(): DownloadTask? = when (state.value) {
        is DownloadState.Failed, DownloadState.Cancelled -> restartAction?.invoke()
        else -> null
    }
}

// 任务列表的增删由界面发起。失败或取消后可按原参数重新下载，成功后释放请求参数。
internal class DownloadQueue(parent: CoroutineScope, val parallelism: Int = 2) {
    private val lifetime = SupervisorJob(parent.coroutineContext[Job])
    private val scope = CoroutineScope(parent.coroutineContext + lifetime)
    private val pool = DownloadPool(parallelism)
    private val entries = MutableStateFlow<List<DownloadTask>>(emptyList())
    val tasks = entries.asStateFlow()

    @Synchronized
    fun add(url: String, target: Path, proxy: String = "", resume: Path? = null): DownloadTask? {
        val output = target.toAbsolutePath().normalize()
        if (!lifetime.isActive || entries.value.any { it.output == output && !it.state.value.isFinished }) return null
        val downloader = Downloader()
        // 按入队顺序申请许可，网络与文件操作在 Downloader 内切到 IO 调度器。
        val job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
            downloader.download(DownloadRequest(url, output, proxy, resume), pool)
        }
        val task = DownloadTask(downloader.id, output, downloader, job) { add(url, output, proxy, resume) }
        entries.value += task
        return task
    }

    @Synchronized
    fun remove(task: DownloadTask) {
        if (task.state.value.isFinished) entries.value -= task
    }

    fun sampleBitsPerSecond(): Double = pool.meter.sampleBitsPerSecond()
    val totalBytes: Long get() = pool.meter.totalBytes

    suspend fun close() = lifetime.cancelAndJoin()
}
