// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.playlist

import xyz.xuminghai.downloader.PlaylistException
import xyz.xuminghai.downloader.parseAttributes
import java.net.URI

data class Quality(val bandwidth: Long, val resolution: String?)

internal class Variant(val playlist: URI, val quality: Quality)

internal fun isMasterTag(line: String) = when (line.substringBefore(':')) {
    "#EXT-X-STREAM-INF", "#EXT-X-I-FRAME-STREAM-INF", "#EXT-X-MEDIA", "#EXT-X-SESSION-DATA",
    "#EXT-X-SESSION-KEY" -> true

    else -> false
}

private val resolution = Regex("[1-9][0-9]*x[1-9][0-9]*")
private val mediaTags = setOf(
    "#EXTINF", "#EXT-X-BYTERANGE", "#EXT-X-DISCONTINUITY", "#EXT-X-KEY", "#EXT-X-MAP",
    "#EXT-X-PROGRAM-DATE-TIME", "#EXT-X-DATERANGE", "#EXT-X-TARGETDURATION", "#EXT-X-MEDIA-SEQUENCE",
    "#EXT-X-DISCONTINUITY-SEQUENCE", "#EXT-X-ENDLIST", "#EXT-X-PLAYLIST-TYPE", "#EXT-X-I-FRAMES-ONLY",
    "#EXT-X-GAP", "#EXT-X-PART", "#EXT-X-SKIP"
)

// 仅接受可独立下载的变体。外置音视频轨需要额外同步，不能静默丢弃音轨。
internal fun parseVariants(text: String, base: URI): List<Variant> {
    if (text.lineSequence().none { isMasterTag(it.trim()) }) return emptyList()
    val variants = mutableListOf<Variant>()
    var pending: Quality? = null
    var externalTracks = false
    text.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, raw ->
        val line = raw.trim()
        fun invalid(): Nothing = throw PlaylistException("第 ${index + 1} 行主列表格式错误")
        when {
            index == 0 -> if (line != "#EXTM3U") invalid()
            line.isEmpty() -> Unit
            line.startsWith("#EXT-X-STREAM-INF:") -> {
                if (pending != null) invalid()
                val fields = parseAttributes(line.substringAfter(':'), ::invalid)
                val rate = fields["BANDWIDTH"]?.toLongOrNull()?.takeIf { it > 0 } ?: invalid()
                val size = fields["RESOLUTION"]?.also { if (!resolution.matches(it)) invalid() }
                externalTracks = "AUDIO" in fields || "VIDEO" in fields
                pending = Quality(rate, size)
            }

            line.startsWith("#EXT-X-SESSION-KEY:") -> throw PlaylistException("暂不支持主列表会话密钥")
            line.substringBefore(':') in mediaTags || line == "#EXT-X-STREAM-INF" -> invalid()
            line.startsWith("#EXT") && pending != null -> invalid()
            line.startsWith('#') -> Unit
            else -> {
                val quality = pending ?: invalid()
                val uri = try {
                    base.resolve(line)
                } catch (_: IllegalArgumentException) {
                    invalid()
                }
                if (!externalTracks) variants += Variant(uri, quality)
                pending = null
            }
        }
    }
    if (pending != null) throw PlaylistException("主列表缺少媒体地址")
    if (variants.isEmpty()) throw PlaylistException("主列表没有可独立下载的音视频流")
    return variants.sortedByDescending { it.quality.bandwidth }
}
