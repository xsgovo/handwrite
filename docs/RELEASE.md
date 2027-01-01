# 发布指南

从干净的 `dev` 工作区发布。以下命令在仓库根目录执行。正式运行会更新并推送 `dev` 和 `master`，推送 `master` 会触发 GitHub 发布。

## 发布前准备

- 本地和 `origin` 都有两个分支。本地 `master` 与 `origin/master` 一致，`dev` 包含 `master` 和 `origin/dev` 的全部提交。发布者需要两个分支的直接推送权限。
- GitHub Actions 配置 `RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS` 和 `RELEASE_KEY_PASSWORD`。沿用历史正式签名密钥。本地签名使用未跟踪的 `keystore.properties`，不要提交密钥或密码。
- 对照 `git log master..dev --oneline` 核查[待发布说明](releases/pending.md)，将正文写在注释下方并提交。参照 [1.0.2](releases/1.0.2.md)，只写可确认的用户可见变化、升级注意事项和已知限制。省略内部重构细节。标题由脚本生成，安装包名、SHA256、构建信息和对比链接由流水线追加。

## 预览与正式执行

```powershell
git status -sb
.\release.ps1 -Preview
```

预览只读取本地版本和正文，不检查远端同步、标签冲突或构建结果。确认无误后执行一次：

```powershell
.\release.ps1
```

[发布脚本](../release.ps1)按以下顺序执行。

1. 拉取远端引用和标签，检查分支关系与目标标签冲突。
2. 更新版本，将正文归档为 `docs/releases/<versionName>.md`，重置待发布模板。
3. 运行 `verifyLocal` 和差异检查，将版本与说明一起提交到 `dev`。
4. 用 `--no-ff` 将 `dev` 合并到 `master`，切回 `dev` 并快进到合并提交，原子推送两个分支。

## 版本规则

[应用构建配置](../app/build.gradle.kts)是版本号的唯一来源。本地与云端共用[版本脚本](../scripts/ReleaseVersion.ps1)。

- `versionName` 按北京时间（UTC+8）取日期，禁止回退。例如首版为 `2027.01.05`，同日后续为 `2027.01.05.1`、`2027.01.05.2`，次日首版为 `2027.01.06`。
- `versionCode` 每次正式升版加一，从 `1.0.2` 的 2 迁移到首个日期版本的 3。重跑和补发沿用提交中的版本，即使跨天也不升版。

## 确认云端结果

在 GitHub Actions 查看 [Publish Signed Release APK](../.github/workflows/publish-signed-release.yml)。工作流校验版本、标签与发布说明，缺少说明时会在构建前停止。随后恢复签名密钥，运行完整验证，检查产物并发布。

确认 GitHub Releases 中的标签 `v<versionName>` 指向本次合并提交，正文和 `handwrite-v<versionName>.apk` 均已就绪。

## 失败后恢复

先用 `git status -sb` 和 `git log --oneline --graph --all -12` 确认停在哪一步。

| 失败阶段 | 处理方式 |
| --- | --- |
| 本地验证失败，尚未提交 | 检查保留的改动。恢复原版本和待发布正文，移除仅由本次生成的归档，修复问题并提交后重新预览。 |
| 已提交版本，合并或快进失败 | 保留版本提交，核对分支历史，从未完成的合并或快进步骤继续，避免再次升版。 |
| 仅推送失败 | 执行 `git fetch origin --tags`，核对远端与本地提交，解决冲突或权限问题后重试 `git push --atomic origin dev master`。 |
| 云端失败 | 检查失败步骤及已有 Release 和附件，优先重跑原任务。需要手动补发时选择 `master`，确认目标提交正确。同名标签仅可复用指向本次提交的标签。 |
