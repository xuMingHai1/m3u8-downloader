// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.playlist

import xyz.xuminghai.downloader.PlaylistException
import xyz.xuminghai.downloader.parsePlaylist
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class VariantsTest {
    private val base = URI("https://example.org/root/master.m3u8?key=private")
    private val tag = "#EXT-X-STREAM-INF:BANDWIDTH=2000000"

    @Test
    fun supportsQuotedCodecListsAndFiltersExternalAudio() {
        val variants = parseVariants(
            """
            #EXTM3U
            #EXT-X-MEDIA:TYPE=AUDIO,GROUP-ID="a",NAME="en",URI="audio.m3u8"
            $tag,AUDIO="a"
            video-only.m3u8
            $tag,CODECS="avc1,mp4a",RESOLUTION=1280x720
            # comment
            ./standalone.m3u8
            """.trimIndent(), base
        )
        assertEquals(Quality(2_000_000, "1280x720"), variants.single().quality)
        assertEquals(URI("https://example.org/root/standalone.m3u8"), variants.single().playlist)
    }

    @Test
    fun rejectsIncompleteOrMixedMasterLists() {
        val invalid = listOf(
            "$tag\n", "$tag\n$tag\na", "$tag\na\n#EXTINF:1,\nb",
            "$tag\na\n#EXT-X-ENDLIST", "$tag,AUDIO=\"alternate\"\na",
            "$tag\na\n#EXT-X-DISCONTINUITY", "#EXT-X-PLAYLIST-TYPE:VOD\n$tag\na",
            "$tag\na\n#EXT-X-STREAM-INF",
            "#EXT-X-STREAM-INF:RESOLUTION=720x480\na", "$tag,BANDWIDTH=1\na",
            "#EXT-X-STREAM-INF:BANDWIDTH=0\na", "$tag,RESOLUTION=unknown\na",
            "$tag\ninvalid uri", "#EXT-X-SESSION-KEY:METHOD=AES-128\n$tag\na"
        )
        invalid.forEach { content ->
            assertFailsWith<PlaylistException>(content) { parseVariants("#EXTM3U\n$content", base) }
        }
        assertFailsWith<PlaylistException> { parsePlaylist("#EXTM3U\n$tag\na\n#EXT-X-ENDLIST") }
        assertTrue(parseVariants("#EXTM3U\n#EXTINF:1,\na\n#EXT-X-ENDLIST", base).isEmpty())
    }
}
