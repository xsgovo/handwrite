package com.xsgovo.handwrite.feature.editor

import android.graphics.Region
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asAndroidPath
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.LogicalRect
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.StrokeElement
import com.xsgovo.handwrite.core.model.TextElement
import kotlin.math.roundToInt

internal data class SelectionEdit(val before: List<PageElement>, val after: List<PageElement>)
internal typealias EditSelection = (SelectionEdit, (Boolean) -> Unit) -> Unit
internal typealias ElementsFor = (CanvasSlot) -> List<PageElement>

private fun PageElement.translated(delta: LogicalPoint): PageElement {
    fun move(p: LogicalPoint) = LogicalPoint(p.x + delta.x, p.y + delta.y)
    return when (this) {
        is StrokeElement -> copy(samples = samples.map { it.copy(point = move(it.point)) },
            erasures = erasures.map { path -> path.copy(points = path.points.map(::move)) })
        is TextElement -> copy(origin = move(origin))
        is ImageElement -> copy(bounds = LogicalRect(
            bounds.left + delta.x, bounds.top + delta.y, bounds.right + delta.x, bounds.bottom + delta.y,
        ))
        else -> error("Unsupported selection")
    }
}

internal data class LassoSelection(val elements: List<PageElement>, val bounds: Rect) {
    val ids = elements.mapTo(mutableSetOf(), PageElement::id)
    val image get() = elements.singleOrNull() as? ImageElement
    val text get() = elements.singleOrNull() as? TextElement
}

internal class LassoState(private val pointer: Boolean) {
    var selection by mutableStateOf<LassoSelection?>(null)
        private set
    var offset by mutableStateOf(Offset.Zero)
        private set
    var slot by mutableStateOf<CanvasSlot?>(null)
        private set
    var moving by mutableStateOf(false)
        private set
    var crop by mutableStateOf<Rect?>(null)
        private set
    var draft by mutableStateOf<TextDraft?>(null)
    var pending by mutableStateOf<SelectionEdit?>(null)
        private set
    private var changedImage by mutableStateOf<ImageElement?>(null)
    private var pinch: Pinch? = null
    private var canTransform = false
    private var corner = -1
    private var origin = Offset.Zero
    private var lastTap: Offset? = null
    private var lastTapTime = 0L
    private var tapTime = 0L
    private var doubleTap = false
    private var tapColor = 0
    val path = Path()
    var lastPoint by mutableStateOf<Offset?>(null)
        private set
    val transforming get() = pinch != null
    val movingIds get() = if (moving) selection?.ids.orEmpty() else emptySet()

    fun clear() {
        selection = null
        slot = null
        offset = Offset.Zero
        moving = false
        lastPoint = null
        crop = null
        corner = -1
        pinch = null
        canTransform = false
        changedImage = null
        path.reset()
        lastTap = null
    }

    fun preview(image: ImageElement): ImageElement = changedImage?.takeIf { it.id == image.id }
        ?: pending?.after?.firstOrNull { it.id == image.id } as? ImageElement ?: image

    // 保存期间继续绘制手势终点，收到相同的新元素后再交还给页面内容。
    private var pendingSlot: CanvasSlot? = null
    fun sync(elements: ElementsFor) {
        val edit = pending
        if (edit != null) {
            val saved = pendingSlot?.let(elements).orEmpty()
            if (edit.after.filterIsInstance<ImageElement>().all { it in saved }) pending = null
        }
        val selected = selection ?: return
        val source = slot?.let(elements).orEmpty()
        if (pending == null && !source.containsAll(selected.elements)) clear()
    }

    private fun submit(before: List<PageElement>, after: List<PageElement>, edit: EditSelection) {
        if (before == after || pending != null) return
        val change = SelectionEdit(before, after)
        val image = selection?.image
        val updated = after.filterIsInstance<ImageElement>().firstOrNull { it.id == image?.id }
        pendingSlot = slot
        if (after.any { it is ImageElement }) pending = change
        if (updated != null) {
            selection = updated.selected(requireNotNull(slot).transform)
            moving = false
            offset = Offset.Zero
        } else clear()
        edit(change) { success ->
            if (!success) {
                pending = null
                clear()
            }
        }
    }

    fun start(
        target: CanvasSlot?, point: Offset, padding: Float, elements: ElementsFor,
        time: Long, timeout: Long, color: Int,
    ) {
        if (pending != null) return
        val previous = selection
        val frame = crop
        if (frame != null) {
            val image = previous?.image ?: return
            val base = image.screenRect(requireNotNull(slot).transform)
            val local = base.center + (point - base.center).rotated(-image.rotation)
            val corners = frame.corners()
            corner = corners.indices.minBy { (corners[it] - local).getDistanceSquared() }
            return
        }
        val twice = pointer && target?.index == slot?.index && time - lastTapTime in 1..timeout &&
            lastTap?.let { (it - point).getDistance() <= padding * 4 } == true
        val same = previous != null && target?.pageId == previous.elements.first().pageId
        val keep = same && previous.bounds.inflate(padding).contains(point) &&
            (previous.image?.contains(target.transform, point, padding) ?: true)
        canTransform = keep && previous.image != null
        if (!keep) clear()
        slot = target ?: return
        origin = point
        tapTime = time
        tapColor = color
        doubleTap = twice
        if (pointer && !keep) selection = pick(elements(target), target.transform, point, padding)
        if (selection != null) {
            moving = true
        } else if (!pointer && target.pageId != null) {
            path.moveTo(point.x, point.y)
            lastPoint = point
        }
    }

    fun update(point: Offset) {
        if (pending != null) return
        val target = slot ?: return
        val page = target.transform.pageRect
        val frame = crop
        if (frame != null) {
            if (corner < 0) return
            val image = selection?.image ?: return
            val base = image.screenRect(target.transform)
            val local = base.center + (point - base.center).rotated(-image.rotation)
            crop = frame.adjustCorner(corner, local, base)
        } else if (moving) {
            val box = selection?.bounds ?: return
            val delta = point - origin
            offset = Offset(
                delta.x.coerceIn((page.left - box.left).coerceAtMost(0f), (page.right - box.right).coerceAtLeast(0f)),
                delta.y.coerceIn((page.top - box.top).coerceAtMost(0f), (page.bottom - box.bottom).coerceAtLeast(0f)),
            )
        } else if (!pointer && lastPoint != point) {
            path.lineTo(point.x, point.y)
            lastPoint = point
        }
    }

    fun finish(elements: ElementsFor, touchSlop: Float, edit: EditSelection) {
        if (pending != null || crop != null) return
        val target = slot ?: return
        val selected = selection
        when {
            moving && selected != null && offset.getDistance() > touchSlop -> {
                val distance = offset / target.transform.scale
                val delta = LogicalPoint(distance.x.roundToInt(), distance.y.roundToInt())
                submit(selected.elements, selected.elements.map { it.translated(delta) }, edit)
                lastTap = null
            }
            pointer && doubleTap -> {
                draft = target.textDraft(origin, tapColor, selected?.text)
                clear()
            }
            pointer -> {
                lastTap = origin
                lastTapTime = tapTime
            }
            !moving -> {
                path.close()
                selection = selectElements(elements(target), target.transform, path, origin, touchSlop)
            }
        }
        lastPoint = null
        moving = false
        offset = Offset.Zero
        doubleTap = false
    }

    fun transformImage(first: Offset, second: Offset): Boolean {
        val image = selection?.image ?: return false
        val target = slot ?: return false
        if (!canTransform || pending != null || crop != null) return false
        val now = Pinch(first, second)
        if (pinch == null) {
            if (!image.contains(target.transform, first, 0f) && !image.contains(target.transform, second, 0f)) return false
            pinch = now
            moving = false
            offset = Offset.Zero
            lastTap = null
        }
        changedImage = image.transform(target.transform, requireNotNull(pinch), now)
        return true
    }

    fun finishTransform(edit: EditSelection) {
        val original = selection?.image ?: return
        val changed = changedImage ?: return
        submit(listOf(original), listOf(changed), edit)
        changedImage = null
        pinch = null
    }

    fun beginCrop() {
        crop = selection?.image?.screenRect(requireNotNull(slot).transform)
        corner = -1
    }

    fun finishCrop(edit: EditSelection, accept: Boolean) {
        val image = selection?.image ?: return
        val frame = crop ?: return
        if (accept) submit(listOf(image), listOf(image.cropped(requireNotNull(slot).transform, frame)), edit)
        crop = null
    }

    fun changeLayer(other: ImageElement, edit: EditSelection) {
        val image = selection?.image ?: return
        submit(listOf(image, other), listOf(image.copy(orderKey = other.orderKey), other.copy(orderKey = image.orderKey)), edit)
    }

    fun editText() {
        val text = selection?.text ?: return
        draft = slot?.textDraft(origin, text.argb, text)
        clear()
    }
}

private fun ImageElement.selected(transform: CanvasPageTransform) =
    LassoSelection(listOf(this), screenRect(transform).rotatedBounds(rotation))

private fun pick(
    elements: List<PageElement>, transform: CanvasPageTransform, point: Offset, padding: Float,
): LassoSelection? {
    for (text in elements.filterIsInstance<TextElement>().asReversed()) {
        val box = text.screenRect(transform)
        if (box.inflate(padding).contains(point)) return LassoSelection(listOf(text), box)
    }
    val image = elements.filterIsInstance<ImageElement>().lastOrNull { it.contains(transform, point, padding) }
    if (image != null) return image.selected(transform)
    val area = Path().apply { addOval(Rect(point, padding.coerceAtLeast(6f))) }
    for (element in elements.asReversed()) {
        if (element is StrokeElement) selectElements(listOf(element), transform, area, point, 0f)?.let { return it }
    }
    return null
}

// 在屏幕坐标下生成闭合选区。图片按中心命中，也可轻点直接选取最上方的图片。
private fun selectElements(
    elements: List<PageElement>,
    transform: CanvasPageTransform,
    path: Path,
    origin: Offset,
    slop: Float,
): LassoSelection? {
    val page = transform.pageRect
    val scale = transform.scale
    val area = path.getBounds()
    if (maxOf(area.width, area.height) < slop) {
        val image = elements.filterIsInstance<ImageElement>().lastOrNull { it.contains(transform, origin, slop) } ?: return null
        return image.selected(transform)
    }
    val region = Region().apply {
        setPath(path.asAndroidPath(), Region(page.left.toInt(), page.top.toInt(), page.right.toInt(), page.bottom.toInt()))
    }
    fun inside(p: Offset) = region.contains(p.x.roundToInt(), p.y.roundToInt())
    var bounds: Rect? = null
    val selected = mutableListOf<PageElement>()
    for (element in elements) {
        val rect = when (element) {
            is ImageElement -> element.screenRect(transform).rotatedBounds(element.rotation).takeIf { inside(it.center) } ?: continue
            is TextElement -> element.screenRect(transform).takeIf { inside(it.center) } ?: continue
            is StrokeElement -> {
                var hit = false
                var left = Float.POSITIVE_INFINITY
                var top = Float.POSITIVE_INFINITY
                var right = Float.NEGATIVE_INFINITY
                var bottom = Float.NEGATIVE_INFINITY
                for (sample in element.samples) {
                    val x = page.left + sample.point.x * scale
                    val y = page.top + sample.point.y * scale
                    if (!hit && inside(Offset(x, y))) hit = true
                    left = minOf(left, x)
                    top = minOf(top, y)
                    right = maxOf(right, x)
                    bottom = maxOf(bottom, y)
                }
                if (!hit) continue
                Rect(left, top, right, bottom).inflate(element.style.width * scale / 2).intersect(page)
            }
            else -> continue
        }
        selected += element
        bounds = bounds?.let {
            Rect(minOf(it.left, rect.left), minOf(it.top, rect.top), maxOf(it.right, rect.right), maxOf(it.bottom, rect.bottom))
        } ?: rect
    }
    return bounds?.let { LassoSelection(selected, it) }
}
