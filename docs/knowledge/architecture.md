# 桌面开发指南

[知识库首页](README.md) · [下载流程与协议约定](transfer.md) · [验证与排障](verification.md)

## 从一次点击定位代码

在 [Kotlin 源目录](../../src/main/kotlin/xyz/xuminghai/downloader) 中，按下面的顺序跟踪「加入下载」。

| 入口 | 职责 | 修改时要保持的约束 |
| --- | --- | --- |
| `Main.kt` | 创建窗口，接入原生文件选择，等待退出清理 | 关闭窗口先等待 `shutdown` |
| `ui/DownloadScreen.kt` | 收集任务、表单及统计，渲染列表 | 以任务 ID 为列表键，各卡片分别收集自己的状态 |
| `ui/DownloadViewModel.kt` | 编辑草稿，校验输入，将 `TaskAction` 转为命令 | 表单提交成功才重置，失败时保留原输入 |
| `DownloadQueue.kt` | 管理任务列表、路径占用、共享许可和计量器 | 每个任务独立取消，关闭时等待所有子任务退出 |
| `Downloader.kt` | 组装 HTTP 和 FFmpeg 实现，转换对外错误 | 同一实例不并行启动两次，取消异常继续向上传递 |
| `download/DownloadSession.kt` | 编排一次任务中的多轮请求、等待、恢复、合并和清理 | 等待用户操作时释放名额 |
| `download/DownloadControl.kt` | 处理状态转换、暂停收尾和过期命令 | 最后一片完成和暂停竞争时，只有一方能进入下一状态 |
| `download/SegmentTransfer.kt` | 分配下标，共享密钥请求，记录落盘进度 | 文件关闭后才登记，失败的密钥请求不能跨轮复用 |

[ViewModel][model] 的生命周期与窗口关联。`viewModelScope` 持有队列和每秒采样的统计流。
Compose 通过只读 `StateFlow` 读取任务状态，菜单、弹窗和滚动位置等局部状态留在组件中。
更新统计时只需在底栏收集新值。原生文件选择通过回调传入，测试可直接提供临时路径。

## 实现边界

- `download/MediaSource.kt` 定义媒体请求和合并接口。新增请求重试策略时检查 `network/HttpFetch.kt`，
  修改强 ETag 续传或流式解密时检查 `network/SegmentBody.kt`。界面不接触 OkHttp 请求或响应。
- `Playlist.kt` 解析媒体列表，`playlist/Variants.kt` 解析主列表。两者共用属性解析，保留引号内的逗号。
  交互队列负责等待用户选流，解析器不发请求。
- `storage/Workspace.kt` 只管理本任务新建的目录。`storage/ProgressStore.kt` 管理进度格式和校验，
  保存目录和最终 MP4 都不能交给临时目录清理逻辑。
- `media/Ffmpeg.kt` 管理外部进程。检查可用性和执行合并共用 `runAndReap`。
  进程创建、等待、取消和最终回收均在 IO 作用域内完成。
- `logging/TaskLog.kt` 使用 [Kotlin Logging](https://github.com/oshai/kotlin-logging) 的 `payload`
  将[键值字段][slf4j]通过 SLF4J 交给 Logback。增加事件时先确定排障所需的最少字段，
  再在 `TaskLogTest` 中检查写出的内容。即使经过 `URI.masked()` 处理，路径也可能含令牌，不能直接写入。
- `ArchitectureTest` 使用 ArchUnit 检查七个子包的直接依赖，包含字段、方法签名和编译器生成类。
  忽略 Compose 自动添加的 `androidx.compose.runtime.internal.StabilityInferred` 稳定性标记。
  例如 `download/` 不能引用具体 `network/` 和 `media/` 实现，`ui/` 不能直接引用存储、日志或网络实现。
  根包负责入口、装配和共享类型。这个检查无法覆盖反射、运行时数据流或全部类型签名。

## 预览和测试

在 IntelliJ IDEA 中导入根 `pom.xml`，项目 SDK 和 Maven 运行 JDK 选择 27。
本项目继续使用 Maven Wrapper。`pom.xml` 显式声明 ViewModel 和预览依赖，
Compose 编译器插件与 Kotlin 使用同一版本。Kotlin 警告按错误处理。

1. [Compose 预览][preview] 入口为 `ui/Previews.kt` 的 `FormPreview`、`QueuePreview`、`QualityPreview`。
   三者使用示例状态，不需要联网。若 IDE 未显示预览面板，可用下方的 Maven 命令生成前两个场景的 PNG。
2. [Compose UI Test][ui-test] 在 `ComposeInteractionTest` 中验证真实组件的文本输入、弹窗、选择与点击。
   `DesktopTest` 复用预览场景，检查卡片操作与任务对应关系，并输出固定尺寸截图。
3. [协程测试][time-test] 在 `StatisticsTest` 中用虚拟时间推进采样。实际网络取消、文件移动和 FFmpeg
   进程退出使用本机集成测试验证，虚拟时间不能说明这些操作已经结束。

```powershell
.\mvnw.cmd test "-Dtest=DesktopTest,ComposeInteractionTest,StatisticsTest"
.\mvnw.cmd test "-Dtest=ArchitectureTest,TaskLogTest"
.\mvnw.cmd test -P compose-reports
```

Linux 和 macOS 把 `.\mvnw.cmd` 换为 `./mvnw`。
截图在 `target/desktop/preview.png` 和 `target/desktop/preview-queue.png`。

## 阅读 Compose 编译器报告

`compose-reports` 仅在主代码编译阶段写入 `target/desktop/compose/`，避免同名测试模块覆盖主界面结果。

- 在 `*-composables.txt` 查找 `TaskCard` 或 `TransferFooter`，核对可重启、可跳过标记和参数类型。
- 在 `*-classes.txt` 检查状态对象字段的稳定性。修改列表或集合前确认对象的实际可变性。
- `*-module.json` 和 `*-composables.csv` 适合在同一编译器版本下对比改动前后结果。
  编译器报告不能证明实际帧率或重组次数。不要为了改变报告数字，给可变对象加错误的稳定性注解。

[model]: https://kotlinlang.org/docs/multiplatform/compose-viewmodel.html
[preview]: https://kotlinlang.org/docs/multiplatform/compose-previews.html
[ui-test]: https://kotlinlang.org/docs/multiplatform/compose-test.html
[time-test]: https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-test/
[slf4j]: https://www.slf4j.org/manual.html
