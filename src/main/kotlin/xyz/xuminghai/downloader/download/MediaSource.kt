// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import xyz.xuminghai.downloader.PlaylistDocument
import xyz.xuminghai.downloader.Segment
import java.net.URI
import java.nio.file.Path

internal interface MediaSource : AutoCloseable {
    suspend fun playlist(uri: URI): PlaylistDocument
    suspend fun key(uri: URI): ByteArray
    suspend fun segment(uri: URI, destination: Path, segment: Segment, key: ByteArray?)
}

internal interface MediaMerger {
    suspend fun checkAvailable()
    suspend fun merge(dir: Path, count: Int)
}
