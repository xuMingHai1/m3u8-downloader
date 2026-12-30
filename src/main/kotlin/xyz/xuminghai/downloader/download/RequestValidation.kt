// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.download

import xyz.xuminghai.downloader.DownloadFailure
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI

internal fun validateAddress(uri: URI) {
    if (uri.scheme?.lowercase() !in setOf("https", "http") || uri.host == null || uri.userInfo != null ||
        uri.port == 0 || uri.port > 65535
    ) {
        throw DownloadFailure("需要有效的 HTTP 或 HTTPS 地址")
    }
}

internal fun parseProxy(proxy: String): Proxy? {
    if (proxy.isBlank()) return null
    val address = runCatching { URI("//${proxy.trim()}") }.getOrNull()
    if (address?.host == null || address.port !in 1..65535 || address.userInfo != null ||
        address.path.isNotEmpty() || address.query != null || address.fragment != null
    ) {
        throw DownloadFailure("HTTP 代理应为主机:端口")
    }
    return Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(address.host, address.port))
}

// 只做本地语法检查，避免表单清空后才提示用户修正输入。
internal fun inputError(url: String, proxy: String): String? = try {
    validateAddress(URI.create(url))
    parseProxy(proxy)
    null
} catch (e: DownloadFailure) {
    e.message
} catch (_: IllegalArgumentException) {
    "播放列表地址格式错误"
}
