package com.xsgovo.handwrite.feature.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.PatternType
import com.xsgovo.handwrite.core.model.StrokeElement
import com.xsgovo.handwrite.core.rendering.InkDocumentRenderer

// 页面管理面板：从右侧滑出的页面缩略图列表，支持切换、添加、删除、书签与长按菜单。
@Composable
internal fun PagePanel(
    findResource: ResourceLookup,
    visible: Boolean,
    pages: List<PageContent>,
    currentPageId: PageId?,
    addPageSize: LogicalSize,
    currentBackground: PageBackground,
    onSelectPage: (PageId) -> Unit,
    onAddPage: (PageBackground?) -> Unit,
    onDeletePage: (PageId) -> Unit,
    onToggleBookmark: (PageId) -> Unit,
    onMovePage: (PageId, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val sheetWidth = (maxWidth * PANEL_WIDTH_FRACTION).coerceIn(248.dp, 340.dp)
        AnimatedVisibility(visible = visible, enter = fadeIn(), exit = fadeOut()) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = SCRIM_ALPHA))
                    .pointerInput(Unit) { detectTapGestures { onDismiss() } },
            )
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.CenterEnd),
            enter = slideInHorizontally { it },
            exit = slideOutHorizontally { it },
        ) {
            PagePanelSheet(
                findResource = findResource,
                sheetWidth = sheetWidth,
                pages = pages,
                currentPageId = currentPageId,
                addPageSize = addPageSize,
                currentBackground = currentBackground,
                onSelectPage = onSelectPage,
                onAddPage = onAddPage,
                onDeletePage = onDeletePage,
                onToggleBookmark = onToggleBookmark,
                onMovePage = onMovePage,
                onDismiss = onDismiss,
            )
        }
    }
}

@Composable
private fun PagePanelSheet(
    findResource: ResourceLookup,
    sheetWidth: androidx.compose.ui.unit.Dp,
    pages: List<PageContent>,
    currentPageId: PageId?,
    addPageSize: LogicalSize,
    currentBackground: PageBackground,
    onSelectPage: (PageId) -> Unit,
    onAddPage: (PageBackground?) -> Unit,
    onDeletePage: (PageId) -> Unit,
    onToggleBookmark: (PageId) -> Unit,
    onMovePage: (PageId, Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(TAB_PAGES) }
    val listState = rememberLazyListState()
    // 只在展开时定位当前页，后续移动或删除页面时保留滚动位置。
    LaunchedEffect(Unit) {
        val index = pages.indexOfFirst { it.page.id == currentPageId }
        if (selectedTab == TAB_PAGES && index > 0) listState.scrollToItem(index)
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shadowElevation = 0.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        shape = RoundedCornerShape(topStart = 24.dp, bottomStart = 24.dp),
        modifier = Modifier
            .fillMaxHeight()
            .width(sheetWidth)
            // 面板从状态栏之下开始：顶部圆角不被通知栏压住，底部留出导航栏空间。
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 10.dp, top = 8.dp, bottom = 2.dp),
            ) {
                Text(
                    stringResource(R.string.editor_panel_title_pages),
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                CuteFlatIconButton(
                    onClick = onDismiss,
                    icon = HandwriteIcons.Close,
                    contentDescription = stringResource(R.string.editor_panel_close),
                )
            }
            PanelTabs(selectedTab) { selectedTab = it }
            when (selectedTab) {
                TAB_PAGES -> PageThumbnailList(
                    findResource = findResource,
                    pages = pages,
                    currentPageId = currentPageId,
                    addPageSize = addPageSize,
                    currentBackground = currentBackground,
                    listState = listState,
                    onSelectPage = onSelectPage,
                    onAddPage = onAddPage,
                    onDeletePage = onDeletePage,
                    onToggleBookmark = onToggleBookmark,
                    onMovePage = onMovePage,
                )
                else -> BookmarkThumbnailList(
                    findResource = findResource,
                    pages = pages,
                    currentPageId = currentPageId,
                    onSelectPage = onSelectPage,
                    onToggleBookmark = onToggleBookmark,
                )
            }
        }
    }
}

@Composable
private fun PanelTabs(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
            .height(42.dp)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, shape)
            .clip(shape),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        PanelTab(stringResource(R.string.editor_panel_tab_all_pages), selectedIndex == TAB_PAGES, Modifier.weight(1f).fillMaxHeight()) { onSelect(TAB_PAGES) }
        PanelTab(stringResource(R.string.editor_panel_tab_bookmarks), selectedIndex == TAB_BOOKMARKS, Modifier.weight(1f).fillMaxHeight()) { onSelect(TAB_BOOKMARKS) }
    }
}

@Composable
private fun PanelTab(label: String, selected: Boolean, modifier: Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .background(
                if (selected) MaterialTheme.colorScheme.onSurface else Color.Transparent,
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            style = MaterialTheme.typography.titleSmall,
            color = if (selected) {
                MaterialTheme.colorScheme.surface
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
        )
    }
}

@Composable
private fun PageThumbnailList(
    findResource: ResourceLookup,
    pages: List<PageContent>,
    currentPageId: PageId?,
    addPageSize: LogicalSize,
    currentBackground: PageBackground,
    listState: LazyListState,
    onSelectPage: (PageId) -> Unit,
    onAddPage: (PageBackground?) -> Unit,
    onDeletePage: (PageId) -> Unit,
    onToggleBookmark: (PageId) -> Unit,
    onMovePage: (PageId, Int) -> Unit,
) {
    val rendererCache = remember {
        object : LinkedHashMap<PageId, InkDocumentRenderer>(RENDERER_CACHE_CAPACITY, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<PageId, InkDocumentRenderer>?): Boolean =
                size > RENDERER_CACHE_CAPACITY
        }
    }
    val rendererFor = remember(rendererCache) {
        { pageId: PageId -> rendererCache.getOrPut(pageId) { InkDocumentRenderer() } }
    }
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp),
    ) {
        items(pages.size, key = { pages[it].page.id.value }) { index ->
            val page = pages[index]
            val id = page.page.id
            var menuOpen by remember { mutableStateOf(false) }
            Box(
                modifier = Modifier.animateItem().fillMaxWidth().padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                PageThumbnailVisual(
                    findResource = findResource,
                    page = page,
                    pageNumber = index + 1,
                    selected = id == currentPageId,
                    onClick = { onSelectPage(id) },
                    onLongClick = { menuOpen = true },
                    onToggleBookmark = { onToggleBookmark(id) },
                    renderer = rendererFor(id),
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItemText(
                        label = stringResource(
                            if (page.page.bookmarked) R.string.editor_remove_bookmark else R.string.editor_add_bookmark,
                        ),
                        onClick = { menuOpen = false; onToggleBookmark(id) },
                    )
                    DropdownMenuItemText(
                        label = stringResource(R.string.editor_move_page_up),
                        enabled = index > 0,
                        onClick = { menuOpen = false; onMovePage(id, index - 1) },
                    )
                    DropdownMenuItemText(
                        label = stringResource(R.string.editor_move_page_down),
                        enabled = index < pages.lastIndex,
                        onClick = { menuOpen = false; onMovePage(id, index + 1) },
                    )
                    HorizontalDivider()
                    DropdownMenuItemText(
                        label = stringResource(R.string.editor_delete_page),
                        onClick = { menuOpen = false; onDeletePage(id) },
                    )
                }
            }
        }
        item(key = ADD_PAGE_ITEM_KEY) {
            AddPageCell(addPageSize, currentBackground, onAddPage)
        }
    }
}

@Composable
private fun BookmarkThumbnailList(
    findResource: ResourceLookup,
    pages: List<PageContent>,
    currentPageId: PageId?,
    onSelectPage: (PageId) -> Unit,
    onToggleBookmark: (PageId) -> Unit,
) {
    val bookmarked = pages.withIndex().filter { it.value.page.bookmarked }
    if (bookmarked.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                stringResource(R.string.editor_no_bookmarks),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        return
    }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 4.dp, bottom = 20.dp),
    ) {
        items(bookmarked.size, key = { bookmarked[it].value.page.id.value }) { index ->
            val (originalIndex, page) = bookmarked[index]
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                PageThumbnailVisual(
                    findResource = findResource,
                    page = page,
                    pageNumber = originalIndex + 1,
                    selected = page.page.id == currentPageId,
                    onClick = { onSelectPage(page.page.id) },
                    onToggleBookmark = { onToggleBookmark(page.page.id) },
                )
            }
        }
    }
}

@Composable
private fun PageThumbnailVisual(
    findResource: ResourceLookup,
    page: PageContent,
    pageNumber: Int,
    selected: Boolean,
    onClick: () -> Unit,
    onToggleBookmark: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    renderer: InkDocumentRenderer = remember { InkDocumentRenderer() },
) {
    // 与主画布一致地渲染笔迹；渲染层按笔画 id 缓存，元素不变时 prepare 结果可复用。
    val prepared = remember(renderer, page.elements) {
        runCatching { renderer.prepare(page.elements.filterIsInstance<StrokeElement>()) }.getOrDefault(emptyList())
    }
    val backgroundImage = rememberPaperBackground(page.page.background, findResource, 480)
    val images = rememberPageImages(page.elements, findResource, 480)
    val texts = rememberPageTexts(page.elements)
    val transparentFillColor = MaterialTheme.colorScheme.surface.copy(alpha = THUMBNAIL_TRANSPARENT_FILL_ALPHA)
    val shape = RoundedCornerShape(10.dp)
    val borderColor = when {
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }
    Box(
        modifier = Modifier
            .fillMaxWidth(THUMBNAIL_WIDTH_FRACTION)
            .widthIn(max = THUMBNAIL_MAX_WIDTH)
            .aspectRatio(page.page.size.width.toFloat() / page.page.size.height.toFloat())
            .clip(shape)
            .border(width = if (selected) 2.dp else 1.dp, color = borderColor, shape = shape)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val scale = size.width / page.page.size.width
            drawPaperLayer(
                renderer, Rect(0f, 0f, size.width, size.height), page.page.background, scale,
                transparentFillColor, backgroundImage, prepared, images = images, texts = texts,
            )
        }
        val bookmarkActionDescription = stringResource(
            if (page.page.bookmarked) R.string.editor_remove_bookmark else R.string.editor_add_bookmark,
        )
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(4.dp)
                .minimumInteractiveComponentSize()
                .size(32.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.86f), CircleShape)
                .clickable(onClick = onToggleBookmark),
        ) {
            HandwriteIcon(
                imageVector = if (page.page.bookmarked) HandwriteIcons.BookmarkFilled else HandwriteIcons.BookmarkOutline,
                contentDescription = bookmarkActionDescription,
                tint = if (page.page.bookmarked) BOOKMARK_TINT else MaterialTheme.colorScheme.primary,
                size = 18.dp,
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.90f))
                .border(
                    1.dp,
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f),
                    RoundedCornerShape(8.dp),
                )
                .padding(horizontal = 7.dp, vertical = 2.dp),
        ) {
            Text(
                text = "$pageNumber",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
private fun DropdownMenuItemText(
    label: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    androidx.compose.material3.DropdownMenuItem(
        text = { Text(label) },
        onClick = onClick,
        enabled = enabled,
    )
}

// 新页面单元格：点击 + 号纸面按原有语义直接加页（沿用当前纸面背景），
// 点击“新页面”文字弹出样式菜单，自定义底色与线型后添加。
@Composable
private fun AddPageCell(
    pageSize: LogicalSize,
    currentBackground: PageBackground,
    onAddPage: (PageBackground?) -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    // 每次打开菜单回到“沿用当前纸面”的默认；图片/PDF 背景不可复制到新页，由调用方归一为可复制背景。
    var draft by remember(menuOpen) { mutableStateOf(currentBackground) }
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(Modifier.fillMaxWidth(THUMBNAIL_WIDTH_FRACTION).widthIn(max = THUMBNAIL_MAX_WIDTH)) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(pageSize.width.toFloat() / pageSize.height.toFloat())
                    .clip(shape)
                    .background(MaterialTheme.colorScheme.surfaceContainer)
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f), shape)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { onAddPage(null) },
                    ),
                contentAlignment = Alignment.Center,
            ) {
                HandwriteIcon(
                    imageVector = HandwriteIcons.Add,
                    contentDescription = stringResource(R.string.editor_add_page),
                    tint = MaterialTheme.colorScheme.onSurface,
                    size = 34.dp,
                )
            }
            // 菜单锚定在文字自身，弹出位置紧贴“新页面”文字，而不是整个单元格。
            Box(Modifier.padding(top = 6.dp)) {
                Text(
                    stringResource(R.string.editor_new_page),
                    color = MaterialTheme.colorScheme.onSurface,
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { menuOpen = true },
                    ),
                )
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    AddPageStyleMenu(
                        pageSize = pageSize,
                        draft = draft,
                        onChange = { draft = it },
                        onAdd = {
                            menuOpen = false
                            onAddPage(draft)
                        },
                    )
                }
            }
        }
    }
}

// 新页面样式菜单：纸面预览所见即所得，底色与线型相互独立、自由组合。
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AddPageStyleMenu(
    pageSize: LogicalSize,
    draft: PageBackground,
    onChange: (PageBackground) -> Unit,
    onAdd: () -> Unit,
) {
    val currentColor = when (draft) {
        is PageBackground.Solid -> draft.argb
        is PageBackground.Pattern -> draft.baseArgb
        PageBackground.Transparent -> PageBackground.TRANSPARENT
        is PageBackground.Asset -> PageBackground.WHITE
    }
    val currentStyle = (draft as? PageBackground.Pattern)?.type
    val transparentPreviewFill = MaterialTheme.colorScheme.surface.copy(alpha = THUMBNAIL_TRANSPARENT_FILL_ALPHA)
    Column(Modifier.widthIn(min = 260.dp)) {
        Box(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(
                Modifier
                    .height(84.dp)
                    .aspectRatio(pageSize.width.toFloat() / pageSize.height.toFloat())
                    .clip(RoundedCornerShape(6.dp))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(6.dp)),
            ) {
                drawRect(draft.baseColor(transparentPreviewFill), topLeft = Offset.Zero, size = size)
                if (draft is PageBackground.Pattern) {
                    val scale = size.width / pageSize.width
                    drawPattern(draft, Rect(0f, 0f, size.width, size.height), scale)
                }
            }
        }
        Text(
            stringResource(R.string.editor_base_color),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            backgroundSwatchChoices.forEach { (labelRes, argb) ->
                AddPageSwatch(
                    labelRes = labelRes,
                    argb = argb,
                    selected = currentColor == argb,
                    onClick = { onChange(backgroundWithStyle(argb, currentStyle)) },
                )
            }
        }
        HorizontalDivider(Modifier.padding(vertical = 4.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(horizontal = 8.dp),
        ) {
            listOf(
                null to R.string.editor_background_style_none,
                PatternType.LINED to R.string.editor_background_style_lined,
                PatternType.GRID to R.string.editor_background_style_grid,
            ).forEach { (style, labelRes) ->
                FilterChip(
                    selected = currentStyle == style,
                    onClick = { onChange(backgroundWithStyle(currentColor, style)) },
                    label = { Text(stringResource(labelRes)) },
                )
            }
        }
        Button(
            onClick = onAdd,
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(vertical = 8.dp),
        ) {
            Text(stringResource(R.string.editor_add_page))
        }
    }
}

// 底色色块：透明底垫棋盘格，选中时主色描边加对勾。
@Composable
private fun AddPageSwatch(labelRes: Int, argb: Int, selected: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val label = stringResource(labelRes)
    val contentDescriptionText = stringResource(R.string.editor_background_swatch_content_description, label)
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(shape)
            .then(if (argb == PageBackground.TRANSPARENT) Modifier.checkerboardBackdrop() else Modifier)
            .background(Color(argb))
            .border(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = contentDescriptionText },
        contentAlignment = Alignment.Center,
    ) {
        if (selected) {
            HandwriteIcon(
                imageVector = HandwriteIcons.Check,
                contentDescription = null,
                size = 18.dp,
                tint = MaterialTheme.colorScheme.primary,
            )
        }
    }
}

private const val SCRIM_ALPHA = 0.45f
private const val PANEL_WIDTH_FRACTION = 0.78f
private const val THUMBNAIL_WIDTH_FRACTION = 0.64f
// 缩略图宽度上限：横屏下面板变宽，用固定上限防止缩略图随面板等比膨胀。
private val THUMBNAIL_MAX_WIDTH = 200.dp
private const val THUMBNAIL_TRANSPARENT_FILL_ALPHA = 0.45f
private const val RENDERER_CACHE_CAPACITY = 24
private const val TAB_PAGES = 0
private const val TAB_BOOKMARKS = 1
private const val ADD_PAGE_ITEM_KEY = "add_page"

// 已加书签的图标用琥珀金，与半透明深色底形成稳定对比，不随纸面底色失真。
private val BOOKMARK_TINT = Color(0xFFFFC107)
