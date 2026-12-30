// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.lifecycle.viewmodel.compose.viewModel
import xyz.xuminghai.downloader.ui.DownloadScreen
import xyz.xuminghai.downloader.ui.DownloadViewModel
import xyz.xuminghai.downloader.ui.FileChoice
import java.awt.Dimension
import java.awt.FileDialog
import java.awt.Frame
import java.nio.file.Path

fun main() = application {
    var closing by remember { mutableStateOf(false) }
    Window(
        onCloseRequest = { closing = true },
        title = "M3U8 下载器",
        state = rememberWindowState(width = 820.dp, height = 740.dp)
    ) {
        window.minimumSize = Dimension(650, 500)
        val model = viewModel { DownloadViewModel() }
        if (closing) {
            LaunchedEffect(model) {
                model.shutdown()
                exitApplication()
            }
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("正在取消任务并清理临时文件…")
            }
        } else {
            DownloadScreen(model) { chooseFile(window, it) }
        }
    }
}

private fun chooseFile(window: Frame, choice: FileChoice): Path? {
    val dialog = when (choice) {
        FileChoice.OUTPUT -> FileDialog(window, "保存 MP4", FileDialog.SAVE).apply { file = "video.mp4" }
        FileChoice.PROGRESS -> FileDialog(window, "选择 index.m3u8resume", FileDialog.LOAD)
    }
    return try {
        dialog.isVisible = true
        val file = dialog.file ?: return null
        val name = if (choice == FileChoice.OUTPUT && !file.endsWith(".mp4", true)) "$file.mp4" else file
        Path.of(dialog.directory, name)
    } finally {
        dialog.dispose()
    }
}
