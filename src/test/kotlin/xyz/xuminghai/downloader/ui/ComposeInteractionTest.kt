// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runComposeUiTest
import androidx.lifecycle.viewmodel.compose.viewModel
import xyz.xuminghai.downloader.DownloadState
import xyz.xuminghai.downloader.playlist.Quality
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ComposeInteractionTest {
    @Test
    fun validatesAndResetsTheRealFormWithWindowViewModel() = runComposeUiTest {
        setContent {
            val model = viewModel { DownloadViewModel() }
            DownloadScreen(model) { Path.of("sample.mp4") }
        }
        onNodeWithText("加入下载").assertIsNotEnabled()
        onAllNodes(hasSetTextAction())[0].performTextInput("not a URL")
        onNodeWithText("选择文件…").performClick()
        onNodeWithText("加入下载").assertIsEnabled().performClick()
        onNodeWithText("播放列表地址格式错误").assertIsDisplayed()
        onNodeWithText("重置").performClick()
        onNodeWithText("加入下载").assertIsNotEnabled()
        onNodeWithText("统计").performClick()
        onNodeWithText("本次运行统计").assertIsDisplayed()
        onNodeWithText("关闭").performClick()
    }

    @Test
    fun sendsTheSelectedVariantIndex() = runComposeUiTest {
        val state = DownloadState.Selecting(listOf(Quality(8_000_000, "1920x1080"), Quality(2_000_000, "1280x720")))
        var action: TaskAction? = null
        setContent {
            MaterialTheme {
                TaskCard(Path.of("test", "sample.mp4"), state) {
                    action = it
                    true
                }
            }
        }
        onNodeWithText("选择清晰度").performClick()
        onNodeWithText("1280x720", substring = true).performClick()
        assertEquals(TaskAction.Select(1), action)
    }

    @Test
    fun savingDecryptedPartsRequiresConfirmation() = runComposeUiTest {
        var action: TaskAction? = null
        val state = DownloadState.Receiving(1, 2, paused = true, settled = true)
        setContent {
            MaterialTheme {
                TaskCard(Path.of("test", "sample.mp4"), state) {
                    action = it
                    true
                }
            }
        }
        onNodeWithText("保存进度").performClick()
        onNodeWithText("返回").performClick()
        assertNull(action)
        onNodeWithText("保存进度").performClick()
        onNodeWithText("保存并停止").performClick()
        assertEquals(TaskAction.Save, action)
    }
}
