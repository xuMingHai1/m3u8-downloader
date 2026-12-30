// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.nio.file.Path

@Composable
internal fun NewTaskForm(draft: Draft, edit: (Draft) -> Unit, chooseFile: (FileChoice) -> Path?, submit: () -> Unit) {
    Surface(shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("新建任务", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            OutlinedTextField(
                draft.url, { edit(draft.copy(url = it)) }, Modifier.fillMaxWidth(),
                label = { Text("播放列表地址") }, placeholder = { Text("https://…/index.m3u8") },
                singleLine = true
            )
            OutlinedTextField(
                draft.proxy, { edit(draft.copy(proxy = it)) }, Modifier.fillMaxWidth(),
                label = { Text("HTTP 代理（可选）") }, placeholder = { Text("主机:端口") }, singleLine = true
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    draft.file?.toString() ?: "尚未选择 MP4 保存位置", Modifier.weight(1f),
                    color = palette.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                OutlinedButton(onClick = {
                    chooseFile(FileChoice.OUTPUT)?.let { edit(draft.copy(file = it)) }
                }) { Text("选择文件…") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    draft.resume?.toString() ?: "从头下载，或载入之前保存的进度", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant,
                    maxLines = 2, overflow = TextOverflow.Ellipsis
                )
                if (draft.resume == null) {
                    TextButton(onClick = {
                        chooseFile(FileChoice.PROGRESS)?.let { edit(draft.copy(resume = it)) }
                    }) { Text("载入进度…") }
                } else {
                    TextButton(onClick = { edit(draft.copy(resume = null)) }) { Text("取消载入") }
                }
            }
            HorizontalDivider()
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    draft.error ?: "仅下载已获授权的点播内容，不覆盖已有文件。",
                    Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
                    color = if (draft.error == null) palette.onSurfaceVariant else palette.error
                )
                TextButton(onClick = { edit(Draft()) }) { Text("重置") }
                Button(enabled = draft.ready, onClick = submit) { Text("加入下载") }
            }
        }
    }
}
