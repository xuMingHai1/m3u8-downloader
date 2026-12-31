# Contributing

感谢你关注这个项目。提交 issue 或 pull request 前，请先阅读以下约定。

Agent 与人工贡献共用[开发流程和门禁](docs/agent-development.md)。从 [AGENTS.md](AGENTS.md) 进入，
提交前运行 `mise exec -- prek run --all-files` 和 `./mvnw.cmd clean verify -P "coverage,mutation"`。
涉及构建或发布时改用 `-P "coverage,mutation,portable"`。工具安装和未跟踪文件检查见上述开发流程。
下面的 Maven 命令用于单独调试各阶段。

## 开发环境

- JDK 27
- Maven Wrapper
- Kotlin 桌面版的构建会自动准备 FFmpeg，参见[桌面版说明](docs/desktop.md)。
- 推荐使用 IntelliJ IDEA

首次构建前无需单独安装 Maven，项目内置 Maven Wrapper：

```shell
./mvnw.cmd test
```

Linux 或 macOS：

```shell
./mvnw test
```

## 常用命令

```shell
./mvnw.cmd test
./mvnw.cmd test -P compose-reports
./mvnw.cmd clean verify -P portable
```

Linux 或 macOS 使用 `./mvnw` 替代 `./mvnw.cmd`。

使用 IntelliJ IDEA 打开根 `pom.xml`。预览入口、分层规则和报告说明见[桌面开发指南](docs/knowledge/architecture.md)。
修改界面时运行 `DesktopTest` 和 `ComposeInteractionTest`。默认测试也会运行分层检查。

## 分支与提交

- 每个 pull request 聚焦一个主题。
- 提交信息保持简短直接，例如 `fix #1`、`build: add portable package workflow`。
- 涉及行为变化时，在 PR 中说明影响范围和验证方式。

## Pull Request 检查

提交 PR 前请确认：

- 已运行相关测试。
- 修改打包流程时，已验证至少一个目标平台。
- 修改 Compose 界面时，已附截图或录屏。
- 没有提交 `target`、日志、下载产物或本地 IDE 状态。

## 代码风格

- Kotlin 代码使用 4 空格缩进。
- 文件编码使用 UTF-8。
- 包根为 `xyz.xuminghai.downloader`。
- `Main.kt` 仅负责窗口和系统对话框，表单及事件在 `ui/DownloadViewModel.kt` 中处理。
- `download/` 编排下载，`network/`、`media/` 分别实现网络和合并接口，文件归属规则集中在 `storage/`。
- 新增诊断事件通过 `logging/TaskLog.kt` 定义字段，保留敏感信息回归测试。

## 安全注意事项

提交日志、截图或复现链接前，请先脱敏：

- 下载链接中的 token
- 代理地址和账号
- AES-128 密钥
- 本地文件路径

不要上传 `index.m3u8resume`、进度目录或其中的媒体文件。
