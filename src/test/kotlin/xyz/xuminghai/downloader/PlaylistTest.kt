// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import kotlin.test.*

class PlaylistTest {
    @Test
    fun keyRotationAndSequence() {
        val list = parsePlaylist(
            """
            #EXTM3U
            #EXT-X-MEDIA-SEQUENCE:42
            #EXT-X-KEY:METHOD=AES-128,URI="a,b",IV=0x1
            #EXTINF:2.2,
            a.ts
            #EXT-X-KEY:METHOD=NONE
            #EXTINF:3,
            b.ts
            #EXT-X-ENDLIST
            """.trimIndent()
        )
        assertEquals(KeySpec("a,b", "1".padStart(32, '0')), list.first().key)
        assertNull(list.last().key)
        assertEquals(43L, list.last().sequence)
    }

    @Test
    fun rejectsPartialOrUnsupportedLists() {
        val media = "#EXTINF:1,\na.ts\n#EXT-X-ENDLIST"
        for (tag in listOf("#EXT-X-BYTERANGE:4", "#EXT-X-MAP:URI=\"x\"", "#EXT-X-KEY:METHOD=SAMPLE-AES",
            "#EXT-X-STREAM-INF:BANDWIDTH=1", "#EXTINF:1,", "#EXT-X-KEY:METHOD=AES-128,URI=\"x\",IV=0xZZ")) {
            assertFailsWith<PlaylistException> { parsePlaylist("#EXTM3U\n$tag\n$media") }
        }
        assertFailsWith<PlaylistException> { parsePlaylist("#EXTM3U\n#EXTINF:1,\na.ts") }
        assertEquals("a.ts", parsePlaylist("\uFEFF#EXTM3U\r\n$media").single().uri)
    }
}
