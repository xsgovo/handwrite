# 随手写架构

本应用用于本地手写草稿。架构变更先更新本文，再修改实现。新增功能优先在所属模块内按 Kotlin 包组织，新增 Gradle 模块应有明确的编译隔离、平台隔离或独立复用需求。

## 模块边界

工程包含六个业务模块。下表列出允许的直接项目依赖，禁止反向或循环依赖。

| 模块 | 职责 | 直接依赖 |
| --- | --- | --- |
| `:app` | 应用入口、导航、依赖组合、历史草稿、设置、系统分享和导出 | `:editor`、`:designsystem`、`:rendering`、`:document`、`:data` |
| `:editor` | 手写输入、画布、工具、页面和编辑会话 | `:designsystem`、`:rendering`、`:document` |
| `:rendering` | 笔迹与背景渲染、图片编码 | `:document` |
| `:data` | 文档、设置、背景资源的持久化 | `:document` |
| `:document` | 领域模型、读写契约与文档命令，纯 Kotlin/JVM | 无 |
| `:designsystem` | 主题、图标与通用 Compose 控件 | 无 |

模块名与源码包名独立。沿用现有 `core.*` 与 `feature.*` 包名，保持数据库、Proto、Worker 类名以及应用 ID 兼容。模块内部优先用 `internal` 或 `private`。Gradle 依赖优先用 `implementation`，公开签名涉及的依赖如契约中的协程 Flow 用 `api`。

## 应用与编辑

- `:app` 编排导航和系统交互。历史草稿、设置、导出保留各自的界面和状态，按包隔离。通过回调协作，不在页面间共享可变状态。仅为 Hilt 聚合依赖 `:data`，源码通过仓库契约访问数据，不引用存储实现。
- `:editor` 通过 EditorRoute 接收文档 ID 和导航、分享回调，用 EditorShareRequest 传递当前页。编辑器不依赖应用导航、WorkManager 或数据库实现。画布、页面操作、取色器和工具状态保留在编辑器内。页面顺序通过“所有页”的长按菜单调整，画布滑动仅切换显示页。
- 笔记风格按文档保存，旧文档默认横向翻页。用户选择的风格同时通过 SettingsRepository 保存为新笔记的默认值，打开已有文档沿用该文档的风格。横向翻页和垂直翻页共用单页视口、拖拽阈值、回弹动画和待添加页，只切换翻页轴。空白首页无需落库即可进入待添加页，确认加页后保留首页。
- 无限滚动按同一文档的纸张尺寸排列可见页并隐藏页缝。首页即使未落库也占一页，末尾只预留一页空白。拖动、惯性滚动和滚动条共用视口边界，写入预留页时才在事务内追加一页。滚动更新当前页时保持视口，页面面板跳转时重新定位。分享、页面操作及导出沿用原有分页边界。
- 笔迹和背景修改经 DocumentRepository.apply 提交，页面操作使用仓库对应方法。按完整笔形与纸面的相交结果确定笔迹归属，同一手势的元素变更合为一个命令，需要补页时通过 applyWithPages 在同一事务内创建页面并写入笔迹。CommandHistory 和 HistoryLimits 属于编辑器会话，历史只在进程内有效。命令读取、提交与历史确认需串行执行，提交成功后才推进栈，增量维护历史字节计数。删除页面不可撤销，删除后移除指向该页的历史。
- PDF 导入前由 `:rendering` 读取页数。DocumentRepository 在一次事务中替换当前页底图并将其余 PDF 页按顺序插到当前页之后，保留原有页面和元素。导入作为一个可撤销命令，重做时复用新增页 ID。
- 画布从下到上依次为纸张或 PDF 背景、图片元素、文字和笔迹。图片以页面逻辑矩形、旋转角和原图归一化裁剪范围保存，旧版图片背景原样读取。文字保留文本、位置、排版宽度、字号、颜色、缩放倍率和旋转角。旧文字按原大小和零旋转读取。指针和套索共用单页选区，背景不参与选择。单选图片或文字时共用四角等比缩放和绕中心旋转的手势，变换保留元素 ID，层级调整只交换图片顺序。笔迹移动分配新 ID 以更新渲染缓存。元素编辑通过 ReplaceElements 提交。
- 像素橡皮以逻辑直径和折线路径记录圆形擦除范围。手势中仅更新笔迹层的裁剪预览，抬手后统一计算受影响的笔迹。局部擦除随笔迹保存和移动，后写的笔迹不受旧擦除范围影响。一次手势可跨页撤销。
- 键盘输入在编辑器内维护临时文字和光标。画布实时预览与持久化文字共用 PageText 排版，结束编辑时一次提交。文字缩放只改变绘制变换，保留原换行。
- `:designsystem` 不依赖领域模型。ThemeMode 到 HandwriteThemeMode 的映射由 `:app` 完成，使用 LocalHandwriteColors 的控件放在 HandwriteTheme 内。

## 本地数据

- `:document` 的 model 包定义文档、页面、笔迹、背景、设置、ID、几何与错误类型。document 包定义 DocumentCommand、EpochClock、DocumentRepository、SettingsRepository 和 BackgroundResourceRepository。契约不暴露 Android、Room、DataStore 或 Proto 类型。
- `:data` 通过 PersistenceModule 绑定三个仓库。Room 事务直接完成文档写入，不增加操作日志或启动回放机制。Proto DataStore 保存设置。背景和图片共用内容寻址资源仓库。图片使用 page_elements 独立类型及 Proto 载荷，元素增删和页面、文档删除均在同一事务内维护资源引用计数。

## 渲染与导出

- 画布、缩略图、分享和导出采用相同图层顺序，共用图片变换、文字排版和擦除路径。原生包清单记录各页图片的位置、变换和资源哈希，文字和擦除范围也随包保存。

- 纸边裁剪作用于绘制结果。每个与笔形相交的页面保留同一笔的完整采样，按页转换坐标，允许带符号的页外坐标。页外采样用于重建边缘处的曲线和压力，原生包沿用有符号增量编码。画布、缩略图和导出均在纸张矩形内绘制。
- 屏幕和缩略图使用 InkDocumentRenderer，按笔迹 ID 缓存 Ink Stroke。canvas.concat 定位笔迹，传给 Ink 渲染器的同一矩阵用于抗锯齿和纹理质量计算。光栅导出使用软件绘制，两条路径共用 PressureRendering 的压力映射。
- PageRenderEngine 只通过背景资源契约查找文件。背景位图 LRU 容量为 2，按路径、资源类型、PDF 页码和目标尺寸缓存。PDF 按目标尺寸光栅化，图片只降采样。分享与导出在 finally 中释放渲染缓存。
- `:app` 中 PageImageSharer 和导出任务共用图片编码。DocumentExportWorker 通过 WorkManager 执行单页图片、长图、混合 PDF 和原生包导出，通过 Hilt EntryPoint 获取依赖。无限滚动笔记导出长图时不插入页间距，接续横线和方格。长图仍需一张合成位图，限制总像素和最大高度。原生包目前只支持导出。

## 构建

版本目录 `gradle/libs.versions.toml` 由根工程与 `build-logic` 共用。Android 公共设置由约定插件负责。唯一的 JVM 模块 `:document` 直接声明 Kotlin JVM 插件与 JDK 21 工具链。根任务 `verifyLocal` 执行所有 Android 模块的 Lint，并构建 Debug 和 Release APK。此任务不验证业务行为。
