# 第三方软件声明

本文件列出 `m3u8-downloader` portable 发布包直接携带的主要第三方运行时组件，以及随源码仓库
分发的构建工具。项目自身代码仍按 `GPL-3.0-or-later` 发布；第三方组件分别适用其自身许可证。

许可证原文位于 `third-party-licenses`。由 jlink 生成的 OpenJDK 运行时还会在 `runtime/legal` 中保留
JDK 自带的模块级法律文件。

## Java 运行时与界面组件

### OpenJDK 27

- 用途：portable 包内的 Java 运行时。
- 许可证：GPL-2.0-only with Classpath Exception；部分模块含额外第三方条款。
- 法律文件：发布包内的 `runtime/legal`。
- 项目地址：https://openjdk.org/projects/jdk/27/

### Kotlin 与 Compose Desktop

- Kotlin 标准库 2.5.0、kotlinx.coroutines 1.11.0、Compose Desktop 和 Material 3 1.13.0。
- Compose 使用 AndroidX 运行时 1.13.1、Lifecycle ViewModel 2.11.1 及 Skiko 0.156.1。原生绘图组件使用 Skia。
- Kotlin、Compose 和 AndroidX 的 Apache-2.0 许可文本见 `third-party-licenses/maven-wrapper/LICENSE`。
- 上游项目：[Kotlin](https://github.com/JetBrains/kotlin)、[Compose](https://github.com/JetBrains/compose-multiplatform)、
  [Skiko](https://github.com/JetBrains/skiko)、[Skia](https://skia.googlesource.com/skia/+/main/LICENSE)。
- 运行时 JAR 保留其内置的许可证和署名文件。仓库中保留的历史依赖许可证不代表当前运行时依赖。

## 网络组件

- [OkHttp](https://github.com/square/okhttp) 5.5.1 和 [Okio](https://github.com/square/okio) 3.19.0
  用于 HTTP 请求、连接复用和响应流读取。
- 两者均使用 Apache-2.0，许可文本见 `third-party-licenses/maven-wrapper/LICENSE`。

## 诊断日志

- [Kotlin Logging](https://github.com/oshai/kotlin-logging) 8.0.7 提供 Kotlin 日志接口。
  Apache-2.0 许可文本见 `third-party-licenses/kotlin-logging/LICENSE.txt`。
- [SLF4J](https://www.slf4j.org/) 2.0.20 提供日志接口。MIT 许可文本见 `third-party-licenses/slf4j/LICENSE.txt`。
- [Logback](https://logback.qos.ch/) Classic 和 Core 1.6.10 负责日志输出和归档。
  采用 EPL-2.0 或 LGPL-2.1 双许可。许可声明和 LGPL 文本见 `third-party-licenses/logback/`。

## FFmpeg

Maven 从 `org.bytedeco:ffmpeg:8.1.2-1.5.14` 的平台包提取命令行程序和动态库，无需 JavaCPP 绑定。

### FFmpeg 8.1.2 native 二进制

- 当前普通平台构建启用了 `--enable-version3`，未启用 `--enable-gpl` 或 `--enable-nonfree`，按 LGPLv3
  路径分发。
- FFmpeg 许可证说明和 LGPLv3 原文位于 `third-party-licenses/ffmpeg`。
- 实际构建参数及启用的外部库版本见 `third-party-licenses/ffmpeg/BUILD-CONFIGURATION.txt`。
- 外部库许可证、版权声明和精确源码入口见
  `third-party-licenses/ffmpeg/EXTERNAL-LIBRARIES.md` 及其 `external` 子目录。
- FFmpeg 源码：https://github.com/FFmpeg/FFmpeg/tree/n8.1.2
- JavaCPP Presets 构建源码：https://github.com/bytedeco/javacpp-presets/tree/1.5.14/ffmpeg

FFmpeg native 二进制还启用了 zlib、LAME、Speex、Opus、OpenCORE AMR、VisualOn AMR-WB、OpenSSL、
OpenH264、libvpx、FreeType、HarfBuzz、mfx_dispatch、libxml2、SRT、libwebp、libaom、SVT-AV1、zimg
等外部库。这些库仍分别适用其上游许可证。

### Independent JPEG Group 署名

FFmpeg 的部分离散余弦变换代码来源于 Independent JPEG Group（IJG）。本项目对 FFmpeg 8.1.2
源码没有额外修改；对应上游文件及其修改历史以 FFmpeg n8.1.2 源码为准。本声明用于满足 FFmpeg
许可证说明中针对仅分发可执行文件时保留 IJG 署名和修改信息的要求。

## 仓库构建工具

### Apache Maven Wrapper 3.4.0

- 文件：`mvnw`、`mvnw.cmd`；本仓库使用 only-script 模式，不携带 Maven Wrapper JAR。
- 用途：从源码仓库启动项目构建，不属于应用运行时组件。
- 许可证：Apache-2.0。
- 许可证及署名文件：`third-party-licenses/maven-wrapper`。
- 项目地址：https://maven.apache.org/tools/wrapper/

## 不在 portable 清单中的依赖

Kotlin Test、JUnit、kotlinx-coroutines-test 和 Compose UI Test 仅用于测试，Compose 编译器插件仅用于构建。
