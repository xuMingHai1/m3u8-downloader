// SPDX-FileCopyrightText: 2024 xuMingHai
// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals

class LogMaskTest {
    @Test
    fun masksCredentialsQueryAndFragment() {
        val uri = URI("https://user:password@example.com:8443/path/index.m3u8?token=123#media")
        assertEquals("https://***@example.com:8443/path/index.m3u8?***#***", uri.masked())
    }

    @Test
    fun masksOpaquePart() = assertEquals("mailto:***", URI("mailto:user@example.com?subject=secret").masked())

    @Test
    fun keepsRelativePath() = assertEquals("video/000.ts?***", URI("video/000.ts?sign=secret").masked())

    @Test
    fun leavesPublicUriUnchanged() {
        val text = "https://example.com/video/index.m3u8"
        assertEquals(text, URI(text).masked())
    }

    @Test
    fun masksNetworkPath() {
        val uri = URI("//user:password@example.com/video/index.m3u8?token=123")
        assertEquals("//***@example.com/video/index.m3u8?***", uri.masked())
    }

    @Test
    fun masksRelativeFragment() = assertEquals("video/000.ts#***", URI("video/000.ts#secret").masked())

    @Test
    fun handlesNull() = assertEquals("null", null.masked())
}
