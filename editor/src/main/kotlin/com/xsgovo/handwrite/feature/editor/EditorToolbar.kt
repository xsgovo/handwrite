package com.xsgovo.handwrite.feature.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.displayCutoutPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PatternType
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

private const val MENU_EXIT_ANIMATION_MILLIS = 300L

// 背景二级菜单的底色色板；透明底以棋盘格呈现，样式（横线/方格）可叠加在任意底色上。
// 色板名称保存为字符串资源 ID，展示时再按当前语言解析。
internal val backgroundSwatchChoices = listOf(
    R.string.editor_background_transparent to PageBackground.TRANSPARENT,
    R.string.editor_background_white to PageBackground.WHITE,
    R.string.editor_background_gray to PageBackground.GRAY,
    R.string.editor_background_cream to PageBackground.CREAM,
    R.string.editor_background_pink to PageBackground.PINK,
    R.string.editor_background_teal to PageBackground.TEAL,
    R.string.editor_background_black to PageBackground.BLACK,
)

// 颜色与样式相互独立：无样式时是纯色/透明底，叠加样式时底色成为 pattern 的底色。
internal fun backgroundWithStyle(colorArgb: Int, style: PatternType?): PageBackground = when (style) {
    null -> if (colorArgb == PageBackground.TRANSPARENT) PageBackground.Transparent else PageBackground.Solid(colorArgb)
    else -> PageBackground.Pattern(style, colorArgb)
}

internal fun brushWidthIconSizeDp(widthStep: Int): Float =
    4f + (widthStep.coerceIn(1, 100) - 1) * (20f / 99f)

@Composable
fun EditorToolbar(
    state: EditorUiState,
    containerColor: Color,
    renaming: Boolean,
    onRename: () -> Unit,
    onFinishRename: (DisplayName?) -> Unit,
    fullScreen: Boolean,
    onToggleFullScreen: () -> Unit,
    temporaryEraserActive: Boolean,
    onLibrary: () -> Unit,
    onSettings: () -> Unit,
    onExport: () -> Unit,
    onShare: () -> Unit,
    isSharing: Boolean,
    blankTail: Boolean,
    onTool: (EditorTool) -> Unit,
    onEraserMode: (EraserMode) -> Unit,
    onEraserSize: (Int) -> Unit,
    onColorSlot: (Int) -> Unit,
    onColorChange: (Int) -> Unit,
    onOpacityChange: (Int) -> Unit,
    onCandidateAdd: (Int) -> Unit,
    onCandidateDelete: (Int) -> Unit,
    onWidthSlot: (Int) -> Unit,
    onWidth: (Int) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onOpenPages: () -> Unit,
    onAddPage: () -> Unit,
    onDeletePage: () -> Unit,
    onZoomLock: (Boolean) -> Unit,
    onLayout: (NoteLayout) -> Unit,
    onBackground: (PageBackground) -> Unit,
    onInsertImage: () -> Unit,
    onImportPdf: () -> Unit,
) {
    var widthPanelExpanded by remember { mutableStateOf(false) }
    var pendingWidthStep by remember { mutableFloatStateOf(state.widthStep.toFloat()) }
    val pickerOpenState = remember { mutableStateOf(false) }
    var eraserMenuExpanded by remember { mutableStateOf(false) }
    var pendingEraserSize by remember { mutableFloatStateOf(state.eraserSize.toFloat()) }
    LaunchedEffect(eraserMenuExpanded) {
        if (eraserMenuExpanded) pendingEraserSize = state.eraserSize.toFloat()
    }

    val selectedTool = if (temporaryEraserActive) EditorTool.ERASER else state.tool
    val dividerColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)

    val primaryTools: @Composable () -> Unit = {
        ToolButton(
            tool = EditorTool.POINTER,
            selectedTool = selectedTool,
            onTool = onTool,
            icon = HandwriteIcons.Pointer,
            description = stringResource(R.string.editor_tool_pointer),
        )
        ToolButton(
            tool = EditorTool.PEN,
            selectedTool = selectedTool,
            onTool = onTool,
            icon = HandwriteIcons.Pen,
            description = stringResource(R.string.editor_tool_pen),
        )
        val eraserIcon = if (state.eraserMode == EraserMode.PIXEL) {
            HandwriteIcons.EraserPixel
        } else {
            HandwriteIcons.EraserStroke
        }
        Box {
            ToolButton(
                tool = EditorTool.ERASER,
                selectedTool = selectedTool,
                onTool = { if (selectedTool == EditorTool.ERASER) eraserMenuExpanded = true else onTool(EditorTool.ERASER) },
                icon = eraserIcon,
                description = stringResource(R.string.editor_tool_eraser),
                hasSubMenu = true,
            )
            EraserDropdownMenu(
                expanded = eraserMenuExpanded,
                eraserMode = state.eraserMode,
                eraserSize = pendingEraserSize,
                onSelectMode = { mode ->
                    onTool(EditorTool.ERASER)
                    onEraserMode(mode)
                },
                onPendingSizeChange = { pendingEraserSize = it },
                onCommitSize = onEraserSize,
                onDismiss = { eraserMenuExpanded = false },
            )
        }
        ToolButton(
            tool = EditorTool.LASSO,
            selectedTool = selectedTool,
            onTool = onTool,
            icon = HandwriteIcons.Lasso,
            description = stringResource(R.string.editor_tool_lasso),
        )
        state.colorSlots.forEachIndexed { index, argb ->
            ColorSlotButton(
                index = index,
                argb = argb,
                candidates = state.pickerCandidates,
                isActive = index == state.activeColorSlot,
                pickerOpen = pickerOpenState,
                onSelectSlot = onColorSlot,
                onColorChange = onColorChange,
                onOpacityChange = onOpacityChange,
                onCandidateAdd = onCandidateAdd,
                onCandidateDelete = onCandidateDelete,
            )
        }
        Box {
            BrushWidthButton(if (widthPanelExpanded) pendingWidthStep.roundToInt() else state.widthStep) {
                pendingWidthStep = state.widthStep.toFloat()
                widthPanelExpanded = true
            }
            BrushWidthDropdownMenu(
                expanded = widthPanelExpanded,
                widthStep = pendingWidthStep,
                widthSteps = state.widthSteps,
                activeWidthSlot = state.activeWidthSlot,
                onWidthSlot = { index ->
                    pendingWidthStep = state.widthSteps[index].toFloat()
                    onWidthSlot(index)
                },
                activeColorArgb = state.activeColor,
                onPendingWidthChange = { pendingWidthStep = it },
                onCommitWidth = onWidth,
                onDismiss = { widthPanelExpanded = false },
            )
        }
        CuteFlatIconButton(
            onClick = { onZoomLock(!state.zoomLocked) },
            selected = state.zoomLocked,
            icon = if (state.zoomLocked) HandwriteIcons.Lock else HandwriteIcons.LockOpen,
            contentDescription = stringResource(R.string.editor_zoom_lock),
        )
    }

    Surface(
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.fillMaxWidth().statusBarsPadding().displayCutoutPadding()) {
            if (!fullScreen) {
                NoteToolbar(
                    state = state,
                    renaming = renaming,
                    onRename = onRename,
                    onFinishRename = onFinishRename,
                    blankTail = blankTail,
                    onLibrary = onLibrary,
                    onOpenPages = onOpenPages,
                    onAddPage = onAddPage,
                    onEnterFullScreen = onToggleFullScreen,
                    onLayout = onLayout,
                    onImportPdf = onImportPdf,
                    onExport = onExport,
                    onSettings = onSettings,
                )
                HorizontalDivider(color = dividerColor)
            }
            Row(
                modifier = Modifier.fillMaxWidth().height(52.dp).clearTitleFocusOnPress(renaming).padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    modifier = Modifier.weight(1f).horizontalScroll(rememberScrollState()),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    primaryTools()
                }
                Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(26.dp).background(dividerColor))
                CuteFlatIconButton(
                    onClick = onUndo,
                    enabled = state.canUndo,
                    icon = HandwriteIcons.Undo,
                    contentDescription = stringResource(R.string.editor_undo),
                )
                CuteFlatIconButton(
                    onClick = onRedo,
                    enabled = state.canRedo,
                    icon = HandwriteIcons.Redo,
                    contentDescription = stringResource(R.string.editor_redo),
                )
                if (fullScreen) {
                    CuteFlatIconButton(
                        onClick = onToggleFullScreen,
                        icon = HandwriteIcons.ExitFullScreen,
                        contentDescription = stringResource(R.string.editor_exit_full_screen),
                    )
                }
                PageOptions(
                    state = state,
                    blankTail = blankTail,
                    isSharing = isSharing,
                    onBackground = onBackground,
                    onInsertImage = onInsertImage,
                    onShare = onShare,
                    onDeletePage = onDeletePage,
                )
            }
            HorizontalDivider(color = dividerColor)
        }
    }
}

@Composable
private fun NoteToolbar(
    state: EditorUiState,
    renaming: Boolean,
    onRename: () -> Unit,
    onFinishRename: (DisplayName?) -> Unit,
    blankTail: Boolean,
    onLibrary: () -> Unit,
    onOpenPages: () -> Unit,
    onAddPage: () -> Unit,
    onEnterFullScreen: () -> Unit,
    onLayout: (NoteLayout) -> Unit,
    onImportPdf: () -> Unit,
    onExport: () -> Unit,
    onSettings: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var layoutPanelOpen by remember { mutableStateOf(false) }

    Row(
        modifier = Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (renaming) {
            NoteTitleEditor(state.documentName, onFinishRename)
            return@Row
        }
        CuteFlatIconButton(
            onClick = onLibrary,
            icon = HandwriteIcons.ArrowBack,
            contentDescription = stringResource(R.string.editor_tool_library),
        )
        Box(Modifier.weight(1f)) {
            Text(
                text = state.documentName,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(role = Role.Button, onClickLabel = stringResource(R.string.editor_rename), onClick = onRename)
                    .padding(horizontal = 6.dp, vertical = 8.dp),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        CuteFlatIconButton(
            onClick = onOpenPages,
            icon = HandwriteIcons.PageManager,
            contentDescription = stringResource(R.string.editor_tool_page_manager),
        )
        CuteFlatIconButton(
            onClick = onAddPage,
            icon = HandwriteIcons.Add,
            contentDescription = stringResource(R.string.editor_add_page),
        )
        CuteFlatIconButton(
            onClick = onEnterFullScreen,
            icon = HandwriteIcons.FullScreen,
            contentDescription = stringResource(R.string.editor_enter_full_screen),
        )
        Box {
            CuteFlatIconButton(
                onClick = { menuExpanded = true },
                icon = HandwriteIcons.MoreVert,
                contentDescription = stringResource(R.string.editor_note_options),
            )
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = {
                    menuExpanded = false
                    layoutPanelOpen = false
                },
                shape = RoundedCornerShape(22.dp),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
            ) {
                if (layoutPanelOpen) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CuteFlatIconButton(
                            onClick = { layoutPanelOpen = false },
                            icon = HandwriteIcons.ArrowBack,
                            contentDescription = stringResource(R.string.editor_note_options),
                        )
                        Text(stringResource(R.string.editor_note_layout), style = MaterialTheme.typography.titleMedium)
                    }
                    NoteLayout.entries.forEach { layout ->
                        val label = when (layout) {
                            NoteLayout.HORIZONTAL -> R.string.editor_layout_horizontal
                            NoteLayout.VERTICAL -> R.string.editor_layout_vertical
                            NoteLayout.INFINITE -> R.string.editor_layout_infinite
                        }
                        CheckableMenuItem(stringResource(label), state.layout == layout) {
                            menuExpanded = false
                            layoutPanelOpen = false
                            onLayout(layout)
                        }
                    }
                } else {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_note_layout)) },
                        leadingIcon = { HandwriteIcon(HandwriteIcons.NoteDocument, contentDescription = null) },
                        onClick = { layoutPanelOpen = true },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_import_pdf)) },
                        leadingIcon = { HandwriteIcon(HandwriteIcons.NoteDocument, contentDescription = null) },
                        enabled = !blankTail && !state.onPendingAddPage,
                        onClick = { menuExpanded = false; onImportPdf() },
                    )
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_export_document)) },
                        leadingIcon = { HandwriteIcon(HandwriteIcons.Download, contentDescription = null) },
                        enabled = state.documentId != null,
                        onClick = { menuExpanded = false; onExport() },
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.editor_settings)) },
                        leadingIcon = { HandwriteIcon(HandwriteIcons.Settings, contentDescription = null) },
                        onClick = { menuExpanded = false; onSettings() },
                    )
                }
            }
        }
    }
}

@Composable
private fun PageOptions(
    state: EditorUiState,
    blankTail: Boolean,
    isSharing: Boolean,
    onBackground: (PageBackground) -> Unit,
    onInsertImage: () -> Unit,
    onShare: () -> Unit,
    onDeletePage: () -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    var backgroundPanelOpen by remember { mutableStateOf(false) }
    val currentPageAvailable = !blankTail && !state.onPendingAddPage

    Box {
        CuteFlatIconButton(
            onClick = { menuExpanded = true },
            icon = HandwriteIcons.PageOptions,
            contentDescription = stringResource(R.string.editor_canvas_options),
        )
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = {
                menuExpanded = false
                backgroundPanelOpen = false
            },
            shape = RoundedCornerShape(22.dp),
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        ) {
            if (backgroundPanelOpen) {
                BackgroundMenuPanel(
                    background = if (state.onPendingAddPage) state.pendingAddBackground else state.background,
                    onSelect = {
                        menuExpanded = false
                        backgroundPanelOpen = false
                        onBackground(it)
                    },
                    onBack = { backgroundPanelOpen = false },
                )
            } else {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.editor_background)) },
                    leadingIcon = { HandwriteIcon(HandwriteIcons.Background, contentDescription = null) },
                    enabled = !blankTail,
                    onClick = { backgroundPanelOpen = true },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.editor_insert_image)) },
                    leadingIcon = { HandwriteIcon(HandwriteIcons.AddImage, contentDescription = null) },
                    enabled = currentPageAvailable,
                    onClick = { menuExpanded = false; onInsertImage() },
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.editor_share_current_page_image)) },
                    leadingIcon = {
                        if (isSharing) {
                            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            HandwriteIcon(HandwriteIcons.Share, contentDescription = null)
                        }
                    },
                    enabled = currentPageAvailable && canStartShare(state.isSaving, isSharing),
                    onClick = {
                        menuExpanded = false
                        onShare()
                    },
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.editor_delete_current_page)) },
                    leadingIcon = { HandwriteIcon(HandwriteIcons.DeletePage, contentDescription = null) },
                    enabled = currentPageAvailable && state.pageCount > 1,
                    onClick = { menuExpanded = false; onDeletePage() },
                )
            }
        }
    }
}

@Composable
private fun ColorSlotButton(
    index: Int,
    argb: Int,
    candidates: List<Int>,
    isActive: Boolean,
    pickerOpen: MutableState<Boolean>,
    onSelectSlot: (Int) -> Unit,
    onColorChange: (Int) -> Unit,
    onOpacityChange: (Int) -> Unit,
    onCandidateAdd: (Int) -> Unit,
    onCandidateDelete: (Int) -> Unit,
) {
    // 菜单关闭时先留在组合中让 DropdownMenu 播完退场动画，再延迟卸载。
    val menuMounted = remember { mutableStateOf(false) }
    LaunchedEffect(pickerOpen.value) {
        if (pickerOpen.value) {
            menuMounted.value = true
        } else if (menuMounted.value) {
            delay(MENU_EXIT_ANIMATION_MILLIS)
            menuMounted.value = false
        }
    }
    Box {
        ColorSwatch(Color(argb), selected = isActive) {
            if (isActive) {
                pickerOpen.value = true
            } else {
                onSelectSlot(index)
            }
        }
        if (isActive && menuMounted.value) {
            ColorPickerMenu(
                expanded = pickerOpen.value,
                activeColor = argb,
                candidates = candidates,
                onColorChanged = onColorChange,
                onOpacityChanged = onOpacityChange,
                onCandidateAdd = onCandidateAdd,
                onCandidateDelete = onCandidateDelete,
                onDismiss = { pickerOpen.value = false },
            )
        }
    }
}

@Composable
private fun BrushWidthButton(step: Int, onClick: () -> Unit) {
    val description = stringResource(R.string.editor_brush_width_content_description, step)
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(RoundedCornerShape(14.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier.width(26.dp).height((brushWidthIconSizeDp(step) / 2).dp)
                .background(MaterialTheme.colorScheme.onSurfaceVariant, CircleShape),
        )
    }
}

@Composable
private fun ToolButton(
    tool: EditorTool,
    selectedTool: EditorTool,
    onTool: (EditorTool) -> Unit,
    icon: ImageVector,
    description: String,
    hasSubMenu: Boolean = false,
) {
    CuteFlatIconButton(
        onClick = { onTool(tool) },
        icon = icon,
        contentDescription = description,
        selected = tool == selectedTool,
        hasSubMenu = hasSubMenu,
    )
}

@Composable
private fun ColorSwatch(color: Color, selected: Boolean, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(44.dp)
            .clip(CircleShape)
            .then(
                if (selected) {
                    Modifier.background(MaterialTheme.colorScheme.secondaryContainer, CircleShape)
                } else {
                    Modifier
                },
            )
            .clickable(role = Role.Button, onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(CircleShape)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.outlineVariant
                    },
                    shape = CircleShape,
                )
                // 半透明槽位垫棋盘格让透明度可被感知；不透明颜色完全覆盖棋盘格，观感不变。
                .checkerboardBackdrop()
                .background(color, CircleShape),
        )
    }
}

// 背景二级菜单：顶部色板行选底色，下方样式项与底色自由组合。
@Composable
internal fun BackgroundMenuPanel(
    background: PageBackground,
    onSelect: (PageBackground) -> Unit,
    onBack: () -> Unit,
) {
    val currentColor = when (background) {
        is PageBackground.Solid -> background.argb
        is PageBackground.Pattern -> background.baseArgb
        PageBackground.Transparent -> PageBackground.TRANSPARENT
        is PageBackground.Asset -> PageBackground.WHITE
    }
    val currentStyle = (background as? PageBackground.Pattern)?.type
    // 不固定面板宽度：宽度由色板行内容决定，色块数量变化时不再被截断。
    Column(Modifier.padding(vertical = 6.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CuteFlatIconButton(
                onClick = onBack,
                icon = HandwriteIcons.ArrowBack,
                contentDescription = stringResource(R.string.editor_back_to_background_options),
            )
            Text(stringResource(R.string.editor_background), style = MaterialTheme.typography.titleMedium)
        }
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 16.dp),
        ) {
            backgroundSwatchChoices.forEach { (labelRes, argb) ->
                BackgroundSwatch(
                    labelRes = labelRes,
                    argb = argb,
                    selected = currentColor == argb,
                    onClick = { onSelect(backgroundWithStyle(argb, currentStyle)) },
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        HorizontalDivider()
        CheckableMenuItem(stringResource(R.string.editor_background_style_none), currentStyle == null) {
            onSelect(backgroundWithStyle(currentColor, null))
        }
        CheckableMenuItem(stringResource(R.string.editor_background_style_lined), currentStyle == PatternType.LINED) {
            onSelect(backgroundWithStyle(currentColor, PatternType.LINED))
        }
        CheckableMenuItem(stringResource(R.string.editor_background_style_grid), currentStyle == PatternType.GRID) {
            onSelect(backgroundWithStyle(currentColor, PatternType.GRID))
        }
    }
}

@Composable
private fun CheckableMenuItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label) },
        trailingIcon = {
            if (selected) {
                HandwriteIcon(
                    HandwriteIcons.Check,
                    contentDescription = stringResource(R.string.editor_selected),
                    size = 18.dp,
                )
            }
        },
        onClick = onClick,
    )
}

// 底色色块：透明底垫棋盘格；选中时主色描边加对勾。
@Composable
private fun BackgroundSwatch(labelRes: Int, argb: Int, selected: Boolean, onClick: () -> Unit) {
    val label = stringResource(labelRes)
    val swatchDescription = stringResource(R.string.editor_background_swatch_content_description, label)
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .then(if (argb == PageBackground.TRANSPARENT) Modifier.checkerboardBackdrop() else Modifier)
            .background(Color(argb))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = RoundedCornerShape(10.dp),
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = swatchDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            HandwriteIcon(
                HandwriteIcons.Check,
                contentDescription = null,
                size = 18.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}
