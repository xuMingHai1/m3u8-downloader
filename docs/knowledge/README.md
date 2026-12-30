# M3U8 下载器开发知识库

项目的目标是把用户有权保存的点播 TS 列表完整下载，按播放顺序合并到一个新的 MP4 文件。
代码位于 [Kotlin 源目录](../../src/main/kotlin/xyz/xuminghai/downloader)，版本以 [pom.xml](../../pom.xml) 为准。

| 想解决的问题 | 先读这里 |
| --- | --- |
| 怎样运行、添加、恢复或取消任务 | [桌面版操作说明](../desktop.md) |
| 修改哪个组件，怎样运行预览和检查分层 | [桌面开发指南](architecture.md) |
| 谁拥有任务、分片和临时文件，出错后如何恢复 | [下载流程与协议约定](transfer.md) |
| 如何验证改动、定位失败和复查截图 | [验证与排障](verification.md) |
| 如何构建发布包 | [发布清单](../release-checklist.md)和 [CI 配置](../../.github/workflows/build.yml) |

## 从原 Java 实现读起

原实现可在提交 `5d5dbc44b94ccc4b9ded6ad37624139be97fd6c7` 查看。无需切换当前工作树。

```shell
git show 5d5dbc4:src/main/java/xyz/xuminghai/m3u8_downloader/task/M3U8Task.java
git show 5d5dbc4:src/main/java/xyz/xuminghai/m3u8_downloader/http/M3U8HttpClient.java
```

| 原实现 | 要保留的行为 | 当前入口 |
| --- | --- | --- |
| `DownloadView`、`M3U8Service` | 独立的进度、暂停、取消与重试 | `ui/DownloadViewModel.kt`、`DownloadQueue.kt` |
| `M3U8Task.tsTaskResume` | 重试时复用完成分片，按列表顺序合并 | `download/SegmentTransfer.kt`、`storage/Workspace.kt` |
| `M3U8Parse` | 保留媒体序号、密钥作用域、相对地址及错误行号 | `Playlist.kt`、`PlaylistRegressionTest` |
| `M3U8HttpClient`、`DownloadPathSubscriber` | 并发、重试、流式写盘与计量 | `network/HttpFetch.kt`、`TransferMeter.kt` |
| `M3U8Task.ffmpegTask` | 只在分片齐全后合并 | `media/Ffmpeg.kt`、`DownloadControl.beginMerge` |
| `LogMaskUtils` | 诊断信息不公开敏感字段 | `logging/TaskLog.kt`、`TaskLogTest`、`LogMaskTest` |

### 需要区分的设计变化

- 原任务通过虚拟线程、Future 与屏障协调，现由队列控制任务数，每项再用协程领取分片。
  任务之间隔离失败，任务内部的分片失败会结束当前轮次。两层并发分别受限。
- 原 Java 版本允许暂停后更换部分参数。当前队列在同一任务内固定地址、代理与目标，
  要更换参数需新建任务。这样已完成的文件、解析基址和密钥只对应一份点播列表。
- 旧版用 HEAD 信息预选追加模式。新实现用实际 GET 响应决定截断或追加，详见[范围传输](transfer.md#范围传输)。
- 原版直接写最终文件。当前实现先在目标同目录下的专属子目录合并，检查进程退出码及输出后再移动。

## 需求与边界

- [#3 多任务执行列表](https://github.com/xuMingHai1/m3u8-downloader/issues/3) 对应 `DownloadQueue`。
  默认并行 2 项，每项最多 8 个分片。该组合用于限制资源占用，未做吞吐最优性评测。
- [#4 底栏总比特率](https://github.com/xuMingHai1/m3u8-downloader/issues/4) 对应 `TransferMeter` 和 `TransferFooter`。
- [#5 统计分析](https://github.com/xuMingHai1/m3u8-downloader/issues/5) 目前覆盖本次会话的速率曲线、
  峰值、接收量和当前任务状态计数。尚无持久历史报表。
- 桌面队列支持在主列表中手选独立媒体流和主动保存、载入进度。直播、初始化分片、字节范围媒体、
  外置音视频合流和 DRM 不在已支持范围。具体限制见[操作说明](../desktop.md)。

## 维护方法

行为改变时，在对应页面一起记录依据、项目选择、容易出错的反例和可执行测试。
协议语义优先查规范，当前能力以实现和测试为准。构建结果和耗时会变化，复核时重新运行命令。
不要把真实链接、密钥、用户目录、代理凭据或下载媒体写入示例。
