// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import xyz.xuminghai.downloader.DownloadFailure
import java.net.InetSocketAddress
import java.net.Proxy
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RequestValidationTest {
    @Test
    fun acceptsHttpAndHttpsWithOptionalValidPorts() {
        for (url in listOf("HtTp://example.test", "https://example.test:1", "https://example.test:65535")) {
            assertNull(inputError(url, " "))
        }
        assertNull(parseProxy(" "))
    }

    @Test
    fun rejectsInvalidAddressBeforeDownload() {
        for (url in listOf("ftp://a", "http:/path", "http://u@a", "http://a:0", "http://a:65536", "%")) {
            assertNotNull(inputError(url, ""), url)
        }
    }

    @Test
    fun keepsBothProxyPortLimitsWithoutResolvingHosts() {
        for (port in listOf(1, 65535)) {
            val proxy = assertNotNull(parseProxy(" proxy.test:$port "))
            assertEquals(Proxy.Type.HTTP, proxy.type())
            val address = proxy.address() as InetSocketAddress
            assertEquals("proxy.test", address.hostString)
            assertEquals(port, address.port)
            assertTrue(address.isUnresolved)
        }
    }

    @Test
    fun rejectsProxyWithMissingHostInvalidPortOrExtraComponents() {
        for (proxy in listOf(":1", "a", "a:0", "a:65536", "u@a:1", "a:1/", "a:1?", "a:1#", "[")) {
            assertFailsWith<DownloadFailure>(proxy) { parseProxy(proxy) }
            assertNotNull(inputError("https://example.test", proxy), proxy)
        }
    }
}
