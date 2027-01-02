# Release Checklist

发布新版本前按以下步骤检查。

## 准备

- [ ] 更新 `pom.xml` 中的版本号。
- [ ] 更新 `CHANGELOG.md`。
- [ ] 运行 `mise exec -- prek run --all-files` 和 `./mvnw.cmd clean verify -P coverage`，非 Windows 使用 `sh ./mvnw`。
- [ ] 如修改打包流程，至少验证一个平台的 `portable` profile。
- [ ] 如修改运行时依赖或 FFmpeg 版本，同步更新 `THIRD-PARTY-NOTICES.md` 和许可证原文。
- [ ] 核对 `check-desktop-libraries` 通过，每个平台只带对应的 Skiko 原生库。
- [ ] 使用解压后的程序验证选流、主动保存进度、重启载入和 MP4 播放。确认任务日志不含地址和文件路径。

## 创建 Tag

Tag 使用 `v主版本.次版本.修订号` 格式，例如：

```shell
git tag v0.0.3
git push origin v0.0.3
```

推送 `v*` tag 后，GitHub Actions 会自动：

- 运行测试
- 构建多平台 portable zip
- 生成 sha256 校验文件
- 创建或更新 GitHub Release

## 发布后检查

- [ ] Release 中包含所有目标平台 zip。
- [ ] 每个 zip 都有对应 `.sha256` 文件。
- [ ] zip 包含 `LICENSE`、`THIRD-PARTY-NOTICES.md` 和 `third-party-licenses`。
- [ ] Release notes 内容可读。
- [ ] 下载并启动至少一个平台产物。
