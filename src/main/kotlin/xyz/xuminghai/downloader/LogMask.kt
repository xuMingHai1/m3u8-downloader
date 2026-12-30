// SPDX-FileCopyrightText: 2024 xuMingHai
// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import java.net.URI

internal fun URI?.masked(): String {
    val uri = this ?: return "null"
    if (uri.isOpaque) return "${uri.scheme}:***"
    return buildString {
        uri.scheme?.let { append(it).append(':') }
        uri.rawAuthority?.let {
            append("//")
            if ('@' in it) append("***@")
            append(it.substringAfterLast('@'))
        }
        append(uri.rawPath)
        if (uri.rawQuery != null) append("?***")
        if (uri.rawFragment != null) append("#***")
    }
}
