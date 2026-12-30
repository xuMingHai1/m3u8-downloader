// SPDX-FileCopyrightText: 2024 xuMingHai
// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlaylistRegressionTest {
    private val base = URI("https://example.com/video/index.m3u8?token=1")
    private val first = "#EXTINF:10.0,\n000.ts"
    private val second = "#EXTINF:8.0,\nnested/001.ts"
    private val key = "#EXT-X-KEY:METHOD=AES-128,URI=\"keys/key.bin\""
    private val iv = "0x000102030405060708090a0b0c0d0e0f"
    private val change = "#EXT-X-DISCONTINUITY"

    private fun playlist(vararg lines: String) =
        parsePlaylist(lines.joinToString("\n", "#EXTM3U\n", "\n#EXT-X-ENDLIST"))

    private fun invalid(tag: String, detail: String) {
        val error = assertFailsWith<PlaylistException> { playlist(tag, first) }
        assertTrue(error.message.orEmpty().contains("第 2 行"))
        assertTrue(error.message.orEmpty().contains(detail))
    }

    @Test
    fun resolvesSegmentsAndNumbersUnencryptedMedia() {
        val list = playlist(first, second)
        assertEquals(listOf("000.ts", "nested/001.ts").map { URI("https://example.com/video/$it") },
            list.map { base.resolve(it.uri) })
        assertEquals(listOf(0L, 1L), list.map { it.sequence })
        list.forEach { assertNull(it.key) }
    }

    @Test
    fun acceptsBomBlankLinesAndWhitespace() {
        val list = parsePlaylist("\uFEFF#EXTM3U\n\n  #EXTINF:10.0,  \n  000.ts  \n  #EXT-X-ENDLIST  \n")
        assertEquals(URI("https://example.com/video/000.ts"), base.resolve(list.single().uri))
    }

    private fun verifyKey(segment: Segment) {
        assertEquals(URI("https://example.com/video/keys/key.bin"), base.resolve(segment.key!!.uri))
        assertContentEquals(ByteArray(16) { it.toByte() }, segment.initializationVector())
    }

    @Test
    fun parsesExplicitIv() = verifyKey(playlist("$key,IV=$iv", first).single())

    @Test
    fun keepsQuotedCommas() {
        val segment = playlist(key.replace("key.bin", "key,part.bin"), first).single()
        assertEquals(URI("https://example.com/video/keys/key,part.bin"), base.resolve(segment.key!!.uri))
    }

    @Test
    fun acceptsSpacesBetweenAttributes() {
        verifyKey(playlist("#EXT-X-KEY: METHOD = AES-128 , URI = \"keys/key.bin\" , IV = $iv", first).single())
    }

    @Test
    fun usesMediaSequenceAsBigEndianIv() {
        val list = playlist("#EXT-X-MEDIA-SEQUENCE:42", key, first, second)
        assertEquals(2, list.size)
        list.forEachIndexed { i, segment ->
            assertContentEquals(ByteArray(16).apply { this[15] = (42 + i).toByte() }, segment.initializationVector())
        }
    }

    @Test
    fun keepsKeyAcrossDiscontinuity() {
        val list = playlist("$key,IV=$iv", first, change, second)
        assertEquals(2, list.size)
        list.forEach(::verifyKey)
    }

    private fun verifyRotation(vararg tags: String) {
        val list = playlist("$key,IV=0x1", first, *tags, key.replace("key.bin", "new.bin") + ",IV=0x2", second)
        assertEquals(listOf("keys/key.bin", "keys/new.bin"), list.map { it.key?.uri })
        assertEquals(listOf(1, 2), list.map { it.initializationVector().last().toInt() })
    }

    @Test
    fun rotatesAfterDiscontinuity() = verifyRotation(change)

    @Test
    fun rotatesWithoutDiscontinuity() = verifyRotation()

    @Test
    fun clearsKeyOnNone() {
        val list = playlist("$key,IV=$iv", first, "#EXT-X-KEY:METHOD=NONE", second)
        verifyKey(list.first())
        assertNull(list[1].key)
    }

    @Test
    fun rejectsLivePlaylist() {
        val error = assertFailsWith<PlaylistException> { parsePlaylist("#EXTM3U\n$first") }
        assertTrue("结束标签" in error.message.orEmpty())
    }

    @Test
    fun rejectsMasterPlaylist() {
        val error = assertFailsWith<PlaylistException> {
            parsePlaylist("#EXTM3U\n#EXT-X-STREAM-INF:BANDWIDTH=1280000\nlow/index.m3u8")
        }
        assertTrue("主列表" in error.message.orEmpty())
    }

    @Test
    fun rejectsEmptyMedia() {
        val error = assertFailsWith<PlaylistException> { playlist("#EXT-X-VERSION:3") }
        assertTrue("没有媒体分片" in error.message.orEmpty())
    }

    @Test
    fun reportsInvalidIv() = invalid("$key,IV=invalid", "EXT-X-KEY.IV")

    @Test
    fun reportsInvalidSequence() = invalid("#EXT-X-MEDIA-SEQUENCE:abc", "EXT-X-MEDIA-SEQUENCE")

    @Test
    fun reportsMissingKeyUri() = invalid("#EXT-X-KEY:METHOD=AES-128,IV=$iv", "EXT-X-KEY.URI")

    @Test
    fun reportsUnclosedQuote() = invalid(key.dropLast(1) + ",IV=$iv", "引号未闭合")
}
