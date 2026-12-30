# 验证与排障

[知识库首页](README.md) · [下载流程与协议约定](transfer.md)

## 从工作区复现

使用 JDK 26，先确认 Maven Wrapper 显示的实际 Java 版本。首次运行需要解析 Maven 依赖。
下载测试使用本机回环 HTTP 服务，视频由随包 FFmpeg 的 lavfi 生成，无需真实下载地址。

```powershell
.\mvnw.cmd --version
.\mvnw.cmd test
.\mvnw.cmd test "-Dtest=DownloadQueueTest,DownloaderTest"
.\mvnw.cmd test "-Dtest=HttpFetchTest,TransferMeterTest"
.\mvnw.cmd test "-Dtest=DesktopTest,ComposeInteractionTest,StatisticsTest"
.\mvnw.cmd test "-Dtest=VariantsTest,RecoveryTest,ProgressStoreTest"
.\mvnw.cmd test "-Dtest=ArchitectureTest,TaskLogTest,FfmpegProcessTest"
```

Linux 和 macOS 使用 `./mvnw`。测试报告位于 `target/desktop/surefire-reports`。
确认本次实际执行了预期的测试类，并检查报告里的异步异常。Kotlin 表达式体测试应保证返回 `Unit`，
尤其是使用 `runBlocking` 包裹文件写入的场景，否则 JUnit 可能未发现该方法。

## 改动与反例

[测试源码目录](../../src/test/kotlin/xyz/xuminghai/downloader)

| 改动 | 首先运行 | 不能丢失的验证 |
| --- | --- | --- |
| 任务调度 | `DownloadQueueTest` | 第三个任务排队，取消其中一个不影响另一个，同一路径不能重复入队 |
| 重试和合并 | `DownloadQueueTest`、`FfmpegProcessTest` | 三次 503 后复用成功分片，合并失败不发布，取消回收进程 |
| 主列表 | `VariantsTest`、`RecoveryTest` | 主、子列表分别按最终地址解析，拒绝混合标签，等待选流时释放名额 |
| 跨任务恢复 | `RecoveryTest`、`ProgressStoreTest` | 新队列复用完整分片，识别同长度损坏、索引截断和播放列表变化 |
| 关闭窗口 | `DownloadQueueTest` | 暂停、在途、排队任务同时存在，关闭后排队任务没有发出请求 |
| 密钥与 IV | `PlaylistRegressionTest`、`DownloaderTest`、`DownloadQueueTest` | 序号 IV、轮换、失败密钥重试及跨暂停共享 |
| 媒体列表 | `PlaylistTest`、`PlaylistRegressionTest` | 媒体解析器拒绝主列表、直播和不支持的分片，错误带行号 |
| 请求与续传 | `HttpFetchTest` | 200 截断，合法 206 追加，416 或范围矛盾后完整重取，弱 ETag 不续传 |
| 进度与实时速率 | `TransferMeterTest`、`HttpFetchTest` | 两个客户端、压缩前计数、重复字节、不规则采样间隔和空闲归零 |
| 隐私与输出 | `TaskLogTest`、`LogMaskTest`、`DownloaderTest` | 实际日志和错误信息不回显请求参数，保留已有文件 |
| 分层 | `ArchitectureTest` | 下载流程不依赖具体 HTTP 客户端与 FFmpeg，界面不能直接访问实现 |
| 窗口与统计 | `ComposeInteractionTest`、`StatisticsTest` | 无效输入、选流、保存确认、统计弹窗和虚拟时间采样 |
| Compose 界面 | `DesktopTest` | 渲染两个场景，通过语义树触发暂停、继续、重试、移除及新建操作 |

`DesktopTest` 在 Swing 事件线程进行离屏渲染。预览写入 `target/desktop/preview.png` 和
`target/desktop/preview-queue.png`。队列预览使用固定示例数据，不能作为真实吞吐量证据。
离屏渲染没有操作系统保存对话框，也无法验证便携版的原生窗口启动。
更多说明见[预览和测试](architecture.md#预览和测试)。

## 用日志还原现场

查找[任务日志](../desktop.md#诊断日志)中同一时间段的 `task` 编号。先定位终态，再向前查找阶段。
例如请求失败后出现以下事件时，可按字段区分问题。

| 事件或字段 | 如何解读 |
| --- | --- |
| `HTTP_RETRY`、`HTTP_FAILED` | 检查 `resource` 是列表、密钥还是分片，核对尝试次数和可用的 HTTP 状态 |
| `WAITING_FOR_RETRY` | 自动重试耗尽或操作可重试，本轮已结束，等待用户操作 |
| `RESTORED` | 用 `done` 和 `total` 判断校验后复用了多少片 |
| `FFMPEG_EXIT` | 合并进程的退出码，随后应检查是否有 `COMPLETED` |
| `FAILED`、`CLEANUP_FAILED` | 依据 `cause` 和可用的源码位置排查，清理失败还要检查文件占用 |

不启用 OkHttp 请求正文日志。需要复现时用回环 HTTP 服务生成相同状态码和响应形态，
避免把用户地址、代理、进度目录和原始异常附在公开 issue。

## 排查顺序

1. **输入后立即失败**。检查地址和代理格式、保存目标是否存在，以及 FFmpeg 是否可启动。
   使用 `FFMPEG_PATH` 时同时检查版本和编码器，替换版本可能与打包版本不同。
2. **分片显示完成但没有 MP4**。先看是否暂停，最后一片完成也要等继续。若提示重试合并，
   检查磁盘余量及媒体兼容性。已完成分片在本任务内保留，取消会清理。
3. **速率与文件大小不符**。检查是否有多个任务、正在写入的大分片、压缩或重试。
   单任务平均值使用 MiB/s，总速率使用十进制 bit/s。
4. **界面测试显示通过但有堆栈**。查看 Surefire XML 的 `system-err`，核对渲染、重测量和事件回调线程。
   避免在首次布局期间强制同步滚动。
5. **应用镜像多出原生库或测试依赖**。在 `verify` 阶段，`check-desktop-libraries` 要求
   `target/desktop/app/` 只有当前平台的一份 Skiko 原生 JAR，并排除 UI Test、协程测试、Kotlin Test 和 JUnit。
   先查依赖路径，再区分传递依赖和上一次构建留下的文件。

```powershell
.\mvnw.cmd dependency:tree "-Dincludes=org.jetbrains.skiko:*"
```

例如 `ui-test-desktop` 和应用共用 `ui-skiko-desktop`。即使 UI Test 自身只在测试范围，
也要确认 `skiko-awt-runtime-all` 没有通过共享组件进入运行时。切勿直接删除构建目录中的 JAR 来通过检查。

## 发布前补充验证

用 `./mvnw.cmd clean verify -P portable` 验证 Windows 镜像。发布流程见[清单](../release-checklist.md)。
发布前在目标系统用有权保存的点播样本验证原生文件选择、并行任务、取消后退出、重新启动及实际播放。
本地单平台结果不能替代其他系统的打包和启动检查。
