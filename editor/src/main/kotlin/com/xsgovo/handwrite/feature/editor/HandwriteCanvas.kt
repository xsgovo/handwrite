package com.xsgovo.handwrite.feature.editor

import android.util.Log
import android.view.MotionEvent
import android.view.ViewConfiguration
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.rememberSplineBasedDecay
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import com.xsgovo.handwrite.core.designsystem.icons.CuteFlatIconButton
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcon
import com.xsgovo.handwrite.core.designsystem.icons.HandwriteIcons
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
// androidx.ink.strokes.Stroke 占用了 Stroke 名称，drawscope 的描边参数用别名引入。
import androidx.compose.ui.graphics.drawscope.Stroke as DrawStroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.graphics.withSave
import androidx.ink.authoring.compose.InProgressStrokes
import androidx.ink.strokes.Stroke
import com.xsgovo.handwrite.core.designsystem.LocalHandwriteColors
import com.xsgovo.handwrite.core.model.BrushId
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.InputMode
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.PagePattern
import com.xsgovo.handwrite.core.model.PatternType
import com.xsgovo.handwrite.core.model.PressureSensitivity
import com.xsgovo.handwrite.core.model.SideButtonAction
import com.xsgovo.handwrite.core.model.StrokeElement
import com.xsgovo.handwrite.core.model.ErasePath
import com.xsgovo.handwrite.core.rendering.PreparedStroke
import com.xsgovo.handwrite.core.rendering.PageText
import com.xsgovo.handwrite.core.rendering.InkDocumentRenderer
import com.xsgovo.handwrite.core.rendering.createInkBrush
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private data class PendingInk(val stroke: Stroke, val originIndex: Int)

private data class VisiblePaper(
    val slot: CanvasSlot,
    val background: PageBackground,
    val image: ImageBitmap?,
    val images: List<PageImage>,
    val texts: List<PageText>,
    val prepared: List<PreparedStroke>,
    val moving: List<PreparedStroke>,
)

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun HandwriteCanvas(
    // 展示面：真实页面或待添加虚拟页。
    surface: EditorSurface?,
    layout: NoteLayout,
    pages: List<PageContent>,
    continuationBackground: PageBackground,
    findResource: ResourceLookup,
    onEditSelection: EditSelection,
    onSaveText: (TextDraft, String, () -> Unit) -> Unit,
    onFocusPage: (PageId) -> Unit,
    onBlankTailChanged: (Boolean) -> Unit,
    // 画布会话状态键：真实切面时递增，物化（null → Page）保持不变。
    // 会话状态（笔画回显、平移、擦除预览等）以此重建，与展示面身份解耦。
    canvasSession: Int,
    pageSize: LogicalSize,
    background: PageBackground,
    backgroundImage: ImageBitmap?,
    elements: List<PageElement>,
    tool: EditorTool,
    eraserMode: EraserMode,
    eraserSize: Int,
    inputMode: InputMode,
    // 待添加虚拟页上为 false：书写/擦除/缩放停用；翻页导航手势不受影响。
    inkingEnabled: Boolean,
    zoomPercent: Int,
    zoomLocked: Boolean,
    activeColor: Int,
    activeWidth: Int,
    activeBrushId: BrushId,
    pressureSensitivity: PressureSensitivity,
    sideButtonAction: SideButtonAction,
    onZoomChanged: (Int) -> Unit,
    onStrokesFinished: (List<PageInk>, onCompleted: () -> Unit) -> Unit,
    onEraseFinished: (Set<ElementId>, onCompleted: () -> Unit) -> Unit,
    onErasePixelsFinished: (Map<PageId, ErasePath>, onCompleted: () -> Unit) -> Unit,
    onToggleEraser: () -> Unit,
    onUndo: () -> Unit,
    // 拖拽方向上的相邻展示面：真实页由画布绘制预览，待添加虚拟页由内容槽位呈现。
    prevNeighbor: EditorNeighbor?,
    nextNeighbor: EditorNeighbor?,
    // 待添加虚拟页的真实内容：露出与停留两个阶段复用同一组合，显示完全一致。
    pendingAddPageContent: @Composable () -> Unit,
    onSwipeNavigate: (Int) -> Unit,
    onTemporaryEraserChanged: (Boolean) -> Unit,
    pageIndex: Int?,
    pageCount: Int,
    onOpenPages: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    // 以下会话状态均以 canvasSession 为生命周期：真实切面即重置，物化保持。
    var erasedIds by remember(canvasSession) { mutableStateOf<Set<ElementId>>(emptySet()) }
    var pendingErasedIds by remember(canvasSession) { mutableStateOf<Set<ElementId>>(emptySet()) }
    val pixelTrails = remember(canvasSession) { mutableStateListOf<PixelTrail>() }
    var pixelEraseCursor by remember(canvasSession) { mutableStateOf<Offset?>(null) }
    DisposableEffect(canvasSession, layout, tool, eraserMode, eraserSize, inputMode, sideButtonAction) {
        onDispose {
            pixelTrails.removeAll { !it.finished }
            pixelEraseCursor = null
        }
    }
    // 正在提交、尚未进入持久层状态的笔画回显：以 canvasSession 为生命周期，物化时保留，
    // 避免第一笔在建档期间（elements 尚未填充）从画面上消失。
    var pendingStrokes by remember(canvasSession) { mutableStateOf<List<PendingInk>>(emptyList()) }
    var pan by remember(canvasSession) { mutableStateOf(Offset.Zero) }
    var zoomControlsVisible by remember(canvasSession) { mutableStateOf(false) }
    var zoomGestureActive by remember(canvasSession) { mutableStateOf(false) }
    var zoomControlInteraction by remember(canvasSession) { mutableStateOf(0) }
    var pageIndicatorVisible by remember { mutableStateOf(false) }

    val density = LocalDensity.current
    val infinite = layout == NoteLayout.INFINITE
    val verticalTurn = layout == NoteLayout.VERTICAL
    fun Offset.alongTurnAxis() = if (verticalTurn) y else x
    fun turnOffset(distance: Float) = if (verticalTurn) Offset(0f, distance) else Offset(distance, 0f)
    fun pageExtent() = if (verticalTurn) canvasSize.height else canvasSize.width
    val gapPx = with(density) { NEIGHBOR_PAGE_GAP_DP.dp.toPx() }
    var scroll by remember(canvasSession, layout) { mutableStateOf<Double?>(null) }
    var flingJob by remember(canvasSession, layout) { mutableStateOf<Job?>(null) }
    var scrollbarVisible by remember(canvasSession, layout) { mutableStateOf(false) }
    var scrollDragging by remember(canvasSession, layout, tool, eraserMode, eraserSize, inputMode, sideButtonAction) {
        mutableStateOf(false)
    }
    LaunchedEffect(scrollbarVisible, scrollDragging, flingJob) {
        if (scrollbarVisible && !scrollDragging) {
            flingJob?.join()
            delay(SCROLLBAR_HIDE_DELAY_MILLIS)
            scrollbarVisible = false
        }
    }
    val decay = rememberSplineBasedDecay<Float>()
    DisposableEffect(canvasSession, layout, zoomLocked, zoomPercent, canvasSize) {
        onDispose { flingJob?.cancel() }
    }
    val activeId = (surface as? EditorSurface.Page)?.pageId
    val viewport = CanvasViewport.create(
        canvasSize, pageSize, zoomPercent / 100f, pan, layout, pages, pageIndex, activeId, scroll,
    )
    val transform = viewport.first.transform
    val currentViewport by rememberUpdatedState(viewport)
    val focusCallback by rememberUpdatedState(onFocusPage)
    // 面板跳转以目标页为起点。滚动和落笔只更新当前页，不重置手势或视口。
    if (infinite && canvasSize != IntSize.Zero && (pageIndex != null || scroll != null) && scroll != viewport.position) {
        SideEffect { scroll = viewport.position }
    }
    val scrollbar = viewport.scrollbar(canvasSize, density)
    val currentScrollbar by rememberUpdatedState(scrollbar.takeIf { scrollbarVisible })
    val context = LocalContext.current
    val flingConfig = remember(context) { ViewConfiguration.get(context) }
    val blankTail = infinite && pageCount > 0 && viewport.first.index >= pageCount
    LaunchedEffect(blankTail) { onBlankTailChanged(blankTail) }
    val pageSwipeThresholdPx = with(density) { PAGE_SWIPE_COMMIT_THRESHOLD_DP.dp.toPx() }
    val panModeSlopPx = with(density) { PAN_MODE_SLOP_DP.dp.toPx() }
    val scope = rememberCoroutineScope()
    // 沿翻页轴的位移，向右或向下为正。
    var pageDragPx by remember(canvasSession) { mutableFloatStateOf(0f) }
    var lastDragSurface by remember(canvasSession) { mutableStateOf(surface) }
    var pageDragSettleJob by remember(canvasSession) { mutableStateOf<Job?>(null) }
    DisposableEffect(canvasSession) {
        onDispose { pageDragSettleJob?.cancel() }
    }
    if (lastDragSurface != surface) {
        // surface 切换时同步在组合期归零拖拽位移，消除切面首帧的 1 帧闪烁或回跳。
        lastDragSurface = surface
        pageDragPx = 0f
        pageDragSettleJob?.cancel()
        pageDragSettleJob = null
    }
    val inkingEnabledState by rememberUpdatedState(inkingEnabled)
    val pointerEventToLogicalTransform = remember(transform) {
        transform.pointerEventToLogicalTransform()
    }
    val currentTransform by rememberUpdatedState(transform)
    val currentZoom by rememberUpdatedState(zoomPercent)
    val currentZoomLocked by rememberUpdatedState(zoomLocked)
    val currentElements by rememberUpdatedState(elements)
    val currentActiveId by rememberUpdatedState(activeId)
    val currentPages by rememberUpdatedState(pages)
    fun elementsFor(slot: CanvasSlot): List<PageElement> =
        if (slot.pageId == currentActiveId) currentElements else currentPages.getOrNull(slot.index)?.elements.orEmpty()
    fun strokesFor(slot: CanvasSlot) = elementsFor(slot).filterIsInstance<StrokeElement>()
    val activeColorState by rememberUpdatedState(activeColor)
    val editCallback by rememberUpdatedState(onEditSelection)
    val selecting = tool == EditorTool.POINTER || tool == EditorTool.LASSO
    val lasso = remember(canvasSession, layout, tool, inputMode) { LassoState(tool == EditorTool.POINTER) }
    if (selecting) {
        LaunchedEffect(elements, pages, lasso.pending) { lasso.sync(::elementsFor) }
        DisposableEffect(lasso, zoomPercent, canvasSize) { onDispose { lasso.clear() } }
    }
    val strokesCallback by rememberUpdatedState(onStrokesFinished)
    val zoomCallback by rememberUpdatedState(onZoomChanged)
    val eraseCallback by rememberUpdatedState(onEraseFinished)
    val erasePixelsCallback by rememberUpdatedState(onErasePixelsFinished)
    val toggleEraserCallback by rememberUpdatedState(onToggleEraser)
    val undoCallback by rememberUpdatedState(onUndo)
    val prevNeighborState by rememberUpdatedState(prevNeighbor)
    val nextNeighborState by rememberUpdatedState(nextNeighbor)
    // 派生状态里读取的 surface 必须来自 state：derivedStateOf 只追踪 snapshot state，
    // 直接捕获函数参数会在 canvasSession 不变的表面切换（如进入待添加页）时读到旧值。
    val currentSurface by rememberUpdatedState(surface)
    // 待添加虚拟页按钮层的可见性：停留（或从其上滑出）常显；从当前页滑入的拖拽阶段
    // 就跟随纸面提前出现。派生状态只在翻转时触发重组，拖拽中的每帧位移不重组。
    val pendingAddButtonsVisible by remember(canvasSession) {
        derivedStateOf {
            currentSurface is EditorSurface.PendingAdd ||
                (nextNeighborState is EditorNeighbor.PendingAdd && pageDragPx < -0.5f)
        }
    }
    val swipeNavigateCallback by rememberUpdatedState(onSwipeNavigate)
    val temporaryEraserCallback by rememberUpdatedState(onTemporaryEraserChanged)

    LaunchedEffect(zoomPercent, canvasSize, pageSize) {
        pan = if (zoomPercent == 100) Offset.Zero else transform.clampPan(pan)
    }
    LaunchedEffect(zoomGestureActive, zoomControlInteraction) {
        if (zoomGestureActive) {
            zoomControlsVisible = true
        } else if (zoomControlsVisible) {
            delay(ZOOM_CONTROLS_HIDE_DELAY_MILLIS)
            zoomControlsVisible = false
        }
    }
    LaunchedEffect(surface, pageIndex, pageCount) {
        if (pageCount > 0 || surface is EditorSurface.PendingAdd) {
            pageIndicatorVisible = true
            delay(PAGE_INDICATOR_HIDE_DELAY_MILLIS)
            pageIndicatorVisible = false
        } else {
            pageIndicatorVisible = false
        }
    }

    fun keepZoomControlsVisible() {
        zoomControlsVisible = true
        zoomControlInteraction++
    }

    fun eraseAt(point: LogicalPoint, slot: CanvasSlot, radius: Float) {
        val hits = strokesFor(slot).asSequence()
            .filterNot { it.id in erasedIds || it.id in pendingErasedIds }
            .filter { stroke ->
                val tipRadius = stroke.style.width / 2f
                val reach = radius + tipRadius
                stroke.samples.any { candidate ->
                    val dx = (candidate.point.x - point.x).toFloat()
                    val dy = (candidate.point.y - point.y).toFloat()
                    dx * dx + dy * dy <= reach * reach &&
                        slot.transform.pageSize.intersectsDisk(candidate.point, tipRadius)
                }
            }
            .map(StrokeElement::id)
            .toSet()
        if (hits.isNotEmpty()) erasedIds = erasedIds + hits
    }

    fun applyPanDelta(delta: Offset) {
        if (delta != Offset.Zero) {
            val next = currentTransform.clampPan(pan + delta)
            if (pan != next && selecting) lasso.clear()
            pan = next
        }
    }

    fun scrollTo(position: Double) {
        val view = currentViewport
        val next = position.coerceIn(0.0, view.maxPosition)
        if (next == (scroll ?: view.position)) return
        if (selecting) lasso.clear()
        scroll = next
        val pagesNow = currentPages
        if (pagesNow.isEmpty()) return
        val index = if (next == 0.0) 0 else (next + canvasSize.height / (2.0 * view.stepPx)).toInt()
        val id = pagesNow[index.coerceAtMost(pagesNow.lastIndex)].page.id
        if (id != currentActiveId) focusCallback(id)
    }

    fun scrollBy(dy: Float) {
        val view = currentViewport
        scrollTo((scroll ?: view.position) - dy / view.stepPx)
    }

    fun fling(velocity: Float) {
        flingJob = scope.launch {
            var previous = 0f
            AnimationState(initialValue = 0f, initialVelocity = velocity).animateDecay(decay) {
                scrollBy(value - previous)
                previous = value
                val position = scroll ?: currentViewport.position
                if ((velocity > 0 && position <= 0.0) ||
                    (velocity < 0 && position >= currentViewport.maxPosition)
                ) cancelAnimation()
            }
        }
    }

    // 放大时先平移到边缘，剩余位移沿翻页轴拖动整页。待添加页没有平移空间。
    fun applyPanDeltaWithPageDrag(delta: Offset) {
        if (infinite) {
            if (delta.y != 0f) {
                scrollDragging = true
                scrollbarVisible = true
                scrollBy(delta.y)
            }
            applyPanDelta(Offset(delta.x, 0f))
            return
        }
        val pending = currentSurface is EditorSurface.PendingAdd
        val limit = if (pending) 0f else currentTransform.panLimit.alongTurnAxis()
        val position = if (pending) 0f else pan.alongTurnAxis()
        val motion = delta.alongTurnAxis()
        if (motion != 0f) pageDragSettleJob?.cancel()
        // 反向拖动时先收回已经露出的相邻页，再恢复页内平移。
        val retract = if (motion * pageDragPx < 0f) {
            sign(motion) * minOf(abs(motion), abs(pageDragPx))
        } else 0f
        val excess = pageDragOverscroll(motion - retract, position, limit)
        if (!pending) applyPanDelta(delta - turnOffset(retract + excess))
        if (retract == 0f && excess == 0f) return
        val hasTarget = if (excess < 0f) nextNeighborState != null else prevNeighborState != null
        val drag = if (hasTarget) excess else excess * PAGE_DRAG_DEAD_END_FACTOR
        val extent = pageExtent().toFloat()
        pageDragPx = (pageDragPx + retract + drag).coerceIn(-extent, extent)
    }

    // eraserSize 必须在 key 中：pointerInput 不重启时协程闭包会一直捕获旧尺寸，
    // 导致橡皮光标显示新大小而实际擦除仍按旧大小计算。
    // canvasSession 也在 key 中：切面重置会话状态后，闭包必须重新捕获新的状态对象。
    val gestureModifier = Modifier.pointerInput(canvasSession, layout, tool, eraserMode, eraserSize, inputMode, sideButtonAction) {
        val tracker = if (infinite) VelocityTracker() else null
        awaitEachGesture {
            var previousCentroid: Offset? = null
            var previousSpan = 0f
            var initialSpan = 0f
            var accumulatedPanPx = 0f
            var pendingPan = Offset.Zero
            var thumbDrag: CanvasScrollbar? = null
            tracker?.resetTracking()
            var canFling = false
            var lastMotionTime = 0L
            var releaseTime = 0L
            var gestureMode: TwoFingerGestureMode? = null
            var gestureZoom = currentZoom
            var sideActionHandled = false
            var multiTouch = false
            var navStartPos: Offset? = null
            var navSlopPassed = false
            var trail: PixelTrail? = null
            do {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val pressed = event.changes.filter { it.pressed }

                val motionEvent = event.motionEvent
                if (selecting && inkingEnabledState && !multiTouch && pressed.size == 1 && !pressed.first().previousPressed &&
                    pressed.first().type != PointerType.Eraser
                ) {
                    lasso.beginHandle(pressed.first().position, size, HANDLE_RADIUS.toPx())
                }
                if (infinite) {
                    val change = event.changes.first()
                    releaseTime = change.uptimeMillis
                    if (pressed.any { !it.previousPressed }) {
                        flingJob?.cancel()
                        canFling = false
                    }
                    // 仅从滑块处开始的触摸或鼠标拖动接管导航，笔尖仍可在纸边书写。
                    if (!lasso.transforming && !currentZoomLocked && !change.previousPressed && change.pressed && pressed.size == 1 &&
                        (change.type == PointerType.Touch || change.type == PointerType.Mouse)
                    ) {
                        thumbDrag = currentScrollbar?.takeIf {
                            change.position.x >= size.width - 20.dp.toPx() &&
                                change.position.y in it.thumb.top..it.thumb.bottom
                        }
                        if (thumbDrag != null) scrollDragging = true
                    }
                    val bar = thumbDrag
                    if (bar != null) {
                        if (!currentZoomLocked && change.previousPressed && pressed.size <= 1) {
                            val dy = change.positionChange().y
                            scrollTo((scroll ?: currentViewport.position) + dy * bar.pagesPerPixel)
                        }
                        event.changes.forEach { it.consume() }
                        continue
                    }
                }
                val sidePressed = (motionEvent?.buttonState ?: 0).and(
                    MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY,
                ) != 0
                val sideForEraser = sidePressed && sideButtonAction == SideButtonAction.TEMPORARY_ERASER
                // awaitEachGesture 的手势循环同样会收到悬停事件；侧键动作只在笔尖接触时分发，
                // 悬停阶段只同步临时橡皮高亮，避免系统返回打断事件流时残留的键位翻转工具。
                if (sidePressed && pressed.isNotEmpty() && !sideActionHandled) {
                    when (sideButtonAction) {
                        SideButtonAction.TEMPORARY_ERASER -> Unit
                        SideButtonAction.TOGGLE_ERASER -> toggleEraserCallback()
                        SideButtonAction.UNDO -> undoCallback()
                    }
                    sideActionHandled = true
                }

                if (pressed.size >= 2) {
                    multiTouch = true
                    trail?.let { pixelTrails.remove(it) }
                    trail = null
                    pixelEraseCursor = null
                    if (selecting) lasso.clear()
                    navStartPos = null
                    navSlopPassed = false
                    event.changes.forEach { it.consume() }
                    // 画布锁定或待添加虚拟页：双指事件只吞掉，缩放与平移全部冻结。
                    if (currentZoomLocked || !inkingEnabledState) continue
                    val centroid = pressed.map { it.position }.reduce(Offset::plus) / pressed.size.toFloat()
                    val span = hypot(
                        pressed[0].position.x - pressed[1].position.x,
                        pressed[0].position.y - pressed[1].position.y,
                    )
                    val centroidDelta = previousCentroid?.let { centroid - it }
                    if (infinite) {
                        if (previousCentroid == null) tracker?.resetTracking()
                        tracker?.addPosition(releaseTime, centroid)
                        lastMotionTime = releaseTime
                        // 判断缩放或平移期间暂存位移，锁定平移后补上起滑距离。
                        if (gestureMode == null && centroidDelta != null) pendingPan += centroidDelta
                    }
                    // 平移与缩放互斥：以手势起点为基准判定意图，先到阈值者锁定模式，
                    // 锁定后整个手势不再切换，捏合时不拖动页面，拖动时不缩放。
                    accumulatedPanPx += centroidDelta?.let { delta -> hypot(delta.x, delta.y) } ?: 0f
                    if (initialSpan <= 0f && span > 0f) initialSpan = span
                    gestureMode = resolveTwoFingerGestureMode(
                        current = gestureMode,
                        initialSpan = initialSpan,
                        span = span,
                        accumulatedPanPx = accumulatedPanPx,
                        panSlopPx = if (infinite) viewConfiguration.touchSlop else panModeSlopPx,
                    )
                    when (gestureMode) {
                        TwoFingerGestureMode.PAN -> {
                            canFling = true
                            if (pendingPan != Offset.Zero) {
                                applyPanDeltaWithPageDrag(pendingPan)
                                pendingPan = Offset.Zero
                            } else {
                                centroidDelta?.let(::applyPanDeltaWithPageDrag)
                            }
                        }
                        TwoFingerGestureMode.ZOOM -> {
                            if (previousSpan > 0f && span > 0f) {
                                val scaleChange = span / previousSpan
                                val nextZoom = (gestureZoom * scaleChange).roundToInt()
                                    .coerceIn(MIN_ZOOM_PERCENT, MAX_ZOOM_PERCENT)
                                if (nextZoom != gestureZoom) {
                                    gestureZoom = nextZoom
                                    zoomCallback(gestureZoom)
                                }
                            }
                            zoomGestureActive = true
                            zoomControlsVisible = true
                        }
                        null -> Unit
                    }
                    previousCentroid = centroid
                    previousSpan = span
                } else {
                    previousCentroid = null
                    previousSpan = 0f
                    val change = pressed.firstOrNull() ?: event.changes.firstOrNull()
                    if (change != null) {
                        val contactActive = isPointerContactActive(change.pressed, change.previousPressed)
                        val erasing = tool == EditorTool.ERASER || change.type == PointerType.Eraser || sideForEraser
                        // 待添加虚拟页不可书写：任何单指接触都作为导航指针，滑动即可翻回上一页。
                        val navigationPointer = !lasso.transforming && !(tool == EditorTool.POINTER && inkingEnabledState) && isSingleFingerNavigationPointer(
                            inkingEnabled = inkingEnabledState,
                            inputMode = inputMode,
                            pointerType = change.type,
                            rawToolType = motionEvent?.takeIf { it.pointerCount > 0 }?.getToolType(0),
                        )
                        val slot = currentViewport.slots.firstOrNull { it.transform.pageRect.contains(change.position) }
                        if (infinite && !lasso.transforming && change.pressed && !change.previousPressed && !navigationPointer) {
                            slot?.pageId?.let { focusCallback(it) }
                        }
                        when {
                            sidePressed && sideButtonAction != SideButtonAction.TEMPORARY_ERASER -> {
                                change.consume()
                            }
                        // 导航指针只在接触期间平移：悬停事件（如鼠标划过）不得带动页面。
                        // 在待添加虚拟页（!inkingEnabledState）上需保留子按钮点击：超过 touchSlop 才消费并拖拽，
                        // 点击子按钮时让事件正常传递，在卡片上反向滑动同样能返回上一页。
                        navigationPointer && contactActive -> {
                            if (inkingEnabledState) {
                                if (infinite && gestureMode == null && change.pressed) {
                                    tracker?.addPosition(change.uptimeMillis, change.position)
                                    lastMotionTime = change.uptimeMillis
                                    canFling = true
                                }
                                val delta = change.positionChange()
                                change.consume()
                                if (!currentZoomLocked) applyPanDeltaWithPageDrag(delta)
                            } else {
                                val start = navStartPos
                                if (start == null) {
                                    navStartPos = change.position
                                } else if (!navSlopPassed) {
                                    val moved = hypot(change.position.x - start.x, change.position.y - start.y)
                                    if (moved >= viewConfiguration.touchSlop) {
                                        navSlopPassed = true
                                        val delta = change.position - start
                                        change.consume()
                                        if (!currentZoomLocked) applyPanDeltaWithPageDrag(delta)
                                    }
                                } else {
                                    val delta = change.positionChange()
                                    change.consume()
                                    if (!currentZoomLocked) applyPanDeltaWithPageDrag(delta)
                                }
                            }
                        }
                            selecting && !erasing && contactActive && inkingEnabledState -> {
                                change.consume()
                                if (!multiTouch) {
                                    if (!change.previousPressed) {
                                        lasso.start(slot, change.position, viewConfiguration.touchSlop, ::elementsFor, change.uptimeMillis, viewConfiguration.doubleTapTimeoutMillis, activeColorState)
                                    }
                                    if (motionEvent?.actionMasked == MotionEvent.ACTION_CANCEL) {
                                        lasso.clear()
                                    } else {
                                        lasso.update(change.position)
                                        if (!change.pressed) lasso.finish(::elementsFor, viewConfiguration.touchSlop, editCallback)
                                    }
                                }
                            }
                            erasing && contactActive && inkingEnabledState -> {
                                if (selecting) lasso.clear()
                                change.consume()
                                if (multiTouch || motionEvent?.actionMasked == MotionEvent.ACTION_CANCEL) {
                                    trail?.let { pixelTrails.remove(it) }
                                    trail = null
                                    continue
                                }
                                val pixel = eraserMode == EraserMode.PIXEL
                                if (pixel) pixelEraseCursor = change.position
                                val radius = if (pixel) eraserSize / 2f else (900f / (currentZoom / 100f)).coerceAtLeast(180f)
                                if (pixel) {
                                    val active = trail ?: PixelTrail(eraserSize).also {
                                        trail = it
                                        pixelTrails.add(it)
                                    }
                                    for (target in currentViewport.slots) {
                                        val id = target.pageId ?: continue
                                        change.historical.forEach { sample ->
                                            active.append(id, target.transform.toLogical(sample.position))
                                        }
                                        active.append(id, target.transform.toLogical(change.position))
                                    }
                                } else if (slot != null) {
                                    for (target in currentViewport.slots) {
                                        val logical = target.transform.toLogical(change.position)
                                        if (target.transform.pageSize.intersectsDisk(logical, radius)) eraseAt(logical, target, radius)
                                    }
                                }
                            }
                        }
                    }
                }
            } while (event.changes.any { it.pressed })

            scrollDragging = false
            if (tracker != null && canFling && !currentZoomLocked &&
                releaseTime - lastMotionTime < FLING_PAUSE_MILLIS
            ) {
                val max = flingConfig.scaledMaximumFlingVelocity.toFloat()
                val velocity = tracker.calculateVelocity().y.coerceIn(-max, max)
                if (abs(velocity) >= flingConfig.scaledMinimumFlingVelocity) fling(velocity)
            }

            // 只有缩放手势需要复位缩放控件的激活状态；平移手势从未激活过它。
            if (gestureMode == TwoFingerGestureMode.ZOOM) zoomGestureActive = false
            pixelEraseCursor = null

            // 手势收尾：达到阈值先把当前展示面连同相邻面预览顺滑推到位再回调切面，否则弹回。
            // 右滑或下滑返回上一面，左滑或上滑进入下一面。
            // 所有展示面切换后都渲染在 translate 0，因此回调后直接归位拖拽位移。
            val dragAtRelease = pageDragPx
            if (abs(dragAtRelease) > 0.5f) {
                val direction = if (dragAtRelease > 0f) SWIPE_NAVIGATE_PREV else SWIPE_NAVIGATE_NEXT
                val hasTarget = if (direction == SWIPE_NAVIGATE_PREV) {
                    prevNeighborState != null
                } else {
                    nextNeighborState != null
                }
                val committed = abs(dragAtRelease) >= pageSwipeThresholdPx && hasTarget
                if (committed) {
                    // 受限的指针作用域内不能挂起，滑出与回弹动画都交给组合协程。
                    // 多滑出一个页间隙：相邻面预览恰好停在 translate 0，与切面后画布的首帧
                    // 逐像素衔接，切换瞬间不留任何过渡动画。
                    pageDragSettleJob = scope.launch {
                        animate(
                            initialValue = dragAtRelease,
                            targetValue = sign(dragAtRelease) * (pageExtent() + gapPx),
                            animationSpec = tween(PAGE_SWIPE_SETTLE_MILLIS),
                        ) { value, _ -> pageDragPx = value }
                        val surfaceAtCommit = currentSurface
                        swipeNavigateCallback(direction)
                        // 等待 surface 切换并在组合期归零；若目标未发生变化则兜底复位。
                        delay(250L)
                        if (currentSurface == surfaceAtCommit) {
                            pageDragPx = 0f
                        }
                    }
                } else {
                    pageDragSettleJob = scope.launch {
                        animate(
                            initialValue = dragAtRelease,
                            targetValue = 0f,
                            animationSpec = spring(
                                dampingRatio = Spring.DampingRatioNoBouncy,
                                stiffness = Spring.StiffnessMedium,
                            ),
                        ) { value, _ -> pageDragPx = value }
                    }
                }
            }

            if (erasedIds.isNotEmpty()) {
                val completed = erasedIds
                erasedIds = emptySet()
                pendingErasedIds = pendingErasedIds + completed
                eraseCallback(completed) {
                    pendingErasedIds = pendingErasedIds - completed
                }
            }

            trail?.let { completed ->
                erasePixelsCallback(completed.snapshot()) {
                    scope.launch {
                        androidx.compose.runtime.withFrameNanos { }
                        pixelTrails.remove(completed)
                    }
                }
            }
        }
    }

    // 侧键在悬停阶段按下时也要同步临时橡皮状态，因此用常驻事件循环监听包含 hover 在内的
    // 全部指针事件；事件流被系统返回等交互终结后释放事件可能不再送达，终结事件强制复位。
    // 覆盖层接管交互期间不复位也不高亮，避免隐藏画布的工具栏状态被悬停事件翻转。
    val sideButtonWatcherModifier = Modifier.pointerInput(sideButtonAction) {
        awaitPointerEventScope {
            var temporaryEraserActive = false
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                val motionEvent = event.motionEvent
                val sideForEraser = inkingEnabledState && isTemporaryEraserEvent(
                    sideButtonAction = sideButtonAction,
                    actionMasked = motionEvent?.actionMasked,
                    buttonState = motionEvent?.buttonState ?: 0,
                )
                if (sideForEraser != temporaryEraserActive) {
                    temporaryEraserActive = sideForEraser
                    temporaryEraserCallback(sideForEraser)
                }
            }
        }
    }

    val inkRenderer = remember { InkDocumentRenderer() }
    val draft = lasso.draft
    val draftPage = draft?.takeUnless { it.saving }?.let { viewport.slots.firstOrNull(it::matches)?.transform }
    val movingIds = lasso.movingIds
    val hiddenOriginalIds = erasedIds + pendingErasedIds
    val papers = viewport.slots.map { slot ->
        key(slot.index) {
            val content = if (infinite) pages.getOrNull(slot.index) else null
            val active = !infinite || (slot.pageId == activeId && (activeId != null || slot.index == 0))
            val paper = when {
                active -> background
                content != null -> content.page.background
                else -> continuationBackground
            }
            val image = if (infinite) rememberPaperBackground(paper, findResource) else backgroundImage
            val source = if (active) elements else content?.elements.orEmpty()
            val images = rememberPageImages(source, findResource)
            val texts = rememberPageTexts(source)
            val renderer = if (infinite) remember { InkDocumentRenderer() } else inkRenderer
            val (prepared, moving) = remember(source, hiddenOriginalIds, movingIds) {
                val display = source.filterIsInstance<StrokeElement>().filterNot { it.id in hiddenOriginalIds }
                val strokes = runCatching { renderer.prepare(display) }
                    .onFailure { error -> Log.e(LOG_TAG, "Unable to prepare persisted Ink stroke", error) }
                    .getOrDefault(emptyList())
                if (movingIds.isEmpty()) strokes to emptyList<PreparedStroke>() else {
                    val fixed = mutableListOf<PreparedStroke>()
                    val dragged = mutableListOf<PreparedStroke>()
                    strokes.forEachIndexed { index, stroke ->
                        if (display[index].id in movingIds) dragged += stroke else fixed += stroke
                    }
                    fixed to dragged
                }
            }
            VisiblePaper(slot, paper, image, images, texts, prepared, moving)
        }
    }
    val prevContent = (prevNeighbor as? EditorNeighbor.Page)?.content
    val nextContent = (nextNeighbor as? EditorNeighbor.Page)?.content
    val prevBackground = rememberPaperBackground(prevContent?.page?.background, findResource, 768)
    val nextBackground = rememberPaperBackground(nextContent?.page?.background, findResource, 768)
    val prevTexts = rememberPageTexts(prevContent?.elements.orEmpty())
    val nextTexts = rememberPageTexts(nextContent?.elements.orEmpty())
    val prevImages = rememberPageImages(prevContent?.elements.orEmpty(), findResource, 768)
    val nextImages = rememberPageImages(nextContent?.elements.orEmpty(), findResource, 768)
    // 相邻真实页的静态渲染预置：翻页拖拽时直接绘制；渲染层按笔画 id 缓存，重复 prepare 开销很小。
    val prevPreparedStrokes = remember(prevNeighbor) {
        runCatching {
            inkRenderer.prepare(
                (prevNeighbor as? EditorNeighbor.Page)?.content?.elements
                    .orEmpty().filterIsInstance<StrokeElement>(),
            )
        }.getOrDefault(emptyList())
    }
    val nextPreparedStrokes = remember(nextNeighbor) {
        runCatching {
            inkRenderer.prepare(
                (nextNeighbor as? EditorNeighbor.Page)?.content?.elements
                    .orEmpty().filterIsInstance<StrokeElement>(),
            )
        }.getOrDefault(emptyList())
    }
    val wetBrush = remember(activeBrushId, activeColor, activeWidth, tool, pressureSensitivity, inkingEnabled) {
        if (tool == EditorTool.PEN && inkingEnabled) {
            createInkBrush(
                brushId = activeBrushId,
                argb = activeColor,
                size = activeWidth.toFloat(),
                pressureSensitivity = pressureSensitivity,
            )
        } else {
            null
        }
    }
    val currentWetBrush by rememberUpdatedState(wetBrush)
    // 透明背景的页面以半透明的主题底色显示：跟随主题色相的同时透出桌面，比实底更通透；
    // 导出仍为真透明，由 PageRenderEngine 负责。
    val transparentPageColor = MaterialTheme.colorScheme.surface.copy(alpha = TRANSPARENT_PAGE_FILL_ALPHA)
    // 连续纸面只需遮住外沿，滚动时页缝移动不需要重建湿墨遮罩。
    val paperTop = transform.pageRect.top.coerceAtLeast(0f)
    val paperBottom = viewport.slots.last().transform.pageRect.bottom.coerceAtMost(canvasSize.height.toFloat())
    val paperLeft = transform.pageRect.left
    val paperRight = transform.pageRect.right
    val maskPath = remember(canvasSize, paperLeft, paperRight, paperTop, paperBottom) {
        Path().apply {
            val width = canvasSize.width.toFloat()
            val height = canvasSize.height.toFloat()
            fun mask(left: Float, top: Float, right: Float, bottom: Float) {
                if (right > left && bottom > top) addRect(Rect(left, top, right, bottom))
            }
            mask(0f, 0f, width, paperTop)
            mask(0f, paperTop, paperLeft, paperBottom)
            mask(paperRight, paperTop, width, paperBottom)
            mask(0f, paperBottom, width, height)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .clipToBounds()
            .background(LocalHandwriteColors.current.canvasDesk)
            .onSizeChanged { canvasSize = it },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .clipToBounds()
                .then(gestureModifier)
                .then(if (draft != null && draftPage != null) {
                    Modifier.graphicsLayer { translationY = -draft.lift(draftPage) }
                } else Modifier)
                .then(sideButtonWatcherModifier),
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val drag = pageDragPx
                val slideStep = pageExtent() + gapPx
                // 相邻页按落位后的单页布局渲染，待添加页由按钮层跟随同一位移。
                clipRect(0f, 0f, size.width, size.height) {
                    val neighbor = when {
                        drag > 0.5f -> prevNeighborState
                        drag < -0.5f -> nextNeighborState
                        else -> null
                    }
                    if (neighbor is EditorNeighbor.Page || neighbor is EditorNeighbor.Blank) {
                        val content = (neighbor as? EditorNeighbor.Page)?.content
                        val neighborOffset = drag - sign(drag) * slideStep
                        val neighborTransform = CanvasPageTransform.create(
                            canvasSize,
                            content?.page?.size ?: pageSize,
                            currentZoom / 100f,
                            Offset.Zero,
                        )
                        val offset = turnOffset(neighborOffset)
                        withTransform({ translate(offset.x, offset.y) }) {
                            drawPaperLayer(
                                renderer = inkRenderer,
                                rect = neighborTransform.pageRect,
                                background = content?.page?.background ?: background,
                                scale = neighborTransform.scale,
                                transparentFillColor = transparentPageColor,
                                assetImage = if (drag > 0.5f) prevBackground else nextBackground,
                                texts = if (drag > 0.5f) prevTexts else nextTexts,
                                images = if (drag > 0.5f) prevImages else nextImages,
                                preparedStrokes = if (drag > 0.5f) prevPreparedStrokes else nextPreparedStrokes,
                            )
                        }
                    }
                    // 待添加虚拟页没有纸面图层：桌面底色直接可见，只有按钮层提供操作入口。
                    if (surface !is EditorSurface.PendingAdd) {
                        val offset = turnOffset(drag)
                        withTransform({ translate(offset.x, offset.y) }) {
                            for (paper in papers) {
                                drawPaperLayer(
                                    renderer = inkRenderer,
                                    rect = paper.slot.transform.pageRect,
                                    background = paper.background,
                                    scale = transform.scale,
                                    transparentFillColor = transparentPageColor,
                                    assetImage = paper.image,
                                    images = paper.images,
                                    texts = paper.texts,
                                    selection = lasso,
                                    draft = draft?.takeIf { it.matches(paper.slot) },
                                    pixelTrails = pixelTrails,
                                    pageId = paper.slot.pageId,
                                    movingIds = movingIds,
                                    movingStrokes = paper.moving,
                                    offset = lasso.offset,
                                    preparedStrokes = paper.prepared,
                                    continuousTop = if (infinite) {
                                        paper.slot.index.toLong() * pageSize.height
                                    } else null,
                                )
                            }
                        }
                    }
                }
            }
            Canvas(Modifier.fillMaxSize()) {
                if (pendingStrokes.isEmpty()) return@Canvas
                val pending = pendingStrokes.groupBy(PendingInk::originIndex, PendingInk::stroke)
                for (slot in viewport.slots) {
                    val rect = slot.transform.pageRect
                    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
                        pending.forEach { (index, strokes) ->
                            val top = transform.pageRect.top + (index - viewport.first.index) * viewport.stepPx
                            inkRenderer.drawInProgress(
                                this, strokes, transform.scale, rect.left, top,
                            )
                        }
                    }
                }
            }
            InProgressStrokes(
                defaultBrush = wetBrush,
                nextBrush = { currentWetBrush },
                pointerEventToWorldTransform = pointerEventToLogicalTransform,
                maskPath = maskPath,
                onStrokesFinished = { completed ->
                    pendingStrokes = pendingStrokes + completed.map { PendingInk(it, viewport.first.index) }
                    val pageInk = completed.flatMap(viewport::pageInk)
                    val removeCompletedFromPending = {
                        pendingStrokes = pendingStrokes.filterNot { pending ->
                            completed.any { it === pending.stroke }
                        }
                    }
                    if (pageInk.isNotEmpty()) {
                        if (infinite && scroll == null) scroll = viewport.position
                        strokesCallback(pageInk, removeCompletedFromPending)
                    } else {
                        removeCompletedFromPending()
                    }
                },
            )
        // 像素橡皮光标：圆盘直径即逻辑橡皮大小，随缩放同步，采用柔和扁平圆环与反差外衬以便在任意纸色上清晰对准。
        val eraserCursorColor = MaterialTheme.colorScheme.primary
        val eraserCursorHaloColor = MaterialTheme.colorScheme.surface
        Canvas(Modifier.fillMaxSize()) {
            pixelEraseCursor?.let { position ->
                val radius = (eraserSize / 2f) * transform.scale
                drawCutePixelEraserCircle(
                    center = position,
                    radiusPx = radius,
                    accentColor = eraserCursorColor,
                    haloColor = eraserCursorHaloColor,
                )
            }
        }
        // 待添加虚拟页按钮层：放在手势容器内部，保证父容器 PointerEventPass.Initial 能拦截
        // 从卡片区域发起的返回手势，同时点击不越过 touchSlop 时子按钮仍可正常触发。
        if (pendingAddButtonsVisible) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .offset {
                            val drag = pageDragPx
                            val shift = if (currentSurface is EditorSurface.PendingAdd) {
                                drag
                            } else {
                                drag + pageExtent() + gapPx
                            }
                            val offset = turnOffset(shift)
                            IntOffset(offset.x.roundToInt(), offset.y.roundToInt())
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    pendingAddPageContent()
                }
            }
        }
        }
        if (scrollbar != null) {
            val thumb = scrollbar.thumb
            val color = MaterialTheme.colorScheme.onSurface
            val outline = MaterialTheme.colorScheme.surface
            AnimatedVisibility(
                visible = scrollbarVisible,
                enter = fadeIn(tween(80)),
                exit = fadeOut(tween(180)),
            ) {
                Canvas(Modifier.fillMaxSize()) {
                    val start = Offset(thumb.center.x, thumb.top + thumb.width / 2)
                    val end = Offset(thumb.center.x, thumb.bottom - thumb.width / 2)
                    drawLine(outline.copy(alpha = 0.7f), start, end, thumb.width + 2.dp.toPx(), StrokeCap.Round)
                    drawLine(color.copy(alpha = 0.55f), start, end, thumb.width, StrokeCap.Round)
                }
            }
        }
        ZoomControlsOverlay(
            // 待添加虚拟页固定 100% 渲染：缩放控件在那里没有意义。
            visible = zoomControlsVisible && !zoomLocked && surface !is EditorSurface.PendingAdd,
            zoomPercent = zoomPercent,
            onZoomOut = {
                keepZoomControlsVisible()
                zoomCallback((currentZoom - ZOOM_BUTTON_STEP).coerceAtLeast(MIN_ZOOM_PERCENT))
            },
            onZoomIn = {
                keepZoomControlsVisible()
                zoomCallback((currentZoom + ZOOM_BUTTON_STEP).coerceAtMost(MAX_ZOOM_PERCENT))
            },
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 16.dp, end = 16.dp),
        )

        if (selecting) lasso.Overlay(editCallback, ::elementsFor)
        if (draft != null && !draft.saving) {
            TextInput(draft, draftPage) {
                // 等待写入时保留最后一次排版，避免编辑结束后短暂显示旧文字。
                if (!draft.saving) {
                    draft.saving = true
                    onSaveText(draft, draft.value.text) {
                        if (lasso.draft === draft) lasso.draft = null
                    }
                }
            }
        }
        PageIndicatorPill(
            visible = draft == null && lasso.selection == null && !blankTail && pageIndicatorVisible && (pageCount > 0 || surface is EditorSurface.PendingAdd),
            isPendingAdd = surface is EditorSurface.PendingAdd,
            pageIndex = pageIndex,
            pageCount = pageCount,
            onClick = onOpenPages,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 14.dp),
        )
    }
}

private const val LOG_TAG = "HandwriteCanvas"

// 缩放范围由手势与工具栏按钮共用；编辑器 ViewModel 的 setZoom 也引用这两个常量。
internal const val MIN_ZOOM_PERCENT = 75
internal const val MAX_ZOOM_PERCENT = 400

// 透明页面填充的主题色不透明度：过低会与桌面混淆，过高则失去通透感。
internal const val TRANSPARENT_PAGE_FILL_ALPHA = 0.45f

// 光标和擦除轨迹均使用页面逻辑直径。
internal const val MIN_ERASER_SIZE = 200
internal const val MAX_ERASER_SIZE = 5_000
internal const val DEFAULT_ERASER_SIZE = 600

// 纵横翻页使用相同的松手阈值和落位时间。
internal const val PAGE_SWIPE_COMMIT_THRESHOLD_DP = 96
internal const val PAGE_SWIPE_SETTLE_MILLIS = 160

// 没有目标页时的橡皮筋阻尼系数。
internal const val PAGE_DRAG_DEAD_END_FACTOR = 0.25f

// 翻页手势回调方向常量：待添加虚拟页作为普通翻页目标参与 NEXT。
internal const val SWIPE_NAVIGATE_PREV = -1
internal const val SWIPE_NAVIGATE_NEXT = 1

// 沿翻页轴平移到边界后多出的位移。
internal fun pageDragOverscroll(delta: Float, pan: Float, panLimit: Float): Float = when {
    delta > 0f -> maxOf(delta - (panLimit - pan).coerceAtLeast(0f), 0f)
    delta < 0f -> minOf(delta + (panLimit + pan).coerceAtLeast(0f), 0f)
    else -> 0f
}

// 翻页拖拽时相邻页与当前页的间距。
internal const val NEIGHBOR_PAGE_GAP_DP = 14

// 画布、翻页预览和缩略图共用纸面、图片、笔迹的绘制顺序。
internal fun DrawScope.drawPaperLayer(
    renderer: InkDocumentRenderer,
    rect: Rect,
    background: PageBackground,
    scale: Float,
    transparentFillColor: Color,
    assetImage: ImageBitmap?,
    preparedStrokes: List<PreparedStroke>,
    continuousTop: Long? = null,
    images: List<PageImage> = emptyList(),
    texts: List<PageText> = emptyList(),
    selection: LassoState? = null,
    draft: TextDraft? = null,
    pageId: PageId? = null,
    pixelTrails: List<PixelTrail> = emptyList(),
    movingIds: Set<ElementId> = emptySet(),
    movingStrokes: List<PreparedStroke> = emptyList(),
    offset: Offset = Offset.Zero,
) {
    val fill = background.baseColor(transparentFillColor)
    if (continuousTop == null) {
        drawRect(fill, topLeft = rect.topLeft, size = rect.size)
    } else {
        // 让相邻纸面共享整数像素边界，避免抗锯齿透出桌面底色。
        val top = rect.top.roundToInt()
        drawRect(fill, Offset(rect.left, top.toFloat()), Size(rect.width, (rect.bottom.roundToInt() - top).toFloat()))
    }
    // 页底 3px 阴影：整页阴影会透过半透明填充使页面发灰，只保留底边一条。
    if (continuousTop == null) {
        drawRect(
            Color(0x26000000),
            topLeft = Offset(rect.left, rect.bottom),
            size = Size(rect.width, 3f),
        )
    }
    clipRect(rect.left, rect.top, rect.right, rect.bottom) {
        when (background) {
            is PageBackground.Pattern -> drawPattern(background, rect, scale, continuousTop)
            is PageBackground.Asset -> assetImage?.let { image ->
                val assetScale = background.transform.scalePermille / 1_000f
                val translation = Offset(
                    background.transform.translation.x * scale,
                    background.transform.translation.y * scale,
                )
                withTransform({
                    translate(translation.x, translation.y)
                    rotate(background.transform.rotationMilliDegrees / 1_000f, rect.center)
                    scale(assetScale, assetScale, rect.center)
                }) {
                    drawImage(
                        image = image,
                        dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                        dstSize = IntSize(rect.width.roundToInt(), rect.height.roundToInt()),
                    )
                }
            }
            else -> Unit
        }
        drawObjects(images, texts, rect.topLeft, scale, selection, movingIds, offset, draft)
        val canvas = drawContext.canvas.nativeCanvas
        canvas.withSave {
            if (pageId != null) pixelTrails.forEach { it.clip(canvas, pageId, rect.topLeft, scale) }
            renderer.draw(this@drawPaperLayer, preparedStrokes, scale, rect.left, rect.top)
            renderer.draw(this@drawPaperLayer, movingStrokes, scale, rect.left + offset.x, rect.top + offset.y)
        }
    }
}

private const val FLING_PAUSE_MILLIS = 80L
private const val ZOOM_BUTTON_STEP = 25
private const val ZOOM_CONTROLS_HIDE_DELAY_MILLIS = 1_800L
private const val SCROLLBAR_HIDE_DELAY_MILLIS = 1_000L
private const val PAGE_INDICATOR_HIDE_DELAY_MILLIS = 1_800L

// 双指手势模式：判定锁定前平移与缩放都不生效，锁定后互斥到手势结束。
internal enum class TwoFingerGestureMode { PAN, ZOOM }

// 以手势起点为基准判定双指意图：缩放看总 span 相对起点的变化比例，平移看质心累计
// 位移；先到阈值者锁定模式。已锁定时保持不变，防止捏合与拖动互相串扰。
internal fun resolveTwoFingerGestureMode(
    current: TwoFingerGestureMode?,
    initialSpan: Float,
    span: Float,
    accumulatedPanPx: Float,
    panSlopPx: Float,
): TwoFingerGestureMode? {
    if (current != null) return current
    if (initialSpan > 0f && abs(span / initialSpan - 1f) >= ZOOM_MODE_LOCK_SCALE_DELTA) {
        return TwoFingerGestureMode.ZOOM
    }
    if (accumulatedPanPx >= panSlopPx) return TwoFingerGestureMode.PAN
    return null
}

// 模式判定阈值：span 相对起点的总变化比例（3%）判为缩放；质心累计位移的触控斜率判为平移。
private const val ZOOM_MODE_LOCK_SCALE_DELTA = 0.03f
internal const val PAN_MODE_SLOP_DP = 10

@Composable
private fun ZoomControlsOverlay(
    visible: Boolean,
    zoomPercent: Int,
    onZoomOut: () -> Unit,
    onZoomIn: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.96f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            shape = RoundedCornerShape(24.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center,
                modifier = Modifier.height(48.dp).padding(horizontal = 4.dp),
            ) {
                CuteFlatIconButton(
                    onClick = onZoomOut,
                    enabled = zoomPercent > MIN_ZOOM_PERCENT,
                    icon = HandwriteIcons.Remove,
                    contentDescription = stringResource(R.string.editor_zoom_out),
                    iconSize = 20.dp,
                )
                Text(
                    text = "$zoomPercent%",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.width(64.dp),
                )
                CuteFlatIconButton(
                    onClick = onZoomIn,
                    enabled = zoomPercent < MAX_ZOOM_PERCENT,
                    icon = HandwriteIcons.Add,
                    contentDescription = stringResource(R.string.editor_zoom_in),
                    iconSize = 20.dp,
                )
            }
        }
    }
}

@Composable
private fun PageIndicatorPill(
    visible: Boolean,
    isPendingAdd: Boolean,
    pageIndex: Int?,
    pageCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    AnimatedVisibility(
        visible = visible,
        modifier = modifier,
        enter = fadeIn(),
        exit = fadeOut(),
    ) {
        val label = when {
            isPendingAdd -> stringResource(R.string.editor_new_page)
            pageIndex != null && pageCount > 0 -> stringResource(R.string.editor_page_indicator_fraction, pageIndex + 1, pageCount)
            else -> ""
        }
        if (label.isNotEmpty()) {
            Surface(
                onClick = onClick,
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceContainerLowest.copy(alpha = 0.96f),
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f)),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                ) {
                    HandwriteIcon(
                        imageVector = HandwriteIcons.PageManager,
                        contentDescription = if (!isPendingAdd && pageIndex != null) {
                            stringResource(R.string.editor_page_indicator_open_pages, pageIndex + 1, pageCount)
                        } else {
                            label
                        },
                        size = 15.dp,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelLarge,
                    )
                }
            }
        }
    }
}

// 手指是否承担单指导航（平移/翻页）：手写笔模式下手指与鼠标导航，笔尖书写；
// 待添加虚拟页等不可书写面上任何指针都是导航指针。
internal fun isSingleFingerNavigationPointer(
    inkingEnabled: Boolean,
    inputMode: InputMode,
    pointerType: PointerType,
    rawToolType: Int?,
): Boolean = !inkingEnabled || (
    inputMode == InputMode.STYLUS &&
        pointerType != PointerType.Stylus &&
        pointerType != PointerType.Eraser &&
        rawToolType != MotionEvent.TOOL_TYPE_STYLUS &&
        rawToolType != MotionEvent.TOOL_TYPE_ERASER
    )

internal fun isPointerContactActive(pressed: Boolean, previousPressed: Boolean): Boolean =
    pressed || previousPressed

// 纸外采样只用于保持笔形，笔尖完全在纸外时不参与橡皮命中。
private fun LogicalSize.intersectsDisk(point: LogicalPoint, radius: Float): Boolean {
    val dx = (point.x - point.x.coerceIn(0, width)).toFloat()
    val dy = (point.y - point.y.coerceIn(0, height)).toFloat()
    return dx * dx + dy * dy <= radius * radius
}

// 临时橡皮只跟随手写笔侧键位；系统返回等交互会终结指针事件流，侧键释放事件可能不再
// 送达，悬停退出与取消事件必须强制复位，避免工具栏停留在橡皮高亮上。
internal fun isTemporaryEraserEvent(
    sideButtonAction: SideButtonAction,
    actionMasked: Int?,
    buttonState: Int,
): Boolean {
    if (sideButtonAction != SideButtonAction.TEMPORARY_ERASER) return false
    if (actionMasked == null || actionMasked == MotionEvent.ACTION_HOVER_EXIT ||
        actionMasked == MotionEvent.ACTION_CANCEL
    ) {
        return false
    }
    return buttonState.and(
        MotionEvent.BUTTON_STYLUS_PRIMARY or MotionEvent.BUTTON_STYLUS_SECONDARY,
    ) != 0
}

internal data class CanvasPageTransform(
    val pageSize: LogicalSize,
    val scale: Float,
    val pageRect: Rect,
    val panLimit: Offset,
) {
    fun clampPan(pan: Offset): Offset = Offset(
        pan.x.coerceIn(-panLimit.x, panLimit.x),
        pan.y.coerceIn(-panLimit.y, panLimit.y),
    )

    fun toLogical(point: Offset): LogicalPoint = LogicalPoint(
        ((point.x - pageRect.left) / scale).roundToInt(),
        ((point.y - pageRect.top) / scale).roundToInt(),
    )

    fun pointerEventToLogicalTransform(): Matrix = Matrix().apply {
        this[0, 0] = 1f / scale
        this[1, 1] = 1f / scale
        this[3, 0] = -pageRect.left / scale
        this[3, 1] = -pageRect.top / scale
    }

    companion object {
        fun create(canvas: IntSize, page: LogicalSize, zoom: Float, pan: Offset): CanvasPageTransform {
            if (canvas.width == 0 || canvas.height == 0) {
                return CanvasPageTransform(page, 1f, Rect.Zero, Offset.Zero)
            }
            // 不留边距：100% 时页面边缘直接贴合屏幕，锁定屏幕比例后可铺满整个绘图区。
            val fit = minOf(
                canvas.width / page.width.toFloat(),
                canvas.height / page.height.toFloat(),
            ).coerceAtLeast(0.0001f)
            val scale = fit * zoom
            val width = page.width * scale
            val height = page.height * scale
            val overflowX = ((width - canvas.width) / 2f).coerceAtLeast(0f)
            val overflowY = ((height - canvas.height) / 2f).coerceAtLeast(0f)
            val left = (canvas.width - width) / 2f + pan.x.coerceIn(-overflowX, overflowX)
            val top = (canvas.height - height) / 2f + pan.y.coerceIn(-overflowY, overflowY)
            return CanvasPageTransform(
                pageSize = page,
                scale = scale,
                pageRect = Rect(left, top, left + width, top + height),
                panLimit = Offset(overflowX, overflowY),
            )
        }
    }
}

// 透明底（含透明底叠加样式的 Pattern）在画布上以主题底色显示，与周边界面保持一致；
// 画布所见与导出不同：导出保持真透明，由 PageRenderEngine 负责。
internal fun PageBackground.baseColor(transparentFallback: Color): Color = when (this) {
    is PageBackground.Solid -> Color(argb)
    PageBackground.Transparent -> transparentFallback
    is PageBackground.Pattern -> if (baseArgb == PageBackground.TRANSPARENT) transparentFallback else Color(baseArgb)
    is PageBackground.Asset -> Color.White
}

internal fun androidx.compose.ui.graphics.drawscope.DrawScope.drawPattern(
    pattern: PageBackground.Pattern,
    page: Rect,
    scale: Float,
    continuousTop: Long? = null,
) {
    val color = Color(0x2E5C6470)
    val step = PagePattern.LOGICAL_SPACING * scale
    var y = page.top + PagePattern.firstLineOffset(continuousTop ?: 0L) * scale
    while (y < page.bottom) {
        drawLine(color, Offset(page.left, y), Offset(page.right, y), strokeWidth = 1f)
        y += step
    }
    if (pattern.type == PatternType.GRID) {
        var x = page.left + step
        while (x < page.right) {
            drawLine(color, Offset(x, page.top), Offset(x, page.bottom), strokeWidth = 1f)
            x += step
        }
    }
}
