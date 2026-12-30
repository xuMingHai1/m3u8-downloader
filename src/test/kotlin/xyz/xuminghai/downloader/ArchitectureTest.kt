// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import java.lang.classfile.ClassFile
import java.lang.classfile.constantpool.ClassEntry
import java.nio.file.Path
import kotlin.io.path.extension
import kotlin.io.path.walk
import kotlin.test.Test
import kotlin.test.assertTrue

// 检查编译后的直接类引用，包含 Kotlin 生成的协程及 lambda 实现。
class ArchitectureTest {
    @Test
    fun keepsUiAndDownloadLogicIndependentOfConcreteAdapters() {
        val root = Downloader::class.java.packageName.replace('.', '/') + "/"
        val classes = Path.of(Downloader::class.java.protectionDomain.codeSource.location.toURI()).resolve(root)
        val layers = setOf("ui", "download", "playlist", "network", "storage", "media", "logging")
        val adapters = listOf("network/", "media/", "storage/", "logging/").map { root + it }
        val violations = mutableListOf<String>()
        val format = ClassFile.of()

        for (layer in layers) {
            val forbidden = buildList {
                if (layer != "ui") addAll(listOf("androidx/compose/", "androidx/lifecycle/", root + "ui/"))
                if (layer != "network") add("okhttp3/")
                if (layer != "logging") addAll(listOf("org/slf4j/", "ch/qos/logback/"))
                if (layer == "ui") addAll(adapters)
                if (layer in setOf("storage", "playlist", "logging")) add(root + "download/")
                if (layer == "download") addAll(listOf(root + "network/", root + "media/"))
            }
            val files = classes.resolve(layer).walk().filter { it.extension == "class" }.toList()
            assertTrue(files.isNotEmpty(), "没有找到 $layer 的编译结果")
            for (file in files) {
                val model = format.parse(file)
                for (entry in model.constantPool().filterIsInstance<ClassEntry>()) {
                    val name = entry.asInternalName()
                    if (forbidden.any(name::startsWith)) violations += "${model.thisClass().asInternalName()} -> $name"
                }
            }
        }
        assertTrue(violations.isEmpty(), violations.joinToString("\n"))
    }
}
