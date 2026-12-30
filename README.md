# 随手写

一个无需账号和网络服务、专为三星平板打造的完全本地运行的 Android 手写画板应用。使用手写笔或手指在画布上记录内容，并快速保存为图片来共享。

![1](./1.webp)

## 功能

- 手写笔迹输入，支持笔宽、颜色、橡皮擦和压力敏感度
- 撤销、重做和清空当前页面
- 白色、横线、方格以及图片/PDF 页面背景
- 文档库：新建、打开和永久删除文档
- 在“所有页”中长按缩略图，可添加书签、上移、下移或删除页面
- 导出当前页面图片、全部页面长图、混合 PDF 或原生 ZIP 文档包
- 分享当前页面图片
- 输入方式、笔侧键动作、主题、图片格式和压缩质量设置

## 环境要求

- Android Studio
- JDK 21（Gradle 工具链自动解析；Android 模块以 Java 17 编译）
- Android SDK 37
- Android 12（API 31）或更高版本的设备/模拟器

## 构建与运行

在项目根目录执行：

```powershell
# 构建 Debug APK
.\gradlew.bat :app:assembleDebug

# 对所有 Android 模块执行 Lint，构建 Debug 和 Release APK
.\gradlew.bat verifyLocal
```

以上命令不运行自动化业务测试。手写交互、笔记保存与重新打开、导出结果等需要在设备上人工验证。

Debug APK 默认生成在 `app/build/outputs/apk/debug/` 目录下。也可以使用 Android Studio 打开项目并运行 `app` 配置。

调试版显示为“随手写（调试）”，包名为 `com.xsgovo.handwrite.debug`，可与正式版并存。两者数据独立。旧调试版使用正式包名，切换前请将重要笔记导出到应用外并核对备份，卸载会清除本地数据。

## 发布

版本号取北京时间的发布日期。例如，1 月 5 日当天的首版为 `2027.01.05`，后续依次为 `2027.01.05.1`、`2027.01.05.2`，次日首版为 `2027.01.06`。每次正式发布时 `versionCode` 加一，日常开发和构建不改变版本。

1. 在 `dev` 上开发，把面向用户的变化写在 `docs/releases/pending.md` 注释下方，提交全部修改。首次使用时确保本地和 origin 均有 dev、master，且 dev 包含最新 master。
2. 在仓库根目录运行 `.\release.ps1 -Preview` 预览版本和说明。运行 `.\release.ps1` 会执行完整验证、提交版本、合并到 master、快进 dev，并原子推送两个分支。脚本需要两个分支的直接推送权限。
3. 在 GitHub Actions 查看发布结果。仓库需配置 `RELEASE_KEYSTORE_BASE64`、`RELEASE_STORE_PASSWORD`、`RELEASE_KEY_ALIAS`、`RELEASE_KEY_PASSWORD`，沿用历史正式版签名密钥。本地 release 使用未跟踪的 `keystore.properties`，应指定同一密钥。不要提交密钥或密码。

本地验证失败会保留版本和说明改动。检查后还原这次生成的改动再重试。若仅推送失败，确认远端没有冲突后执行 `git push --atomic origin dev master`。若云端失败，重跑对应的 Actions 任务，无需再次升版。

## 项目结构

| 模块 | 职责 |
| --- | --- |
| `app` | 入口、导航、依赖组合、草稿历史、设置、分享和导出 |
| `editor` | 手写编辑、工具、页面管理和撤销历史 |
| `document` | 纯 Kotlin 领域模型、文档命令和读写契约 |
| `data` | Room、DataStore 和背景资源持久化 |
| `rendering` | 墨迹、背景渲染与图像编码 |
| `designsystem` | Compose 主题、图标和共享控件 |

项目采用 Kotlin、Jetpack Compose、Room、DataStore、Hilt 和 AndroidX Ink 构建。详细架构约束见 [ARCHITECTURE.md](ARCHITECTURE.md)。
