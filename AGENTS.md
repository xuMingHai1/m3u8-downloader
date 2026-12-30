# 仓库指南

## 项目结构与模块组织

本项目使用 JDK 26、Kotlin/JVM、Compose Desktop 和 Maven Wrapper。
原 Java 设计沿革、协议约定与回归测试索引见[项目知识库](docs/knowledge/README.md)。
主代码位于 `src/main/kotlin/xyz/xuminghai/downloader`。窗口在 `Main.kt`，Compose 组件及 ViewModel 在 `ui/`。
`DownloadQueue.kt` 负责排队，`Downloader.kt` 组装单任务依赖，`download/` 处理轮次、状态和分片调度。
`Playlist.kt` 和 `playlist/` 解析媒体列表与主列表，`network/` 请求资源，`media/` 管理 FFmpeg。
`storage/` 管理临时文件和进度，`logging/` 提供受控日志。边界和开发工具见[桌面开发指南](docs/knowledge/architecture.md)。
运行时图片位于 `src/main/resources/img`。`docs` 存放发布和分支保护说明，`.github` 存放 CI、PR 模板和 issue 模板，`md_data` 存放 README 图片。

## 构建、测试与打包命令

- Windows：`./mvnw.cmd test` 运行测试阶段。PR 的 Windows 作业还会构建便携版镜像。
- Windows：`./mvnw.cmd test -P compose-reports` 另外生成主代码 Compose 报告。
- Windows：`./mvnw.cmd clean verify -P portable` 构建 Windows 便携版。
- Linux/macOS：使用 `./mvnw` 替代 `./mvnw.cmd`，Maven 自动选择本机平台。
- `./mvnw.cmd clean package` 生成应用 JAR、依赖和 FFmpeg；`target` 下内容均为构建产物。

优先使用 Maven Wrapper，不要求贡献者本机单独安装 Maven。`.mvn/jvm.config` 已固定 UTF-8 相关 JVM 参数。
GitHub Actions 的 Windows 作业运行测试和镜像构建，非 PR 事件还会构建多平台 portable zip。

## 编码风格与命名约定

项目默认语言为简体中文，文档、注释和用户可见文本优先使用简体中文。遵守 `.editorconfig`，
使用 UTF-8、LF、末尾换行，去除行尾空格。Kotlin 使用 4 空格缩进，XML/YAML/CSS/Markdown 使用 2 空格缩进，
最大行宽 120。Kotlin 包根为 `xyz.xuminghai.downloader`，类名使用 `PascalCase`，方法和字段使用 `camelCase`，
枚举常量全大写。新增 Kotlin 源文件应遵循现有 GPL-3.0 文件头风格。

## 测试指南

使用 Kotlin Test 和 JUnit，在 `src/test/kotlin` 中镜像生产包结构。测试类命名为 `*Test`，
方法使用行为描述式命名，例如 `shouldRejectIllegalTransitions`。
下载状态机、请求校验、M3U8 解析、重试/取消、路径处理、AES-128 解密和自动合并 MP4 等逻辑变更，
应优先补测试。提交前至少运行 `./mvnw.cmd test` 或 `./mvnw test`。
修改界面时复查 `DesktopTest` 生成的预览和 `ComposeInteractionTest`，新增日志时补充 `TaskLogTest`。

## 提交与 Pull Request 要求

遵守 `CONTRIBUTING.md` 和 `.github/pull_request_template.md`。提交信息保持简短直接，可使用中文说明，
也可使用范围前缀，例如 `build: 添加 jlink+jpackage 便携版打包流程`、`fix #1`。
每个 PR 聚焦一个主题，说明变更摘要、验证方式、风险范围和关联 issue。
涉及 Compose 界面时附截图或录屏，涉及打包流程时说明已验证的平台和产物路径。
发布前参考 `docs/release-checklist.md`，安全问题按 `SECURITY.md` 私下报告。

## 安全、配置与本地文件

不要提交下载生成的视频、运行日志、IDE 状态、个人代理配置、临时脚本、`.agents` 本地工具目录或 `target` 产物。
不要记录原始 URL、代理、响应体、密钥、用户文件路径或异常消息。保存的进度目录可能包含已解密的分片。
只有服务于项目构建、发布或团队协作的脚本才应进入仓库。Maven Wrapper、CI、发布文档属于可提交项目基础设施。
修改代理、文件路径、并发重试、AES-128 密钥处理、FFmpeg 合并、FFmpeg 平台依赖或 jpackage 配置时要格外谨慎。
新增用户可见配置时，同步更新 `README.md`、`CHANGELOG.md` 或相关 `docs` 文档。
