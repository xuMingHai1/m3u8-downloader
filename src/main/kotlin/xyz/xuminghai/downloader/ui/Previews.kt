// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.tooling.preview.Preview
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.playlist.Quality
import java.nio.file.Path

@Preview(name = "新建任务", widthDp = 820, heightDp = 740)
@Composable
internal fun FormPreview() {
    QueueLayout(
        count = 0,
        parallelism = 2,
        expanded = true,
        toggle = {},
        form = { NewTaskForm(Draft(), {}, { null }, {}) },
        footer = { TransferFooter(Statistics()) }
    ) {}
}

@Preview(name = "任务列表", widthDp = 820, heightDp = 740)
@Composable
internal fun QueuePreview() {
    SampleQueue()
}

@Composable
internal fun SampleQueue(onAction: (Int, TaskAction) -> Unit = { _, _ -> }, onNew: () -> Unit = {}) {
    val rows = listOf(
        "海岸日出.mp4" to DownloadState.Receiving(86, 120, bytes = 182_000_000, bytesPerSecond = 3_420_000.0),
        "山间延时摄影.mp4" to DownloadState.Receiving(12, 48, true, 43_100_000, 1_810_000.0, settled = true),
        "城市夜景.mp4" to DownloadState.WaitingForRetry("服务器返回 HTTP 503", 38, 40),
        "森林漫步.mp4" to DownloadState.Completed
    )
    val history = listOf(
        0, 0, 0, 3, 8, 12, 10, 15, 16, 14, 14, 17, 24, 26, 25, 21, 17, 18, 20, 21,
        22, 25, 22, 23, 24, 17, 8, 8, 5, 2, 0, 0, 0, 2, 4, 13, 18, 21, 19, 17,
        20, 23, 21, 24, 25, 21, 21, 24, 28, 30, 33, 27, 16, 17, 21, 20, 19, 25, 22, 21
    ).map { it * 1e6 }
    val stats = Statistics(history, bytes = 225_100_000, peak = history.max(), completed = 1, waiting = 1)
    QueueLayout(rows.size, 2, false, onNew, {}, { TransferFooter(stats) }) {
        items(rows.size) { index ->
            val [name, state] = rows[index]
            TaskCard(Path.of("视频", "素材", name), state) { action ->
                onAction(index, action)
                true
            }
        }
    }
}

@Preview(name = "等待选流", widthDp = 630, heightDp = 140)
@Composable
internal fun QualityPreview() {
    MaterialTheme(colorScheme = palette) {
        val variants = listOf(Quality(5_000_000, "1920x1080"), Quality(2_500_000, "1280x720"))
        TaskCard(Path.of("视频", "素材", "风景.mp4"), DownloadState.Selecting(variants)) { true }
    }
}
