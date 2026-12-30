// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.nio.file.Path

internal val palette = lightColorScheme(
    primary = Color(0xff00695c),
    primaryContainer = Color(0xffd3f4ea),
    onPrimaryContainer = Color(0xff005448),
    background = Color(0xfff2f6f5),
    onBackground = Color(0xff152d2a),
    onSurface = Color(0xff152d2a),
    onSurfaceVariant = Color(0xff526662),
    outline = Color(0xff829691),
    outlineVariant = Color(0xffd8e3df),
    surface = Color.White
)

internal enum class FileChoice { OUTPUT, PROGRESS }

@Composable
internal fun DownloadScreen(model: DownloadViewModel, chooseFile: (FileChoice) -> Path?) {
    val tasks by model.tasks.collectAsState()
    val scroll = rememberLazyListState()
    var showForm by remember { mutableStateOf(tasks.isEmpty()) }
    QueueLayout(
        count = tasks.size,
        parallelism = model.parallelism,
        expanded = showForm || tasks.isEmpty(),
        scroll = scroll,
        toggle = {
            showForm = !showForm
            scroll.requestScrollToItem(0)
        },
        form = {
            val draft by model.draft.collectAsState()
            NewTaskForm(draft, model::edit, chooseFile) {
                if (model.submit()) {
                    showForm = false
                    scroll.requestScrollToItem(model.tasks.value.size)
                }
            }
        },
        footer = {
            val stats by model.statistics.collectAsState()
            TransferFooter(stats)
        }
    ) {
        items(tasks, key = { it.id }) { task ->
            val state by task.state.collectAsState()
            TaskCard(task.output, state) { action ->
                val accepted = model.act(task, action)
                if (accepted && action == TaskAction.Restart) scroll.requestScrollToItem(tasks.size)
                accepted
            }
        }
    }
}

@Composable
internal fun QueueLayout(
    count: Int,
    parallelism: Int,
    expanded: Boolean,
    toggle: () -> Unit,
    form: @Composable () -> Unit,
    footer: @Composable () -> Unit,
    scroll: LazyListState = rememberLazyListState(),
    cards: LazyListScope.() -> Unit
) {
    var about by remember { mutableStateOf(false) }
    MaterialTheme(colorScheme = palette) {
        if (about) AboutDialog { about = false }
        Column(Modifier.fillMaxSize().background(palette.background)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 28.dp, vertical = 18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "M3U8 下载器", Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                TextButton(onClick = { about = true }) { Text("关于与支持") }
                if (count > 0) {
                    Spacer(Modifier.width(12.dp))
                    Button(onClick = toggle) { Text(if (expanded) "收起表单" else "＋ 新建任务") }
                }
            }
            LazyColumn(
                state = scroll, modifier = Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = 28.dp, end = 28.dp, bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (expanded) item(key = "form") { form() }
                item(key = "heading") {
                    Row(Modifier.padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "任务列表", style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f)
                        )
                        Text(
                            "共 $count 项   ·   最多同时运行 $parallelism 项",
                            style = MaterialTheme.typography.bodySmall, color = palette.onSurfaceVariant
                        )
                    }
                }
                if (count == 0) item {
                    Text(
                        "暂无任务。添加后可在这里查看进度、暂停或重试。", color = palette.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
                cards()
            }
            footer()
        }
    }
}
