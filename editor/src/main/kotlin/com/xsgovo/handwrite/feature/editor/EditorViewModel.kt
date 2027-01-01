package com.xsgovo.handwrite.feature.editor

import androidx.annotation.StringRes
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.xsgovo.handwrite.core.document.BackgroundResourceRepository
import com.xsgovo.handwrite.core.document.DocumentCommand
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.document.EpochClock
import com.xsgovo.handwrite.core.document.SettingsRepository
import com.xsgovo.handwrite.core.document.ResourceInput
import com.xsgovo.handwrite.core.document.StoredResource
import com.xsgovo.handwrite.core.model.AppSettings
import com.xsgovo.handwrite.core.model.BackBehavior
import com.xsgovo.handwrite.core.model.BrushStyle
import com.xsgovo.handwrite.core.model.BrushId
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.DomainFailure
import com.xsgovo.handwrite.core.model.DomainResult
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.FolderId
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.ResourceId
import com.xsgovo.handwrite.core.model.InputMode
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.NameResult
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.Page
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.PageTemplate
import com.xsgovo.handwrite.core.model.PressureSensitivity
import com.xsgovo.handwrite.core.model.SideButtonAction
import com.xsgovo.handwrite.core.model.StrokeElement
import com.xsgovo.handwrite.core.model.ErasePath
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.rendering.PixelEraser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.xsgovo.handwrite.core.rendering.ImportedAsset
import com.xsgovo.handwrite.core.rendering.inspectAsset
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val NEW_DOCUMENT_TITLE = "新文档"
private const val PENDING_TITLE_KEY = "pendingDocumentTitle"

enum class EditorTool {
    PEN,
    ERASER,
    LASSO,
    POINTER,
}

// 展示面：真实页面，或紧随最后一页的待添加虚拟页。虚拟页仅存在于会话状态，
// 不落库、不参与导出与页数统计，作为普通翻页目标参与切换。
sealed interface EditorSurface {
    data class Page(val pageId: PageId) : EditorSurface
    data object PendingAdd : EditorSurface
}

// 拖拽方向上的相邻展示面：真实页携带内容供画布预览渲染；
// 待添加虚拟页以哨兵表示，其内容由界面槽位图层提供。
sealed interface EditorNeighbor {
    data class Page(val content: PageContent) : EditorNeighbor
    // 未落库首页仅供从待添加页滑回时预览。
    data object Blank : EditorNeighbor
    data object PendingAdd : EditorNeighbor
}

// 橡皮擦的工作方式：STROKE 划过的整条笔画被删除；PIXEL 只擦除橡皮圆盘覆盖的轨迹，
// 笔画在擦除处断开并拆分为多条存留笔画。
enum class EraserMode {
    STROKE,
    PIXEL,
}

// 编辑器的唯一状态容器：文档与页面数据（Room 回读）、当前页内容、工具与笔刷参数、
// 设置回显字段（inputMode/sideButtonAction/backBehavior 等来自设置流）、撤销状态。
// 回显字段中笔迹相关的几个（色槽/候选/笔宽）只在首次加载采用，见 init 内说明。
data class EditorUiState(
    val documentId: DocumentId? = null,
    val surface: EditorSurface? = null,
    // 画布会话状态键：真实切面（翻页、进出待添加页）时递增，临时会话物化（null → Page）
    // 不递增。画布据此重建会话状态，物化首笔不会误判为切面而清掉正在提交的笔画回显。
    val canvasSession: Int = 0,
    val layout: NoteLayout = NoteLayout.HORIZONTAL,
    val pages: List<PageContent> = emptyList(),
    val pendingAddBackground: PageBackground = PageBackground.Solid(),
    val documentName: String = NEW_DOCUMENT_TITLE,
    val pageSize: LogicalSize = PageTemplate.LEGACY_PORTRAIT.size,
    val background: PageBackground = PageBackground.Solid(),
    val backgroundResource: StoredResource? = null,
    val elements: List<PageElement> = emptyList(),
    val tool: EditorTool = EditorTool.PEN,
    val eraserMode: EraserMode = EraserMode.STROKE,
    val eraserSize: Int = DEFAULT_ERASER_SIZE,
    val inputMode: InputMode = InputMode.FINGER,
    val colorSlots: List<Int> = AppSettings.DEFAULT_COLOR_SLOTS,
    val activeColorSlot: Int = 0,
    val pickerCandidates: List<Int> = AppSettings.DEFAULT_PICKER_CANDIDATES,
    val widthSteps: List<Int> = AppSettings.DEFAULT_WIDTH_STEPS,
    val activeWidthSlot: Int = 1,
    val activeBrushId: BrushId = BrushId.MONOLINE,
    val pressureSensitivity: PressureSensitivity = PressureSensitivity.STANDARD,
    val sideButtonAction: SideButtonAction = SideButtonAction.TEMPORARY_ERASER,
    val zoomPercent: Int = 100,
    val zoomLocked: Boolean = false,
    val backBehavior: BackBehavior = BackBehavior.OPEN_LIBRARY,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val isSaving: Boolean = false,
) {
    val activeColor: Int get() = colorSlots[activeColorSlot]
    val widthStep: Int get() = widthSteps[activeWidthSlot]
    val activeWidth: Int get() = 16 + widthStep * 8
    val pageId: PageId? get() = (surface as? EditorSurface.Page)?.pageId
    val onPendingAddPage: Boolean get() = surface is EditorSurface.PendingAdd
    val continuationBackground: PageBackground
        get() = (pages.lastOrNull()?.page?.background ?: background).takeUnless { it is PageBackground.Asset }
            ?: PageBackground.Solid()
    val pageCount: Int get() = pages.size
    val pageIndex: Int? get() = pageId?.let { id -> pages.indexOfFirst { it.page.id == id }.takeIf { it >= 0 } }
}

sealed interface EditorUiEffect {
    data class ShowMessage(@StringRes val messageResId: Int) : EditorUiEffect
}

@HiltViewModel
class EditorViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val documents: DocumentRepository,
    private val settingsRepository: SettingsRepository,
    private val backgroundResources: BackgroundResourceRepository,
    private val clock: EpochClock,
) : ViewModel() {
    private val mutableState = MutableStateFlow(
        EditorUiState(documentName = savedState.get<String>(PENDING_TITLE_KEY) ?: NEW_DOCUMENT_TITLE),
    )
    val state: StateFlow<EditorUiState> = mutableState

    private val effectsChannel = Channel<EditorUiEffect>(Channel.BUFFERED)
    val effects = effectsChannel.receiveAsFlow()

    private val history = CommandHistory(HistoryLimits(maxCommands = 100, maxEstimatedBytes = 64L * 1024 * 1024))

    // 串行化所有产生 DocumentCommand 的提交类写入（笔迹/擦除/背景/撤销/重做/增删移页），
    // 保证命令顺序与撤销栈一致；selectPage、togglePageBookmark 是幂等的单行更新，刻意不持锁。
    private val writeMutex = Mutex()
    private val nextElementId = AtomicLong(clock.nowMillis() shl 16)
    private var observationJob: Job? = null
    private var pagesJob: Job? = null
    private var resourceJob: Job? = null
    private var colorSlotPersistJob: Job? = null
    private var toolStateRestored = false
    private var openedDocumentId: DocumentId? = null
    private var newDocumentFolder: FolderId? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                // 笔迹颜色槽位、候选缓存、笔宽档位只有编辑器自己会写入；设置流里的后续
                // 发射是写入回声，可能落后于用户刚做的修改，只在首次加载时采用一次。
                val restoreToolState = !toolStateRestored
                toolStateRestored = true
                mutableState.update { current ->
                    current.copy(
                        inputMode = settings.inputMode,
                        colorSlots = if (restoreToolState) settings.colorSlots else current.colorSlots,
                        activeColorSlot = if (restoreToolState) settings.activeColorSlot else current.activeColorSlot,
                        pickerCandidates = if (restoreToolState) settings.pickerCandidates else current.pickerCandidates,
                        widthSteps = if (restoreToolState) settings.widthSteps else current.widthSteps,
                        activeWidthSlot = if (restoreToolState) settings.activeWidthSlot else current.activeWidthSlot,
                        activeBrushId = settings.activeBrushId,
                        pressureSensitivity = settings.pressureSensitivity,
                        sideButtonAction = settings.sideButtonAction,
                        backBehavior = settings.backBehavior,
                        layout = if (restoreToolState && current.documentId == null && openedDocumentId == null) {
                            settings.defaultNoteLayout
                        } else current.layout,
                        pageSize = if (current.documentId == null) settings.defaultPageTemplate.size else current.pageSize,
                        background = if (current.documentId == null) settings.defaultBackground else current.background,
                    )
                }
            }
        }
    }

    fun openDocument(documentId: Long?, folderId: Long?) {
        if (openedDocumentId == null) newDocumentFolder = folderId?.let(::FolderId)
        val id = documentId ?: savedState.get<Long>("createdDocumentId") ?: return
        if (openedDocumentId?.value == id) return
        openedDocumentId = DocumentId(id)
        history.clear()
        updateHistoryState()
        observeDocument(DocumentId(id))
    }

    fun renameDocument(name: DisplayName) {
        viewModelScope.launch {
            writeMutex.withLock {
                val current = mutableState.value
                if (current.documentName == name.value) return@withLock
                val id = current.documentId ?: openedDocumentId
                if (id == null) {
                    savedState[PENDING_TITLE_KEY] = name.value
                    mutableState.update { it.copy(documentName = name.value) }
                } else {
                    val result = documents.renameDocument(id, name)
                    if (result is DomainResult.Failure) showWriteFailure(result.error)
                }
            }
        }
    }

    fun setLayout(layout: NoteLayout) {
        viewModelScope.launch {
            writeMutex.withLock {
                val current = mutableState.value
                if (layout != current.layout && current.documentId != null) {
                    val id = current.documentId
                    val result = documents.updateLayout(id, layout)
                    if (result is DomainResult.Failure) {
                        showWriteFailure(result.error)
                        return@withLock
                    }
                }
                if (layout != current.layout) {
                    if (current.onPendingAddPage) exitPendingAddPage()
                    mutableState.update { it.copy(layout = layout, canvasSession = it.canvasSession + 1) }
                }
                // 在空白画布上选择风格也要保存，无需先创建一份文档。
                val saved = settingsRepository.update { it.copy(defaultNoteLayout = layout) }
                if (saved is DomainResult.Failure) showWriteFailure(saved.error)
            }
        }
    }

    suspend fun findResource(id: ResourceId): StoredResource? =
        when (val result = backgroundResources.find(id)) {
            is DomainResult.Success -> result.value
            is DomainResult.Failure -> null
        }

    fun setTool(tool: EditorTool) {
        mutableState.update { it.copy(tool = tool) }
    }

    fun setEraserMode(mode: EraserMode) {
        mutableState.update { it.copy(eraserMode = mode) }
    }

    fun setEraserSize(size: Int) {
        mutableState.update { it.copy(eraserSize = size.coerceIn(MIN_ERASER_SIZE, MAX_ERASER_SIZE)) }
    }

    fun setZoom(percent: Int) {
        // 画布锁定后忽略一切缩放请求，保持当前贴合屏幕的状态。
        if (mutableState.value.zoomLocked) return
        mutableState.update { it.copy(zoomPercent = percent.coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)) }
    }

    fun setZoomLocked(locked: Boolean) {
        mutableState.update { it.copy(zoomLocked = locked) }
    }

    fun selectColorSlot(index: Int) {
        val colors = mutableState.value.colorSlots
        if (index !in colors.indices) return
        mutableState.update { it.copy(activeColorSlot = index) }
        updateSettings { it.copy(activeColorSlot = index) }
    }

    fun setColorSlotValue(argb: Int) {
        // 取色器的色板/光谱/Hex 只发出 RGB；改色时保留槽位当前的透明度。
        updateActiveColorSlot { existing -> (existing and 0xFF000000.toInt()) or (argb and 0x00FFFFFF) }
    }

    fun setColorSlotOpacity(percent: Int) {
        updateActiveColorSlot { existing -> existing.withOpacityPercent(percent) }
    }

    private fun updateActiveColorSlot(transform: (Int) -> Int) {
        val current = mutableState.value
        val slot = current.activeColorSlot
        if (slot !in current.colorSlots.indices) return
        val colors = current.colorSlots.toMutableList().apply { this[slot] = transform(current.colorSlots[slot]) }
        mutableState.update { it.copy(colorSlots = colors) }
        // 取色器拖动会连续触发，状态立即生效，持久化做防抖。
        colorSlotPersistJob?.cancel()
        colorSlotPersistJob = viewModelScope.launch {
            delay(COLOR_SLOT_PERSIST_DELAY_MILLIS)
            updateSettings { it.copy(colorSlots = colors) }
        }
    }

    fun addPickerCandidate(argb: Int) {
        val candidate = argb or 0xFF000000.toInt()
        val current = mutableState.value.pickerCandidates
        // 新颜色从队列末尾追加；已存在或已满员时不做任何变动。
        if (candidate in current || current.size >= AppSettings.PICKER_CANDIDATE_COUNT) return
        val updated = current + candidate
        mutableState.update { it.copy(pickerCandidates = updated) }
        updateSettings { it.copy(pickerCandidates = updated) }
    }

    fun removePickerCandidate(argb: Int) {
        val updated = mutableState.value.pickerCandidates - argb
        mutableState.update { it.copy(pickerCandidates = updated) }
        updateSettings { it.copy(pickerCandidates = updated) }
    }

    fun setWidthStep(step: Int) {
        val value = step.coerceIn(1, 100)
        val current = mutableState.value
        val slot = current.activeWidthSlot
        val widths = current.widthSteps.toMutableList().apply { this[slot] = value }
        mutableState.update { it.copy(widthSteps = widths) }
        updateSettings { it.copy(widthSteps = widths, activeWidthSlot = slot) }
    }

    fun selectWidthSlot(index: Int) {
        if (index !in mutableState.value.widthSteps.indices) return
        mutableState.update { it.copy(activeWidthSlot = index) }
        updateSettings { it.copy(activeWidthSlot = index) }
    }

    internal fun commitStrokes(ink: List<PageInk>, onCompleted: () -> Unit) {
        val snapshot = mutableState.value
        viewModelScope.launch {
            writeMutex.withLock {
                try {
                    val target = snapshot.pageId?.let { pageId ->
                        snapshot.documentId?.let { it to pageId }
                    } ?: ensureDocument() ?: return@withLock
                    val style = BrushStyle(
                        id = snapshot.activeBrushId,
                        argb = snapshot.activeColor,
                        width = snapshot.activeWidth,
                        pressureSensitivity = snapshot.pressureSensitivity,
                    )
                    // 真实页按落笔时的 ID 定位。尚未创建的纸面按索引在写事务中解析。
                    val writes = ink.map { it to nextElementId.incrementAndGet() }
                    fun command(pages: List<Page>): DocumentCommand.ReplaceElements {
                        val strokes = writes.map { (piece, id) ->
                            val pageId = piece.pageId ?: if (pages.isEmpty()) target.second else pages[piece.index].id
                            StrokeElement(ElementId(id), pageId, id, style, piece.samples)
                        }
                        return DocumentCommand.ReplaceElements(target.first, emptyList(), strokes)
                    }

                    val lastIndex = ink.filter { it.pageId == null }.maxOfOrNull { it.index } ?: 0
                    if (lastIndex > 0) {
                        val background = snapshot.continuationBackground
                        mutableState.update { it.copy(isSaving = true) }
                        when (val result = documents.applyWithPages(target.first, lastIndex, background, ::command)) {
                            is DomainResult.Success -> {
                                acceptCommand(result.value, recordHistory = true)
                                val lastId = result.value.added[ink.indexOfFirst { it.index == lastIndex }].pageId
                                val current = mutableState.value
                                if (current.canvasSession == snapshot.canvasSession && current.pageId == target.second) {
                                    switchToPage(EditorSurface.Page(lastId), jump = false)
                                    documents.updateLastActivePage(target.first, lastId)
                                }
                            }
                            is DomainResult.Failure -> {
                                mutableState.update { it.copy(isSaving = false) }
                                showWriteFailure(result.error)
                            }
                        }
                    } else {
                        commit(command(emptyList()), recordHistory = true)
                    }
                } finally {
                    onCompleted()
                }
            }
        }
    }

    fun eraseElements(ids: Set<ElementId>, onCompleted: () -> Unit = {}) {
        val snapshot = mutableState.value
        val documentId = snapshot.documentId
        val removed = snapshot.elements.filter { it.id in ids } + snapshot.pages
            .filter { it.page.id != snapshot.pageId }.flatMap { page -> page.elements.filter { it.id in ids } }
        viewModelScope.launch {
            try {
                writeMutex.withLock {
                    if (documentId == null || removed.isEmpty()) return@withLock
                    if (commit(DocumentCommand.ReplaceElements(documentId, removed, emptyList()), true)) {
                        discardDocumentIfCanvasIsEmpty(documentId)
                    }
                }
            } finally {
                onCompleted()
            }
        }
    }

    fun eraseByPixels(paths: Map<PageId, ErasePath>, onCompleted: () -> Unit) {
        viewModelScope.launch {
            try {
                writeMutex.withLock {
                    val snapshot = mutableState.value
                    val id = snapshot.documentId ?: return@withLock
                    val removed = mutableListOf<StrokeElement>()
                    val added = mutableListOf<StrokeElement>()
                    withContext(Dispatchers.Default) {
                        for ((pageId, path) in paths) {
                            val source = if (pageId == snapshot.pageId) snapshot.elements
                                else snapshot.pages.find { it.page.id == pageId }?.elements ?: continue
                            val eraser = PixelEraser(path, snapshot.pageSize)
                            for (element in source) {
                                if (element !is StrokeElement) continue
                                val result = try {
                                    eraser.apply(element)
                                } catch (_: IllegalArgumentException) {
                                    // 与画布相同，跳过无法重建的旧笔迹。
                                    continue
                                }
                                if (result === element) continue
                                removed += element
                                if (result != null) added += result.copy(id = ElementId(nextElementId.incrementAndGet()))
                            }
                        }
                    }
                    if (removed.isNotEmpty()) commit(DocumentCommand.ReplaceElements(id, removed, added), true)
                }
            } finally {
                onCompleted()
            }
        }
    }

    fun setBackground(background: PageBackground) {
        if (background !is PageBackground.Asset) {
            updateSettings { it.copy(defaultBackground = background) }
        }
        if (background == mutableState.value.background) return
        if (mutableState.value.documentId == null) {
            mutableState.update { it.copy(background = background) }
            return
        }
        // 背景替换只作用于手势发生时的页面。
        val snapshot = mutableState.value
        val documentId = snapshot.documentId ?: return
        val pageId = snapshot.pageId ?: return
        viewModelScope.launch {
            writeMutex.withLock {
                if (commit(
                    DocumentCommand.UpdateBackground(documentId, pageId, snapshot.background, background),
                    recordHistory = true,
                )) {
                    discardDocumentIfCanvasIsEmpty(documentId)
                }
            }
        }
    }

    fun importAsset(mimeType: String, input: ResourceInput) {
        val snapshot = mutableState.value
        if (snapshot.onPendingAddPage) return
        viewModelScope.launch {
            writeMutex.withLock {
                mutableState.update { it.copy(isSaving = true) }
                val resource = (backgroundResources.import(mimeType, input) as? DomainResult.Success)?.value
                val asset = resource?.let { inspectAsset(it, snapshot.pageSize) }
                if (resource == null || asset == null) {
                    mutableState.update { it.copy(isSaving = false) }
                    effectsChannel.send(EditorUiEffect.ShowMessage(R.string.editor_import_failed))
                    return@withLock
                }
                val (documentId, pageId) = if (snapshot.documentId != null && snapshot.pageId != null) {
                    snapshot.documentId to requireNotNull(snapshot.pageId)
                } else ensureDocument() ?: return@withLock
                when (asset) {
                    is ImportedAsset.Image -> {
                        val id = nextElementId.incrementAndGet()
                        val image = ImageElement(ElementId(id), pageId, id, resource.id, asset.bounds)
                        commit(DocumentCommand.ReplaceElements(documentId, emptyList(), listOf(image)), true)
                    }
                    is ImportedAsset.Pdf -> {
                        when (val result = documents.importPdf(documentId, pageId, resource.id, asset.pageCount)) {
                            is DomainResult.Success -> acceptCommand(result.value, recordHistory = true)
                            is DomainResult.Failure -> {
                                mutableState.update { it.copy(isSaving = false) }
                                showWriteFailure(result.error)
                            }
                        }
                    }
                }
            }
        }
    }

    internal fun editSelection(edit: SelectionEdit, completed: (Boolean) -> Unit) {
        viewModelScope.launch {
            val saved = writeMutex.withLock {
                val current = mutableState.value
                val documentId = current.documentId ?: return@withLock false
                val pageId = edit.before.first().pageId
                val content = if (current.pageId == pageId) current.elements
                    else current.pages.firstOrNull { it.page.id == pageId }?.elements ?: return@withLock false
                val byId = content.associateBy { it.id }
                if (edit.before.any { byId[it.id] != it }) return@withLock false
                val added = edit.after.map {
                    if (it is StrokeElement) it.copy(id = ElementId(nextElementId.incrementAndGet())) else it
                }
                commit(DocumentCommand.ReplaceElements(documentId, edit.before, added), true)
            }
            completed(saved)
        }
    }

    internal fun saveText(draft: TextDraft, value: String, completed: () -> Unit) {
        if (value.isBlank() || value == draft.original?.text) return completed()
        viewModelScope.launch {
            writeMutex.withLock {
                val target = ensureDocument() ?: return@withLock
                val id = nextElementId.incrementAndGet()
                val original = draft.original
                fun command(pageId: PageId): DocumentCommand.ReplaceElements {
                    val text = original?.copy(text = value) ?: TextElement(
                        ElementId(id), pageId, id, draft.origin, draft.width, draft.fontSize, draft.color, value,
                    )
                    return DocumentCommand.ReplaceElements(target.first, listOfNotNull(original), listOf(text))
                }
                if (draft.pageId == null && draft.index > 0) {
                    val result = documents.applyWithPages(target.first, draft.index, mutableState.value.continuationBackground) {
                        command(it[draft.index].id)
                    }
                    when (result) {
                        is DomainResult.Success -> {
                            acceptCommand(result.value, true)
                            val pageId = result.value.added.single().pageId
                            switchToPage(EditorSurface.Page(pageId), jump = false)
                            documents.updateLastActivePage(target.first, pageId)
                        }
                        is DomainResult.Failure -> showWriteFailure(result.error)
                    }
                } else commit(command(draft.pageId ?: target.second), true)
            }
            completed()
        }
    }

    fun undo() {
        viewModelScope.launch {
            writeMutex.withLock {
                val command = history.commandToUndo() ?: return@withLock
                if (commit(command, recordHistory = false)) {
                    history.confirmUndo()
                    // 保留目标页，才能在撤销唯一图片、文字或 PDF 后重做。
                    if (command !is DocumentCommand.ImportPdf &&
                        !(command is DocumentCommand.ReplaceElements && command.removed.any { it is ImageElement || it is TextElement })
                    ) discardDocumentIfCanvasIsEmpty(command.documentId)
                }
                updateHistoryState()
            }
        }
    }

    fun redo() {
        viewModelScope.launch {
            writeMutex.withLock {
                val command = history.commandToRedo() ?: return@withLock
                if (commit(command, recordHistory = false)) {
                    history.confirmRedo()
                    discardDocumentIfCanvasIsEmpty(command.documentId)
                }
                updateHistoryState()
            }
        }
    }

    fun toggleEraser() {
        mutableState.update { current ->
            current.copy(tool = if (current.tool == EditorTool.ERASER) EditorTool.PEN else EditorTool.ERASER)
        }
    }

    fun selectPage(pageId: PageId) {
        if (mutableState.value.layout == NoteLayout.INFINITE && mutableState.value.pageId == pageId) {
            mutableState.update { it.copy(canvasSession = it.canvasSession + 1) }
        } else {
            focusPage(pageId, jump = true)
        }
    }

    fun focusPage(pageId: PageId, jump: Boolean = false) {
        val current = mutableState.value
        if (current.surface == EditorSurface.Page(pageId)) return
        if (current.pages.none { it.page.id == pageId }) return
        switchToPage(EditorSurface.Page(pageId), jump)
        current.documentId?.let { documentId ->
            viewModelScope.launch { documents.updateLastActivePage(documentId, pageId) }
        }
    }

    // 待添加虚拟页仅在最后一页可进入；等待期间可先自定义新页背景。
    fun selectPendingAddPage() {
        val current = mutableState.value
        if (current.onPendingAddPage || current.layout == NoteLayout.INFINITE) return
        val blank = current.documentId == null && openedDocumentId == null
        val onLastPage = blank || current.pageIndex == current.pageCount - 1
        if (!onLastPage) return
        val inherited = current.background.takeUnless { it is PageBackground.Asset }
        mutableState.update {
            it.copy(
                surface = EditorSurface.PendingAdd,
                canvasSession = it.canvasSession + 1,
                pendingAddBackground = inherited ?: it.pendingAddBackground,
            )
        }
        if (inherited == null) {
            viewModelScope.launch {
                val fallback = settingsRepository.settings.first().defaultBackground
                mutableState.update { if (it.onPendingAddPage) it.copy(pendingAddBackground = fallback) else it }
            }
        }
    }

    // 离开待添加虚拟页即回到最后一页（虚拟页总是紧随最后一页存在）。
    fun exitPendingAddPage() {
        val current = mutableState.value
        if (!current.onPendingAddPage) return
        val lastPage = current.pages.lastOrNull()?.page?.id
        if (lastPage == null) {
            mutableState.update { it.copy(surface = null) }
        } else {
            switchToPage(EditorSurface.Page(lastPage))
        }
    }

    fun setPendingAddBackground(background: PageBackground) {
        mutableState.update { it.copy(pendingAddBackground = background) }
    }

    // 新页沿用当前页面尺寸；背景优先用调用方指定的样式（页面面板自定义），否则沿用当前纸面，
    // 图片/PDF 背景不复制到新页，回退到默认背景。
    fun addPage(background: PageBackground? = null) {
        viewModelScope.launch {
            writeMutex.withLock {
                // 建档会切回首页，先保留待添加页上选定的背景。显式加页始终在首页之后追加。
                val current = mutableState.value
                val target = ensureDocument() ?: return@withLock
                val effectiveBackground = background
                    ?: if (current.onPendingAddPage) {
                        current.pendingAddBackground
                    } else {
                        current.background.takeUnless { it is PageBackground.Asset }
                            ?: settingsRepository.settings.first().defaultBackground
                    }
                when (
                    val result =
                        documents.addPage(target.first, current.pageSize, effectiveBackground, clock.nowMillis())
                ) {
                    is DomainResult.Success -> {
                        switchToPage(EditorSurface.Page(result.value.id))
                        documents.updateLastActivePage(target.first, result.value.id)
                    }
                    is DomainResult.Failure -> showWriteFailure(result.error)
                }
            }
        }
    }

    fun deleteCurrentPage() {
        val pageId = mutableState.value.pageId ?: return
        deletePage(pageId)
    }

    fun deletePage(pageId: PageId) {
        viewModelScope.launch {
            writeMutex.withLock {
                val current = mutableState.value
                val documentId = current.documentId ?: return@withLock
                when (val result = documents.deletePage(documentId, pageId)) {
                    is DomainResult.Success -> {
                        // 页面删除不可撤销；历史中指向该页的笔迹命令一并清除，避免撤销撞上缺失页面。
                        history.dropCommandsForPage(pageId)
                        updateHistoryState()
                        discardDocumentIfCanvasIsEmpty(documentId)
                    }
                    is DomainResult.Failure -> showWriteFailure(result.error)
                }
            }
        }
    }

    fun togglePageBookmark(pageId: PageId) {
        viewModelScope.launch {
            val current = mutableState.value
            val documentId = current.documentId ?: return@launch
            val target = current.pages.firstOrNull { it.page.id == pageId } ?: return@launch
            documents.setPageBookmarked(documentId, pageId, !target.page.bookmarked)
        }
    }

    fun movePageTo(pageId: PageId, toIndex: Int) {
        viewModelScope.launch {
            writeMutex.withLock {
                val documentId = mutableState.value.documentId ?: return@withLock
                // 越界移动由界面禁用，这里对失败静默处理即可。
                documents.movePage(documentId, pageId, toIndex)
            }
        }
    }

    private suspend fun ensureDocument(): Pair<DocumentId, PageId>? {
        val current = mutableState.value
        // 待添加虚拟页不代表文档缺失：写目标回落到最后一页，不触发重复建档。
        val activePageId = when (val currentSurface = current.surface) {
            is EditorSurface.Page -> currentSurface.pageId
            EditorSurface.PendingAdd -> current.pages.lastOrNull()?.page?.id
            null -> null
        }
        if (current.documentId != null && activePageId != null) {
            return current.documentId to activePageId
        }

        mutableState.update { it.copy(isSaving = true) }
        // 默认文档名是落库数据：创建后不再随界面语言变化，因此不用字符串资源。
        val title = savedState.get<String>(PENDING_TITLE_KEY)
            ?: "手写笔记 ${NAME_FORMAT.format(Instant.ofEpochMilli(clock.nowMillis()))}"
        val name = when (val result = DisplayName.create(title)) {
            is NameResult.Valid -> result.name
            is NameResult.Invalid -> error("Generated document name is invalid: ${result.problem}")
        }
        val created = documents.createDocument(
            name, current.pageSize, current.background, clock.nowMillis(), current.layout, newDocumentFolder,
        )
        when (created) {
            is DomainResult.Success -> {
                val document = documents.observeDocument(created.value).filterNotNull().first()
                openedDocumentId = created.value
                savedState["createdDocumentId"] = created.value.value
                savedState.remove<String>(PENDING_TITLE_KEY)
                mutableState.update {
                    it.copy(
                        documentId = created.value,
                        documentName = document.name.value,
                        isSaving = false,
                    )
                }
                observeDocument(created.value)
                switchToPage(EditorSurface.Page(document.lastActivePageId))
                return created.value to document.lastActivePageId
            }
            is DomainResult.Failure -> {
                showWriteFailure(created.error)
                mutableState.update { it.copy(isSaving = false) }
                return null
            }
        }
    }

    private fun observeDocument(documentId: DocumentId) {
        observationJob?.cancel()
        observationJob = viewModelScope.launch {
            var firstOpen = true
            documents.observeDocument(documentId).filterNotNull().collect { document ->
                mutableState.update {
                    it.copy(
                        documentId = document.id,
                        documentName = document.name.value,
                        layout = if (it.documentId == null) document.layout else it.layout,
                    )
                }
                // 只有尚未确定展示面时才跟随持久化的最后活跃页；切换页面后的文档回声不再抢占。
                if (mutableState.value.surface == null) {
                    switchToPage(EditorSurface.Page(document.lastActivePageId))
                }
                if (firstOpen) {
                    firstOpen = false
                    newDocumentFolder = document.folderId
                    val saved = settingsRepository.update { it.copy(lastOpenedDocumentId = document.id) }
                    if (saved is DomainResult.Failure) showWriteFailure(saved.error)
                }
            }
        }
        pagesJob?.cancel()
        pagesJob = viewModelScope.launch {
            documents.observePageContents(documentId).collect { pages ->
                val previousIds = mutableState.value.pages.map(PageContent::page).map(Page::id)
                mutableState.update { current ->
                    val oldIndex = previousIds.indexOf(current.pageId)
                    val newIndex = pages.indexOfFirst { it.page.id == current.pageId }
                    val moved = current.layout == NoteLayout.INFINITE &&
                        oldIndex >= 0 && newIndex >= 0 && oldIndex != newIndex
                    current.copy(pages = pages, canvasSession = if (moved) current.canvasSession + 1 else current.canvasSession)
                }
                val activeId = mutableState.value.pageId ?: return@collect
                if (activeId in previousIds && pages.isNotEmpty() && pages.none { it.page.id == activeId }) {
                    // 展示页在会话外被删除：回退到原位置最近的相邻页并持久化。
                    val fallback = pages[previousIds.indexOf(activeId).coerceAtMost(pages.size - 1)].page.id
                    switchToPage(EditorSurface.Page(fallback))
                    documents.updateLastActivePage(documentId, fallback)
                }
            }
        }
    }

    private var observedPageId: PageId? = null
    private var pageJob: Job? = null

    private fun switchToPage(surface: EditorSurface, jump: Boolean = true) {
        // 翻页过渡的第一帧就要呈现目标页的完整内容：优先用已观察到的页面列表同步填充，
        // 避免清空元素后等待内容流，新页面先空白再闪现笔迹；页面内容流随后校准。
        // 填充的是目标页自己的内容，不会让上一页的笔迹闪现在新页面上。
        // 待添加虚拟页没有落库内容：保持空元素并沿用当前背景，等待期间可自定义。
        // 临时会话物化（null → Page）与打开文档的首个展示面都不算切面：画布会话状态
        // 保持不变，正在提交的第一笔才不会在物化瞬间从画面上消失又重现。
        val advancingSession = jump && mutableState.value.surface != null
        val pageId = (surface as? EditorSurface.Page)?.pageId
        val seeded = pageId?.let { id -> mutableState.value.pages.firstOrNull { it.page.id == id } }
        mutableState.update {
            it.copy(
                surface = surface,
                canvasSession = if (advancingSession) it.canvasSession + 1 else it.canvasSession,
                elements = seeded?.elements ?: emptyList(),
                background = seeded?.page?.background ?: it.background,
                pageSize = seeded?.page?.size ?: it.pageSize,
                isSaving = false,
            )
        }
        if (pageId == null || observedPageId == pageId) return
        observedPageId = pageId
        pageJob?.cancel()
        pageJob = viewModelScope.launch {
            documents.observePage(pageId).filterNotNull().collect { content ->
                mutableState.update {
                    it.copy(
                        pageSize = content.page.size,
                        background = content.page.background,
                        elements = content.elements,
                        isSaving = false,
                    )
                }
                resolveBackgroundResource(content.page.background)
            }
        }
    }

    private fun resolveBackgroundResource(background: PageBackground) {
        val asset = background as? PageBackground.Asset
        if (asset == null) {
            resourceJob?.cancel()
            mutableState.update { it.copy(backgroundResource = null) }
            return
        }
        if (mutableState.value.backgroundResource?.id == asset.resourceId) return
        resourceJob?.cancel()
        resourceJob = viewModelScope.launch {
            when (val resource = backgroundResources.find(asset.resourceId)) {
                is DomainResult.Success -> {
                    if ((mutableState.value.background as? PageBackground.Asset)?.resourceId == asset.resourceId) {
                        mutableState.update { it.copy(backgroundResource = resource.value) }
                    }
                }
                is DomainResult.Failure -> effectsChannel.send(EditorUiEffect.ShowMessage(R.string.editor_background_file_missing))
            }
        }
    }

    private suspend fun discardDocumentIfCanvasIsEmpty(documentId: DocumentId) {
        when (val discarded = documents.discardBlankDocument(documentId)) {
            is DomainResult.Success -> {
                if (!discarded.value) return
                observationJob?.cancel()
                pagesJob?.cancel()
                pageJob?.cancel()
                resourceJob?.cancel()
                openedDocumentId = null
                savedState.remove<Long>("createdDocumentId")
                observedPageId = null
                history.clear()
                mutableState.update { current ->
                    if (current.documentId == documentId) {
                        current.copy(
                            documentId = null,
                            surface = null,
                            canvasSession = current.canvasSession + 1,
                            pages = emptyList(),
                            documentName = NEW_DOCUMENT_TITLE,
                            elements = emptyList(),
                            backgroundResource = null,
                            canUndo = false,
                            canRedo = false,
                            isSaving = false,
                        )
                    } else {
                        current
                    }
                }
            }
            is DomainResult.Failure -> effectsChannel.send(EditorUiEffect.ShowMessage(R.string.editor_discard_blank_document_failed))
        }
    }

    private suspend fun commit(command: DocumentCommand, recordHistory: Boolean): Boolean {
        mutableState.update { it.copy(isSaving = true) }
        return when (val result = documents.apply(command)) {
            is DomainResult.Success -> {
                acceptCommand(command, recordHistory)
                true
            }
            is DomainResult.Failure -> {
                mutableState.update { it.copy(isSaving = false) }
                showWriteFailure(result.error)
                false
            }
        }
    }

    private fun acceptCommand(command: DocumentCommand, recordHistory: Boolean) {
        if (recordHistory) history.recordCommitted(command)
        updateHistoryState()
        mutableState.update { current ->
            when (command) {
                is DocumentCommand.ReplaceElements -> {
                    val removed = (command.removed + command.added).mapTo(hashSetOf(), PageElement::id)
                    val added = command.added.groupBy(PageElement::pageId)
                    fun replace(id: PageId?, elements: List<PageElement>): List<PageElement> {
                        if (id !in command.pageIds) return elements
                        return (elements.filterNot { it.id in removed } + added[id].orEmpty())
                            .sortedBy(PageElement::orderKey)
                    }
                    current.copy(
                        elements = replace(current.pageId, current.elements),
                        pages = current.pages.map {
                            if (it.page.id in command.pageIds) it.copy(elements = replace(it.page.id, it.elements)) else it
                        },
                        isSaving = false,
                    )
                }
                is DocumentCommand.ImportPdf -> current.copy(
                    background = if (command.pageId == current.pageId) command.background else current.background,
                    isSaving = false,
                )
                is DocumentCommand.UpdateBackground -> current.copy(
                    background = if (command.pageId == current.pageId) command.after else current.background,
                    isSaving = false,
                )
            }
        }
    }

    private fun updateHistoryState() {
        mutableState.update { it.copy(canUndo = history.canUndo, canRedo = history.canRedo) }
    }

    private fun updateSettings(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { settingsRepository.update(transform) }
    }

    private suspend fun showWriteFailure(failure: DomainFailure) {
        val messageResId = when (failure) {
            DomainFailure.StorageFull -> R.string.editor_failure_storage_full
            DomainFailure.DocumentNotFound, DomainFailure.PageNotFound -> R.string.editor_failure_document_missing
            DomainFailure.LastPageRemaining -> R.string.editor_failure_last_page_remaining
            else -> R.string.editor_failure_save_failed
        }
        effectsChannel.send(EditorUiEffect.ShowMessage(messageResId))
    }

    private companion object {
        const val COLOR_SLOT_PERSIST_DELAY_MILLIS = 300L
        val NAME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
            .withZone(ZoneId.systemDefault())

    }
}
