// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.storage

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import xyz.xuminghai.downloader.DownloadFailure
import xyz.xuminghai.downloader.PlaylistDocument
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProgressStoreTest {
    @TempDir
    lateinit var dir: Path

    private fun store(content: String = "playlist") = ProgressStore(
        PlaylistDocument(URI("https://example.org/vod?secret=xyz"), content.encodeToByteArray())
    )

    private suspend fun save(): Path {
        val work = Workspace(dir.resolve("video.mp4"), 2)
        work.part(0).writeText("media")
        work.part(1).writeText("partial")
        work.sizes[0] = 5
        return store().save(work)
    }

    @Test
    fun savesOnlyCompletePartsAndDoesNotPersistSourceDetails(): Unit = runBlocking(Dispatchers.IO) {
        val manifest = save()
        assertFalse(Files.exists(manifest.resolveSibling("1.ts")))
        val content = Files.readAllBytes(manifest).decodeToString()
        assertFalse("secret" in content || "playlist" in content || "example.org" in content)
        val work = Workspace(dir.resolve("new.mp4"), 2)
        store().restore(manifest, work)
        assertEquals("media", Files.readString(work.part(0)))
        assertEquals(listOf(5L, 0L), work.sizes.toList())
        assertFalse(Files.exists(work.part(1)))
    }

    @Test
    fun rejectsChangedPlaylistsTruncatedOrExtendedManifests(): Unit = runBlocking(Dispatchers.IO) {
        val manifest = save()
        fun fresh() = Workspace(dir.resolve("new.mp4"), 2)
        assertFailsWith<DownloadFailure> { store("changed").restore(manifest, fresh()) }
        val valid = Files.readAllBytes(manifest)
        for (data in listOf(valid.copyOf(0), valid.copyOf(43), valid + 0.toByte())) {
            Files.write(manifest, data)
            assertFailsWith<DownloadFailure> { store().restore(manifest, fresh()) }
            assertTrue(Files.isRegularFile(manifest.resolveSibling("0.ts")))
        }
    }
}
