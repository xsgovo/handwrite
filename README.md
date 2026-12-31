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

## 开发与发布

- [开发工作流程](docs/WORKFLOW.md)
- [发布指南](docs/RELEASE.md)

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
