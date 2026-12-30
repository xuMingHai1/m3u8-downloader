# 下载流程与协议约定

[知识库首页](README.md) · [验证与排障](verification.md)

## 一次任务如何执行

1. `DownloadViewModel.submit` 用 `inputError` 做本地输入校验。`DownloadQueue.add` 规范化绝对输出路径，
   每项未结束的任务占用自己的路径，等待选择清晰度时也不能重复添加。
2. 每个 `DownloadTask` 持有独立的 `Downloader` 与 Job。`SupervisorJob` 隔离不同任务。
   `DownloadSession.run` 通过 `withPermit` 取得许可，在 IO 调度器执行一轮并归还许可。
   [协程 Semaphore][semaphore]
   按申请顺序唤醒等待者。继续和手动重试会重新申请，先完成的任务可能更晚入队。
3. `prepare` 用**最终响应地址**解析相对 URI。主列表和选中的媒体列表都可能重定向，
   须分别确定基址。取得媒体列表后检查 FFmpeg，再在输出目录下创建独立的 `.m3u8-*` 临时目录。
   若选了进度文件，先校验并复制完整分片。每个有网络请求的轮次共用一个 OkHttp 客户端。
4. `SegmentTransfer.receive` 用原子下标给最多 8 个工作协程分配分片。某个分片失败时，
   [coroutineScope][scope]
   会取消同一轮的其他子协程，等子协程退出后才返回。协程取消会向 OkHttp 的 Call 传递取消信号。
5. 下载或解密完成、输出流关闭且文件非空后，按下标记录分片长度并更新进度。
   同一任务重试时由 `Workspace.recheck` 检查已登记文件是否仍为普通文件且长度一致。
   这一步无法识别同长度的内容损坏。载入已保存进度时另外校验内容摘要。
6. `DownloadControl.beginMerge` 确认所有分片已完成且未暂停，通过原子比较把状态切到 `Merging`。
   FFmpeg 按列表下标读取本地文件，成功后才将 `merged.mp4` 移到目标位置。

## 状态和资源

| 状态 | 界面动作 | 名额和文件 |
| --- | --- | --- |
| `Queued` | 取消 | 等待许可，恢复时可带有已完成分片 |
| `Parsing` | 取消 | 持有许可，校验列表并检查 FFmpeg |
| `Selecting` | 选择清晰度、取消 | 释放许可，保留候选项，选中后重新排队 |
| `Receiving` | 暂停、取消 | 正在写入，最多 8 个分片协程 |
| `Receiving(paused=true)` | 继续、取消、收尾后保存 | 在途请求允许收尾，收尾后释放名额并保留分片 |
| `WaitingForRetry` | 重试、取消、有完整分片时保存 | 释放名额，保留本次列表、成功的密钥及分片 |
| `Saving` | 取消 | 重新申请许可，写入索引并保留目录 |
| `Saved` | 移除记录 | 任务结束，保留进度目录，未生成 MP4 |
| `Merging` | 取消 | 持有许可，取消时等待进程退出再清理 |
| `Completed` | 移除记录 | 只保留最终 MP4 |
| `Cancelled`、`Failed` | 重新下载、移除记录 | 本次任务结束，重新下载会创建新任务 |

`DownloadControl.awaitCommand` 观察当前状态，用户在进入等待之前点了「继续」也能生效。
失败后不能拿上轮已取消的 `Deferred` 再次等密钥。直接调用公开的 `Downloader.download` 时没有交互队列，
只接受媒体列表，重试耗尽时返回 `Failed`。

## 进度文件

`ProgressStore` 按大端顺序写入版本号（4 字节）、列表指纹（32 字节）、分片数（4 字节）。
列表指纹是最终媒体列表 URI 的 ASCII 字节、零字节和解压后列表原始字节连接后的 SHA-256。
每个下标记录长度（8 字节），零表示不完整。非零长度后跟对应本地 TS 的 SHA-256（32 字节）。
写完并关闭索引后，`Workspace.retain` 移动本次专属目录并将其排除在自动清理之外。

载入时用新请求的媒体列表确定数量和文件名。只从索引旁按下标读取普通文件，边复制边校验，
不执行进度文件中的指令，也不将保存目录交给 FFmpeg。损坏或截断的索引会使本次载入失败。
源文件缺失、大小或摘要不符时该片重新下载。摘要用于发现不一致，不能鉴别进度来源是否可信。

**风险**  暂停或等待重试期间，临时目录中可能有解密后的媒体。正常结束会清理任务目录，
强制终止、文件被占用或系统崩溃可能留下临时文件。仅用户明确保存的副本可供以后载入，应用不会扫描旧目录。

## HLS 约定

- [RFC 8216 §4.3.4.2](https://www.rfc-editor.org/rfc/rfc8216.html#section-4.3.4.2)
  定义 `EXT-X-STREAM-INF` 的带宽和可选分辨率。`parseVariants` 过滤引用 AUDIO 或 VIDEO 组的选项，
  按 BANDWIDTH 降序展示。带宽是列表声明值，和底栏实测值含义不同。
  主列表混入媒体标签、会话密钥或所选列表仍为主列表时拒绝继续。
- [RFC 8216 §4.3.3.4](https://www.rfc-editor.org/rfc/rfc8216.html#section-4.3.3.4)
  允许 `EXT-X-ENDLIST` 出现在列表中任意位置。当前解析器选取更窄的点播子集，
  要求有 `#EXTM3U`、每个媒体 URI 前有 `EXTINF`、有结束标签，且结束后只允许空行和普通注释。
  列表上限 8 MiB，按解压后的字节数计算。
- [RFC 8216 §4.3.2.4](https://www.rfc-editor.org/rfc/rfc8216.html#section-4.3.2.4) 和
  [§5.2](https://www.rfc-editor.org/rfc/rfc8216.html#section-5.2) 定义密钥作用域与初始化向量。
  当前支持 AES-128 identity。显式 IV 优先，否则用媒体序号的大端值补齐 16 字节。
  `METHOD=NONE` 清除前一个密钥，`DISCONTINUITY` 不会自动清除密钥。
- 原始媒体序号用于隐式 IV，列表下标用于本地文件名。例如起始序号为 42 时，文件仍从 `0.ts` 开始。
  密钥只在同一任务中按 URI 共享，同一密钥 URI 内容在该任务内应保持稳定。
- [RFC 8216 §4.3.2.2](https://www.rfc-editor.org/rfc/rfc8216.html#section-4.3.2.2)
  的 `EXT-X-BYTERANGE` 描述资源中构成一个分片的区间。当前仅实现完整分片中断后的 HTTP 续传，
  明确拒绝此标签以及 `EXT-X-MAP`、`EXT-X-GAP` 和 `EXT-X-I-FRAMES-ONLY`。

## 范围传输

[If-Range](https://www.rfc-editor.org/rfc/rfc9110.html#section-13.1.5)、
[Content-Range](https://www.rfc-editor.org/rfc/rfc9110.html#section-14.4) 和
[部分响应组合](https://www.rfc-editor.org/rfc/rfc9110.html#section-15.3.7.3) 约束同一表示的拼接。

`downloadSegment` 为未加密整段请求 `identity`。若第一次请求只收到 `abc`，预期总长为 6，
仅当有可用的强 ETag 时才发送 `Range: bytes=3-` 和 `If-Range`。服务端可能返回以下结果。

| GET 结果 | 写盘选择 |
| --- | --- |
| 200，正文为 `abcdef` | 截断后写入 `abcdef`，不能得到 `abcabcdef` |
| 206，`bytes 3-5/6` | 验证最终地址、范围、已知总长、返回的 ETag 及已知正文长度，追加后复核文件大小 |
| 206，`bytes 3-4/5` | 即使 ETag 相同，总长也与前一响应矛盾，放弃续传 |
| 416，或范围不匹配 | 清除验证条件，有剩余重试次数时改为完整请求 |

每轮每次请求最多自动重试两次，间隔 500 毫秒和 1 秒。网络读写失败、408、429、5xx 才进入相应重试路径。
手动重试只复用完整分片。AES-128 分片通过输入流解密，失败后从该分片开头重新读取。

## 速率、合并与可见结果

- `TransferMeter` 在解压和解密前统计应用实际读入的响应体，包括重试时重复接收的字节。
  每秒取出所有任务的增量，用实际经过的单调时钟时间计算 bit/s。不包含 HTTP 头、TLS 或 TCP 开销。
- `Receiving.bytes` 为完整分片落盘后的字节总数。平均速率扣除恢复时已复制的分片，按创建传输后的时间计算，
  包含中途暂停和等待重试的时间。因此卡片和底栏的数值没有简单的倍数关系。
- [FFmpeg concat 文档](https://ffmpeg.org/ffmpeg-formats.html#concat) 要求各文件的流及时间基等兼容。
  合并仅允许本地文件协议与受限相对路径，使用流复制。退出码为零且产物为非空普通文件才允许移动。
  这些条件不能证明所有帧都可解码。输出位置已存在时不得请求替换。

[semaphore]: https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines.sync/-semaphore/
[scope]: https://kotlinlang.org/api/kotlinx.coroutines/kotlinx-coroutines-core/kotlinx.coroutines/coroutine-scope.html
