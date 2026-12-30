// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import xyz.xuminghai.downloader.playlist.isMasterTag
import java.net.URI
import java.nio.ByteBuffer

internal class PlaylistDocument(val base: URI, val content: ByteArray)

data class KeySpec(val uri: String, val iv: String?)
data class Segment(val uri: String, val sequence: Long, val key: KeySpec?) {
    internal fun initializationVector(): ByteArray = key?.iv?.hexToByteArray()
        ?: ByteBuffer.allocate(16).putLong(8, sequence).array()
}

class PlaylistException(message: String) : IllegalArgumentException(message)

private val attribute = Regex("""\s*([A-Z0-9-]+)\s*=\s*("[^"]*"|[^",\s]+)\s*(?:,|$)""")

internal fun parseAttributes(value: String, invalid: () -> Nothing): Map<String, String> {
    val fields = mutableMapOf<String, String>()
    var offset = 0
    while (offset < value.length) {
        val match = attribute.matchAt(value, offset) ?: invalid()
        val [name, raw] = match.destructured
        if (fields.put(name, raw) != null) invalid()
        offset = match.range.last + 1
    }
    if (offset != value.length || value.endsWith(',')) invalid()
    return fields
}

private fun parseKey(value: String, line: Int): KeySpec? {
    fun invalid(): Nothing = throw PlaylistException("第 $line 行密钥参数无效或加密方式不支持")
    if (value.count { it == '"' } % 2 != 0) throw PlaylistException("第 $line 行 EXT-X-KEY 属性引号未闭合")
    val fields = parseAttributes(value, ::invalid)
    if (fields["METHOD"] == "NONE" && fields.size == 1) return null
    if (fields["METHOD"] != "AES-128" || fields["KEYFORMAT"]?.trim('"')?.let { it != "identity" } == true) invalid()
    val uri = fields["URI"]?.removeSurrounding("\"")?.takeIf { it.isNotBlank() }
        ?: throw PlaylistException("第 $line 行 EXT-X-KEY.URI 格式错误")
    val iv = fields["IV"]?.let {
        if (!it.matches(Regex("0[xX][a-fA-F0-9]{1,32}"))) {
            throw PlaylistException("第 $line 行 EXT-X-KEY.IV 格式错误")
        }
        it.drop(2).padStart(32, '0')
    }
    return KeySpec(uri, iv)
}

fun parsePlaylist(text: String): List<Segment> {
    val segments = mutableListOf<Segment>()
    var key: KeySpec? = null
    var first: Long? = null
    var pending = false
    var ended = false
    text.removePrefix("\uFEFF").lineSequence().forEachIndexed { index, raw ->
        val line = raw.trim()
        fun fail(reason: String): Nothing = throw PlaylistException("第 ${index + 1} 行$reason")
        when {
            index == 0 -> if (line != "#EXTM3U") fail("缺少 #EXTM3U")
            line.isBlank() -> Unit
            ended -> if (!line.startsWith('#') || line.startsWith("#EXT")) fail("在结束标签后仍有内容")
            isMasterTag(line) -> fail("为主列表，请输入具体清晰度的媒体列表")
            line.startsWith("#EXT-X-MAP") || line.startsWith("#EXT-X-BYTERANGE") ||
                line.startsWith("#EXT-X-GAP") || line.startsWith("#EXT-X-I-FRAMES-ONLY") ->
                fail("包含暂不支持的分片类型")

            line.startsWith("#EXT-X-MEDIA-SEQUENCE:") -> {
                if (first != null || segments.isNotEmpty() || pending) fail("序号位置错误")
                first =
                    line.substringAfter(':').toLongOrNull()?.takeIf { it >= 0 } ?: fail("EXT-X-MEDIA-SEQUENCE 格式错误")
            }

            line.startsWith("#EXT-X-KEY:") -> key = parseKey(line.substringAfter(':'), index + 1)
            line.startsWith("#EXTINF:") -> {
                val duration = line.substringAfter(':').substringBefore(',').toDoubleOrNull()
                if (pending || duration == null || !duration.isFinite() || duration < 0) fail("时长或分片声明无效")
                pending = true
            }

            line == "#EXT-X-ENDLIST" -> ended = true
            line.startsWith('#') -> Unit
            else -> {
                if (!pending) fail("缺少分片声明")
                val sequence = (first ?: 0L) + segments.size
                if (sequence < 0) fail("序号溢出")
                segments += Segment(line, sequence, key)
                pending = false
            }
        }
    }
    if (pending || !ended) throw PlaylistException("需要含完整分片和结束标签的点播列表")
    if (segments.isEmpty()) throw PlaylistException("点播列表没有媒体分片")
    return segments
}
