// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Locale

internal fun formatBitRate(rate: Double): String = when {
    rate >= 1e9 -> "%.2f Gbit/s".format(Locale.ROOT, rate / 1e9)
    rate >= 1e6 -> "%.2f Mbit/s".format(Locale.ROOT, rate / 1e6)
    rate >= 1e3 -> "%.2f kbit/s".format(Locale.ROOT, rate / 1e3)
    else -> "%.0f bit/s".format(Locale.ROOT, rate)
}

@Composable
internal fun TransferFooter(stats: Statistics) {
    var showReport by remember { mutableStateOf(false) }
    if (showReport) StatisticsDialog(stats) { showReport = false }
    val history = stats.history
    val colors = MaterialTheme.colorScheme
    HorizontalDivider()
    Surface {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("总下载速率", style = MaterialTheme.typography.bodyMedium)
            Text(
                formatBitRate(history.last()), Modifier.weight(1f), color = colors.primary,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold
            )
            Text("近 60 秒", style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Canvas(Modifier.width(132.dp).height(28.dp)) {
                val peak = history.max().coerceAtLeast(1.0)
                fun point(index: Int) = Offset(
                    size.width * index / history.lastIndex,
                    (size.height - 2.dp.toPx()) * (1f - (history[index] / peak).toFloat()) + 1.dp.toPx()
                )
                for (index in 1..history.lastIndex) {
                    val color = if (history[index - 1] == 0.0 && history[index] == 0.0) colors.outlineVariant
                    else colors.primary
                    drawLine(color, point(index - 1), point(index), 2.dp.toPx(), StrokeCap.Round)
                }
            }
            TextButton(onClick = { showReport = true }) { Text("统计") }
        }
    }
}

@Composable
private fun StatisticsDialog(stats: Statistics, close: () -> Unit) {
    AlertDialog(
        onDismissRequest = close,
        title = { Text("本次运行统计") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("累计接收   %.2f MiB".format(stats.bytes / 1048576.0))
                Text("峰值速率   ${formatBitRate(stats.peak)}")
                HorizontalDivider()
                Text("当前列表   完成 ${stats.completed}   待重试 ${stats.waiting}   失败 ${stats.failed}")
                Text("接收量包含重试流量。每秒更新，退出后清空。", style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } }
    )
}
