# Branch Protection

建议在 GitHub 仓库 `Settings -> Branches` 或 `Settings -> Rules -> Rulesets` 中配置主分支保护。

## 推荐规则

目标分支：

- `main`
- `master`

推荐设置：

- Require a pull request before merging
- Require status checks to pass before merging
- Require branches to be up to date before merging
- Required status check: `Test`
- 将检查来源限定为 GitHub Actions。`Test` 包含 prek、全量测试、ArchUnit、JaCoCo、PIT 与 Windows 镜像。
- 有独立审查者时要求 Code Owner 批准并在新提交后撤销旧批准。单人维护时避免配置无法满足的自审要求。
- 修改工作流、mise、prek、POM 或 Wrapper 时，维护者单独检查执行权限和是否削弱验证。
- Restrict deletions
- Block force pushes

## Tag 发布约定

- Release tag 使用 `v*`，例如 `v0.0.3`。
- tag 应从主分支上已经通过 CI 的 commit 创建。
- 不建议覆盖已发布 tag；如需修复，发布新的 patch 版本。

## 注意

先用普通 PR 确认 `Build` 工作流生成 `Test`，再将其设为必需。检查目标分支匹配实际默认分支。
若启用合并队列，另核对 `merge_group` 运行。不要将仅在发布构建中执行的平台矩阵设为 PR 必需项。

分支保护是 GitHub 仓库设置，不会因为提交本文件自动生效。维护者需要在 GitHub 页面手动开启。
