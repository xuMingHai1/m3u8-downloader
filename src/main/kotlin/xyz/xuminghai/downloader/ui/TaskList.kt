// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.canSave
import xyz.xuminghai.downloader.isFinished
import java.nio.file.Path

private fun DownloadState.description(): String = when (this) {
    DownloadState.Idle, DownloadState.Queued -> "排队中"
    DownloadState.Parsing -> "正在解析播放列表…"
    is DownloadState.Selecting -> "请选择清晰度"
    DownloadState.Saving -> "正在保存进度…"
    is DownloadState.Saved -> "进度已保存至 ${manifest.parent.fileName}"
    is DownloadState.Receiving -> (if (paused) "已暂停" else "下载中") +
        "   $done / $total 个分片   ·   %.1f MiB   ·   平均 %.2f MiB/s".format(
            bytes / 1048576.0, bytesPerSecond / 1048576.0
        )

    is DownloadState.WaitingForRetry -> when {
        total == 0 -> reason
        done == total -> "$reason，已保留全部分片"
        else -> "$reason，已保留 $done / $total 个分片"
    }

    DownloadState.Merging -> "正在合并 MP4…"
    DownloadState.Completed -> "下载完成"
    DownloadState.Cancelled -> "已取消"
    is DownloadState.Failed -> reason
}

@Composable
internal fun TaskCard(output: Path, state: DownloadState, act: (TaskAction) -> Boolean) {
    var conflict by remember(state) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val tone = when (state) {
        is DownloadState.WaitingForRetry, is DownloadState.Failed -> colors.error
        DownloadState.Queued, DownloadState.Cancelled -> colors.onSurfaceVariant
        else -> colors.primary
    }
    Surface(shape = RoundedCornerShape(16.dp)) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text(
                        output.fileName.toString(), fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        output.parent.toString(), style = MaterialTheme.typography.bodySmall, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, color = colors.onSurfaceVariant
                    )
                }
                TaskButtons(state) { action -> conflict = !act(action) }
            }
            when (state) {
                is DownloadState.Receiving -> LinearProgressIndicator(
                    progress = { state.done.toFloat() / state.total }, modifier = Modifier.fillMaxWidth(),
                    trackColor = colors.primaryContainer
                )

                DownloadState.Parsing, DownloadState.Merging, DownloadState.Saving ->
                    LinearProgressIndicator(Modifier.fillMaxWidth(), trackColor = colors.primaryContainer)

                else -> Unit
            }
            Text(
                if (conflict) "该路径已有任务，请等待它结束。" else state.description(),
                color = if (conflict) colors.error else tone, style = MaterialTheme.typography.bodyMedium
            )
        }
    }
}

@Composable
private fun TaskButtons(state: DownloadState, act: (TaskAction) -> Unit) {
    if (state.canSave) SaveProgressButton { act(TaskAction.Save) }
    when (state) {
        is DownloadState.Selecting -> QualityMenu(state) { act(TaskAction.Select(it)) }
        is DownloadState.Receiving -> TextButton(onClick = { act(TaskAction.Pause(!state.paused)) }) {
            Text(if (state.paused) "继续" else "暂停")
        }

        is DownloadState.WaitingForRetry -> Button(onClick = { act(TaskAction.Retry) }) {
            Text(if (state.total > 0 && state.done == state.total) "重试合并" else "重试")
        }

        is DownloadState.Failed, DownloadState.Cancelled ->
            TextButton(onClick = { act(TaskAction.Restart) }) { Text("重新下载") }

        else -> Unit
    }
    if (state.isFinished) {
        TextButton(onClick = { act(TaskAction.Remove) }) { Text("移除") }
    } else {
        OutlinedButton(onClick = { act(TaskAction.Cancel) }) { Text("取消") }
    }
}

@Composable
private fun QualityMenu(state: DownloadState.Selecting, select: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        Button(onClick = { expanded = true }) { Text("选择清晰度") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            state.options.forEachIndexed { index, (bandwidth, resolution) ->
                val label = resolution ?: "流 ${index + 1}"
                DropdownMenuItem(
                    text = { Text("$label  ·  ${formatBitRate(bandwidth.toDouble())}") },
                    onClick = {
                        expanded = false
                        select(index)
                    }
                )
            }
        }
    }
}

@Composable
private fun SaveProgressButton(save: () -> Unit) {
    var confirm by remember { mutableStateOf(false) }
    TextButton(onClick = { confirm = true }) { Text("保存进度") }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("保存进度并停止任务？") },
            text = {
                Text(
                    "将在目标旁保留已下载的分片，包括已解密内容。下次新建任务时输入原地址，载入文件夹中的 " +
                        "index.m3u8resume。恢复成功后，保存的副本仍会占用磁盘空间。"
                )
            },
            confirmButton = {
                Button(onClick = {
                    confirm = false
                    save()
                }) { Text("保存并停止") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("返回") } }
        )
    }
}
