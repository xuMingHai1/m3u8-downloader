// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import javax.imageio.ImageIO

@Composable
internal fun AboutDialog(close: () -> Unit) {
    val pages = listOf("关于", "QQ 群", "支付宝", "微信")
    var page by remember { mutableIntStateOf(0) }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("M3U8 下载器") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Row {
                    pages.forEachIndexed { index, label ->
                        TextButton(onClick = { page = index }) { Text(label) }
                    }
                }
                if (page == 0) {
                    val version = DownloadViewModel::class.java.`package`.implementationVersion ?: "开发版"
                    Text("版本 $version\nKotlin ${KotlinVersion.CURRENT} · ${System.getProperty("os.name")}")
                    Text("© 2024 xuMingHai · GPL-3.0-or-later")
                } else {
                    val bitmap = remember(page) {
                        val file = listOf("", "qq_group_qrcode.png", "Alipay.jpg", "WeChat.png")[page]
                        val resource = requireNotNull(DownloadViewModel::class.java.getResource("/img/$file"))
                        ImageIO.read(resource).toComposeImageBitmap()
                    }
                    Image(bitmap, pages[page], Modifier.fillMaxWidth().height(300.dp))
                }
            }
        },
        confirmButton = { TextButton(onClick = close) { Text("关闭") } }
    )
}
