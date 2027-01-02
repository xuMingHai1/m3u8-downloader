// SPDX-License-Identifier: GPL-3.0-or-later
package xyz.xuminghai.downloader

import com.tngtech.archunit.base.DescribedPredicate.not
import com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAnyPackage
import com.tngtech.archunit.core.domain.properties.HasName.Predicates.name
import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.methods
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import java.nio.file.Path
import kotlin.test.Test

class ArchitectureTest {
    @Test
    fun testMethodsAreDiscoverableBySurefire() {
        val tests = ClassFileImporter().importPath(
            Path.of(ArchitectureTest::class.java.protectionDomain.codeSource.location.toURI())
        )
        methods().that().areAnnotatedWith(Test::class.java)
            .should().haveRawReturnType(Void.TYPE)
            .andShould().notBePrivate()
            .andShould().beDeclaredInClassesThat().haveSimpleNameEndingWith("Test")
            .because("JUnit 需要可见且返回 Unit 的测试方法，测试类按 *Test 命名")
            .check(tests)
    }

    @Test
    fun keepsUiAndDownloadLogicIndependentOfConcreteAdapters() {
        val root = Downloader::class.java.packageName
        val classes = ClassFileImporter().importPath(
            Path.of(Downloader::class.java.protectionDomain.codeSource.location.toURI())
        )
        val layers = listOf("ui", "download", "playlist", "network", "storage", "media", "logging")
        for (layer in layers) {
            val forbidden = buildList {
                if (layer != "ui") addAll(listOf("androidx.compose..", "androidx.lifecycle..", "$root.ui.."))
                if (layer != "network") add("okhttp3..")
                if (layer != "logging") {
                    addAll(listOf("io.github.oshai.kotlinlogging..", "org.slf4j..", "ch.qos.logback.."))
                }
                if (layer == "ui") {
                    addAll(listOf("$root.network..", "$root.media..", "$root.storage..", "$root.logging.."))
                }
                if (layer in setOf("storage", "playlist", "logging")) add("$root.download..")
                if (layer == "download") addAll(listOf("$root.network..", "$root.media.."))
            }
            // Compose 编译器也会给非界面数据类生成这个稳定性标记。
            val disallowed = resideInAnyPackage(*forbidden.toTypedArray())
                .and(not(name("androidx.compose.runtime.internal.StabilityInferred")))
            noClasses().that().resideInAPackage("$root.$layer..")
                .should().dependOnClassesThat(disallowed)
                .allowEmptyShould(false)
                .check(classes)
        }
    }
}
