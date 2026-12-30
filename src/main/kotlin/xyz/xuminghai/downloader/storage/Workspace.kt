// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.storage

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.logging.Event
import xyz.xuminghai.downloader.logging.TaskLog
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.fileSize
import kotlin.io.path.isRegularFile

// 只管理本次任务新建的目录。已保存的进度和用户指定的 MP4 从不参与临时目录清理。
internal class Workspace(val target: Path, count: Int) {
    val dir: Path = Files.createTempDirectory(Files.createDirectories(target.parent), ".m3u8-")
    val sizes = LongArray(count)
    private var retained = false

    fun part(index: Int): Path = dir.resolve("$index.ts")

    suspend fun recheck() {
        sizes.forEachIndexed { index, size ->
            currentCoroutineContext().ensureActive()
            if (size > 0 && !matches(index, size)) sizes[index] = 0
        }
    }

    private fun matches(index: Int, size: Long): Boolean {
        val file = part(index)
        return file.isRegularFile(NOFOLLOW_LINKS) && file.fileSize() == size
    }

    fun publish() {
        Files.move(dir.resolve("merged.mp4"), target)
    }

    fun retain(): Path {
        val suffix = dir.fileName.toString().removePrefix(".m3u8-")
        val saved = target.resolveSibling("${target.fileName}.progress-$suffix")
        Files.move(dir, saved)
        retained = true
        return saved.resolve(MANIFEST)
    }

    @OptIn(ExperimentalPathApi::class)
    fun cleanup(log: TaskLog) {
        if (retained) return
        try {
            dir.deleteRecursively()
        } catch (e: IOException) {
            log.failure(Event.CLEANUP_FAILED, e)
        }
    }
}

internal fun requireNewOutput(target: Path) {
    if (target.exists(NOFOLLOW_LINKS)) throw DownloadFailure("目标文件已存在，请更换文件名")
}
