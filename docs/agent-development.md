# Agent 主导的开发流程

从 [AGENTS.md](../AGENTS.md) 了解模块和边界。维护者给出任务目标和不可改变的行为，
Agent 负责把需求转换成可复现的结果，完成实现、测试、文档、差异审查和交接。
可以直接在会话中交办，也可使用 [任务模板](../.github/ISSUE_TEMPLATE/agent_task.yml)。
无需为小修改创建额外文件。提交 issue 本身不会启动 Agent。

## 接手到交付

1. **建立基线**。记录分支、`git rev-parse --short HEAD` 和 `git status --short --branch`。
   分别检查 `git diff`、`git diff --cached` 和未跟踪文件。已有失败单独记录。禁止用重置工作区消除干扰。
2. **明确验收**。写出正常路径、至少一个反例和非目标。影响正确性的歧义先确认。
   跨模块变更先读[分层](knowledge/architecture.md)与[协议约定](knowledge/transfer.md)，
   按可验证的行为拆分。涉及兼容性时写明替代方案和选择理由。
3. **实现与复现**。按[回归索引](knowledge/verification.md)选择测试，缺陷尽量先展示失败。
   例如续传修复要用回环服务复现范围冲突，验证完整重取后文件内容，并保留合法 206 的追加用例。
   不使用真实用户资源。行为、配置或依赖变更同步维护对应文档和许可证说明。
4. **自审**。从用户操作反查调用链和文件副作用，特别检查取消期间写入、失败清理、日志和恢复兼容性。
   检查新增文件是否纳入交付，逐项找出可能让测试误通过的条件。修正后重跑受影响的验证。
5. **交接**。按 [PR 模板](../.github/pull_request_template.md)逐条对应验收和证据。
   跨会话在原任务中保留基线、改动文件、已跑命令及结果、尚未验证的风险和下一步。
   接手时重新核对工作树。只记录脱敏摘要，不附原始日志或本机路径。

## 中断与恢复

跨会话任务在原任务或本地 `target/handoff.md` 记录下列字段。每次验证失败、阶段完成和交接时更新。
本地记录可跨 Maven clean 保留，切换机器或清理工作树前把脱敏摘要留在原任务。

```text
目标与非目标 / 已授权的操作
分支与完整 HEAD / 原有暂存、未暂存、未跟踪文件 / 本次修改
验收条件 / 对应命令与退出状态 / 最近通过或失败的证据
尚未验证的风险 / 首个待执行命令 / 需要维护者处理的事项
```

恢复时重新执行第 1 步。即使 HEAD 相同也要检查未提交内容。差异不符时重新定位影响范围，
先复现最近的失败，再跑受影响的测试和完整门禁。交接文件中的命令只作线索，不自动执行。
远端检查必须对应当前 PR 提交。构建中断或报告缺失视为未验证。

## 可执行门禁

在仓库根目录使用 Git 和 JDK 27。`./mvnw.cmd -v` 显示实际 Java 版本。Linux 和 macOS 使用 `sh ./mvnw`。
日常定位只需 Maven Wrapper。完整检查还需要 Python 3（prek 的 pygrep 使用）和
[mise](https://mise.jdx.dev/)。先审阅 [mise.toml](../mise.toml) 和
[检查配置](../.pre-commit-config.yaml)，在可信工作区运行 `mise install`。
也可直接将清单中对应版本的三个 CLI 放入 PATH，省略 `mise exec --`。无需安装 Git 钩子。

| 命令 | 用途 |
| --- | --- |
| `mise exec -- prek run --all-files` | 已跟踪文件路径、Kotlin 许可头、Lychee 离线链接与 actionlint |
| `./mvnw.cmd test "-Dtest=ArchitectureTest"` | 快速检查分层和 JUnit 方法签名 |
| `./mvnw.cmd clean verify -P coverage` | 全量测试、覆盖率、报告完整性和运行时依赖 |
| `./mvnw.cmd clean verify -P "coverage,mutation"` | 加入请求校验变异测试 |
| `./mvnw.cmd clean verify -P "coverage,mutation,portable"` | 另构建当前系统的便携版镜像 |
| `./mvnw.cmd clean test -P jfr` | 需要分析性能、线程或内存时单独录制测试 JVM |

**风险**。`--all-files` 按 Git 跟踪集合检查。提交前用 `git status --short --untracked-files=all`
核对未跟踪项，对拟纳入的新文件额外执行 `mise exec -- prek run --files 文件路径`。
路径和许可头检查无法识别正文中的隐私数据。CI 在干净检出上执行。
`clean` 清理 `target/desktop`，不要在同一工作树并行构建或在该目录存放需要保留的证据。

### 判断结果

- Maven Enforcer 要求 JDK 27。Surefire 拒绝零测试，ArchUnit 检查七层依赖和编译后的普通
  `@Test` 方法返回类型、可见性及类名。每个 `*Test.kt` 必须对应同包同名测试类。
- `coverage` 在 verify 阶段通过 Maven AntRun 的文件选择器匹配源文件与 Surefire 报告，
  拒绝缺失的报告、跳过项及报告中可见的未捕获线程异常。失败时先读 `target/desktop/surefire-reports`。
  禁止修改报告、跳过测试或只重跑成功用例。只跑指定测试用 `test` 阶段。
- JaCoCo 对整个应用设置行覆盖率 89%、分支覆盖率 66% 下限，取自 Windows 首次全量实测向下取整。
  查看 `target/desktop/coverage/index.html` 与 `jacoco.xml`。检查未覆盖路径和断言质量。
  整体覆盖率无法保证某个测试未被删除，审查测试删改时逐条对照[行为回归索引](knowledge/verification.md)。
- PIT 仅对 `RequestValidationKt` 使用 `RequestValidationTest`。查看 `target/desktop/pit-reports/mutations.xml`。
  首次实测杀死 23/26，门槛 88%。三个存活项均移除了编译器生成的非空检查。检查新增存活项，
  不因总分通过而忽略变化。代理端口 65536 必须在校验层抛出 DownloadFailure，不能只检查表单报错。
- 用 `jfr summary target/desktop/tests.jfr` 确认录制有效，必要时用 JDK Mission Control 查看线程和分配。
  录制包含测试框架开销和可能敏感的运行环境信息，仅限本地分析。禁止提交或自动上传。
- Qodana 的项目 JDK 与 Maven 对齐，当前只作为独立静态分析配置。截图复查、原生窗口和跨平台播放
  仍按[验证指南](knowledge/verification.md)和[发布清单](release-checklist.md)执行。

## 独立评测

Inspect AI 用五个脱敏场景评测恢复、断言、续传、验证与权限判断。仅评测选择题，不授予执行权限，
也不能用来证明能独立修改代码。在仓库根目录使用 Python 3.12。

```powershell
python -m venv target/inspect-env
./target/inspect-env/Scripts/python.exe -m pip install -r tools/evals/requirements.txt
./target/inspect-env/Scripts/python.exe -B -m unittest discover -s tools/evals
```

离线自测分别验证全对和部分错误的评分，并验证同目录再次执行会复用已完成的评测。
获得服务、数据和费用授权后，将 `$env:INSPECT_EVAL_MODEL` 设为已配置的模型标识，执行以下命令。

```powershell
./target/inspect-env/Scripts/inspect.exe eval-set tools/evals/decisions.py --model $env:INSPECT_EVAL_MODEL `
  --log-dir target/inspect-runs/run-01 --retry-attempts 1
```

中断后用同一命令和目录恢复。题目、模型或版本变化时使用新目录。复查逐题结果，记录模型、版本、
准确率和失败场景。执行成功只表示评测完成。日志仅限本地。

Qodana 需单独确认服务授权。在全新、可信且不含私有文件的检出中配置进程级 `QODANA_TOKEN`，
确认允许向 Qodana Cloud 提交分析数据后运行。不要把密钥写入配置或命令行。

```powershell
if (!$env:QODANA_TOKEN) { throw "尚未配置 Qodana 项目令牌" }
docker run --rm -e QODANA_TOKEN -v "${PWD}:/data/project" jetbrains/qodana-jvm:2026.3
```

核对报告的提交、JDK、Maven 导入结果、实际分析的 Kotlin 文件与问题清单。导入失败或零文件均不能算通过。

## 合并与权限

[Build](../.github/workflows/build.yml) 的 `Test` 在 Windows 运行 prek 和 `coverage,mutation,portable`。
PR 和合并队列只执行验证。平台矩阵沿用上游测试结果，标签发布流程单独持有写权限。
维护者按[分支保护指南](branch-protection.md)启用必需检查，审查工作流、Wrapper、门禁本身及测试删改。
仓库内脚本不能强制远端合并策略。未经授权不修改账号、全局配置、外部服务或发布内容。

流程参考 [AGENTS.md](https://agents.md/) 的仓库指引方式和
[OpenAI 的工程实践](https://openai.com/index/harness-engineering/) 中的知识库与自动约束做法。
