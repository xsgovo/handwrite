# 开发工作流程

在仓库根目录使用 PowerShell 执行以下命令。首次运行先查看 [README](../README.md) 中的环境要求。

## 1. 确认工作区

```powershell
git status -sb
git switch dev
```

切换前先确认已有改动的归属，避免把其他任务的文件带入本次提交。`dev` 用于日常开发，`master` 保持可发布状态。

## 2. 修改与调试

按[架构文档](../ARCHITECTURE.md)确定模块边界。需要调整架构时先更新文档。用户可见的变化随开发提交到[待发布说明](releases/pending.md)，日常不修改版本号。

在 Android Studio 运行 `app`，或执行 `.\gradlew.bat :app:assembleDebug` 生成调试包。调试版与正式版数据独立，调试版看不到正式版笔记是预期行为。

## 3. 按影响范围验证

| 改动 | 建议验证 |
| --- | --- |
| 仅文档 | 检查描述与实现是否一致，确认相对链接有效 |
| 纯 Kotlin 文档模块 | `.\gradlew.bat :document:compileKotlin` |
| 单个 Android 模块 | 例如 `.\gradlew.bat :editor:compileDebugKotlin` |
| 跨模块、构建配置、存储或其他高风险改动 | `.\gradlew.bat verifyLocal` |

[verifyLocal](../build.gradle.kts) 执行五个 Android 模块的 Lint，并构建 Debug 和 Release APK。它不会安装应用或验证业务行为。

按改动选择设备验证场景，记录实际结果和未验证项。

- 手写：连续书写、擦除、撤销，翻页后检查笔迹归属。
- 存储：使用测试笔记，关闭应用后重新打开，检查页面顺序、笔迹和背景。涉及升级时还要检查旧版笔记。
- 导出：打开导出的文件，对照原稿检查页数、顺序和内容。

## 4. 审查并提交

```powershell
git diff --check
git status --short
# 用实际路径替换占位符
git add -- <相关文件路径>
git diff --cached
git diff --cached --check
git commit -m "<说明改动及原因>"
git status -sb
```

每次只提交一个独立变更。需要同步远端时执行 `git push origin dev`，这不会触发发布。准备正式发布时转到[发布指南](RELEASE.md)。
