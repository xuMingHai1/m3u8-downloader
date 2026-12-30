// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import xyz.xuminghai.downloader.ui.FormPreview
import xyz.xuminghai.downloader.ui.SampleQueue
import xyz.xuminghai.downloader.ui.TaskAction
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class DesktopTest {
    private fun ImageComposeScene.snapshot(name: String) {
        render().use { image ->
            assertEquals(820, image.width)
            assertEquals(740, image.height)
            val path = Path.of("target/desktop/$name.png")
            Files.createDirectories(path.parent)
            requireNotNull(image.encodeToData()).use { Files.write(path, it.bytes) }
        }
    }

    private fun SemanticsNode.descendants(): List<SemanticsNode> =
        listOf(this) + children.flatMap { it.descendants() }

    private fun ImageComposeScene.click(text: String) {
        val nodes = semanticsOwners.flatMap { it.rootSemanticsNode.descendants() }
        val button = nodes.single { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true &&
                node.config.getOrNull(SemanticsActions.OnClick) != null
        }
        assertTrue(button.config[SemanticsActions.OnClick].action!!.invoke())
    }

    @Test
    fun rendersMaterialWithDesktopRuntime(): Unit = runBlocking(Dispatchers.Swing) {
        val scene = ImageComposeScene(width = 820, height = 740, coroutineContext = coroutineContext) {
            FormPreview()
        }
        try {
            scene.snapshot("preview")
        } finally {
            scene.close()
        }
    }

    @Test
    fun rendersQueueAndRoutesActionsToTheCorrectRows(): Unit = runBlocking(Dispatchers.Swing) {
        val actions = mutableListOf<Pair<Int, TaskAction>>()
        var added = false
        val scene = ImageComposeScene(width = 820, height = 740, coroutineContext = coroutineContext) {
            SampleQueue({ index, action -> actions.add(index to action) }, { added = true })
        }
        try {
            scene.snapshot("preview-queue")
            for (label in listOf("暂停", "继续", "重试", "移除", "＋ 新建任务")) scene.click(label)
            assertTrue(added)
            assertEquals(
                listOf(
                    0 to TaskAction.Pause(true),
                    1 to TaskAction.Pause(false),
                    2 to TaskAction.Retry,
                    3 to TaskAction.Remove
                ),
                actions
            )
        } finally {
            scene.close()
        }
    }
}
