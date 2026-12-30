// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.network

import okhttp3.OkHttpClient
import xyz.xuminghai.downloader.TransferMeter
import xyz.xuminghai.downloader.download.parseProxy
import xyz.xuminghai.downloader.logging.TaskLog
import kotlin.time.Duration.Companion.seconds

internal fun httpClient(
    proxy: String,
    meter: TransferMeter? = null,
    log: TaskLog = TaskLog(0)
): DownloadHttpClient {
    val builder = OkHttpClient.Builder()
        .connectTimeout(15.seconds)
        .readTimeout(30.seconds)
        .callTimeout(120.seconds)
        .retryOnConnectionFailure(false)
        .addNetworkInterceptor { chain ->
            val response = chain.proceed(chain.request())
            val from = response.request.url
            val location = response.header("Location")
            val target = if (response.isRedirect && location != null) from.resolve(location) else null
            when {
                // OkHttp 会单独处理 503 + Retry-After: 0，统一交给外层的两次重试。
                response.code == 503 -> response.newBuilder().removeHeader("Retry-After").build()
                target != null && ((from.isHttps && !target.isHttps) ||
                    target.username.isNotEmpty() || target.password.isNotEmpty()) ->
                    response.newBuilder().removeHeader("Location").build()

                else -> response
            }
        }
    parseProxy(proxy)?.let(builder::proxy)
    return DownloadHttpClient(builder.build(), meter, log)
}
