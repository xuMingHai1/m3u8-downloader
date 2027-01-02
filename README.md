# M3U8 下载器

本项目是 Kotlin/JVM + Compose Desktop 桌面版，使用 JDK 27 和 Maven Wrapper。
构建时自动准备当前平台的 FFmpeg。详细用法及支持范围见[桌面版说明](docs/desktop.md)。

```shell
./mvnw.cmd test
./mvnw.cmd compile exec:java
./mvnw.cmd clean verify -P portable
```

Linux 和 macOS 使用 `./mvnw`。桌面应用镜像生成在 `target/desktop/image/`。

![GitHub Downloads (all assets, all releases)](https://img.shields.io/github/downloads/xuMingHai1/m3u8-downloader/total)
![GitHub License](https://img.shields.io/github/license/xuMingHai1/m3u8-downloader)

## 功能特性

- 任务列表同时运行 2 个点播下载，每个任务最多并发下载 8 个 TS 分片，可独立暂停、继续或取消。
- 可直接输入点播媒体列表，或在主列表中按分辨率和带宽选择独立的音视频流。
- 自动重试耗尽后可在原任务中重试，保留已完成分片。合并失败可单独重试合并。
- 可主动[保存和载入进度](docs/desktop.md#保存和载入进度)，重启后校验并复用完整分片。
- 底栏显示总下载速率和近 60 秒趋势。「统计」汇总本次接收量、峰值及当前任务结果。
- 支持 HTTP 代理、gzip / deflate 响应、失败自动重试及带强 ETag 的未加密分片范围续传。
- 支持 AES-128、密钥轮换、显式 IV 和序号 IV。
- 使用随包提供的 FFmpeg 合并 MP4，不覆盖已有文件。

## 使用须知

本软件仅用于下载用户本人拥有、已获权利人授权或依法允许保存的内容。请勿将本软件用于未经许可
规避或破坏 DRM、付费访问限制及其他版权保护技术措施，也不得下载、复制或传播侵权内容。

用户应自行确认内容来源、授权范围和使用方式是否合法，并对自己的下载及后续使用行为负责。

**风险**　「保存进度」会保留已解密的分片，恢复成功后原副本仍在。请妥善保管进度目录。
应用在本机记录任务阶段和错误类型，位置及保留规则见[诊断日志](docs/desktop.md#诊断日志)。

## 软件截图

![新建点播下载任务和载入进度](md_data/desktop-form.png)

![任务列表与总下载速率，使用示例数据](md_data/desktop-queue.png)

## 下载

请从 [GitHub Releases](https://github.com/xuMingHai1/m3u8-downloader/releases) 下载已发布版本。

## 多平台发布

项目使用 GitHub Actions 自动构建以下便携版产物：

- `windows-x86_64`
- `linux-x86_64`
- `linux-arm64`
- `macosx-x86_64`
- `macosx-arm64`

推送 `v*` tag 时，CI 会自动创建或更新 GitHub Release，并上传各平台 zip 和 sha256 校验文件。

## 贡献

- [Agent 开发流程](docs/agent-development.md)涵盖任务拆分、本地门禁、审查与交接。

提交 issue 或 pull request 前，请阅读 [CONTRIBUTING.md](CONTRIBUTING.md)。

安全问题请阅读 [SECURITY.md](SECURITY.md)，不要通过公开 issue 披露敏感漏洞。

## 项目维护

- [开发知识库](docs/knowledge/README.md)涵盖 Java 设计沿革、代码分层、任务调度、协议边界与回归测试。
- [桌面开发指南](docs/knowledge/architecture.md)说明如何使用预览、界面测试和 Compose 编译器报告。
- 发布流程：[docs/release-checklist.md](docs/release-checklist.md)
- 分支保护建议：[docs/branch-protection.md](docs/branch-protection.md)
- 版本记录：[CHANGELOG.md](CHANGELOG.md)

## 许可证

Copyright (C) 2024 xuMingHai。

本项目采用 [GNU General Public License v3.0 or later](LICENSE) 许可证发布，对应 SPDX 标识为
`GPL-3.0-or-later`。

发布包包含的第三方开源组件及其许可证见 [第三方软件声明](THIRD-PARTY-NOTICES.md)。

## 项目地址

- [GitHub](https://github.com/xuMingHai1/m3u8-downloader)
- [Gitee](https://gitee.com/xuMingHai1/m3u8-downloader)

## QQ 交流群

![QQ 交流群](md_data/qq_group.png)
