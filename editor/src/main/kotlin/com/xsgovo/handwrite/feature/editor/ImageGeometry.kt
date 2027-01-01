package com.xsgovo.handwrite.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.model.LogicalRect
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal fun Offset.rotated(degrees: Float): Offset {
    val radians = Math.toRadians(degrees.toDouble())
    val c = cos(radians).toFloat()
    val s = sin(radians).toFloat()
    return Offset(c * x - s * y, s * x + c * y)
}

internal fun ImageElement.screenRect(transform: CanvasPageTransform): Rect = with(bounds) {
    val origin = transform.pageRect.topLeft
    Rect(origin + Offset(left.toFloat(), top.toFloat()) * transform.scale,
        origin + Offset(right.toFloat(), bottom.toFloat()) * transform.scale)
}

internal fun Rect.rotatedBounds(angle: Float): Rect {
    val a = Offset(width / 2, height / 2).rotated(angle)
    val b = Offset(width / 2, -height / 2).rotated(angle)
    val extent = Offset(maxOf(abs(a.x), abs(b.x)), maxOf(abs(a.y), abs(b.y)))
    return Rect(center - extent, center + extent)
}

internal data class ObjectFrame(val rect: Rect, val angle: Float) {
    val bounds get() = rect.rotatedBounds(angle)

    fun local(point: Offset) = rect.center + (point - rect.center).rotated(-angle)
    fun contains(point: Offset, padding: Float) = rect.inflate(padding).contains(local(point))

    fun handles(size: IntSize, radius: Float, fixedSide: Int? = null): ObjectHandles {
        // 短文字也要为中间的移动、双击区域留出空间。
        val half = Offset(maxOf(rect.width / 2, radius), maxOf(rect.height / 2, radius))
        val box = Rect(rect.center - half, rect.center + half)
        fun world(point: Offset) = rect.center + (point - rect.center).rotated(angle)
        val corners = box.corners().map(::world)
        val sides = listOf(box.centerRight, box.centerLeft, box.bottomCenter, box.topCenter)
        val buttons = sides.map { side ->
            val axis = side - box.center
            world(side) to world(side + axis * (2.2f * radius / axis.getDistance()))
        }
        fun clearance(p: Offset) = minOf(p.x, size.width - p.x, p.y, size.height - p.y)
        val top = bounds.top
        val side = fixedSide ?: buttons.indices.firstOrNull {
            val point = buttons[it].second
            clearance(point) >= radius && point.y >= top
        } ?: buttons.indices.maxBy { clearance(buttons[it].second) }
        val (base, button) = buttons[side]
        return ObjectHandles(box, corners, base, button, radius, side)
    }
}

internal data class ObjectHandles(
    val box: Rect, val corners: List<Offset>, val base: Offset, val button: Offset, val radius: Float, val side: Int,
) {
    fun hit(point: Offset): Int? {
        if ((point - button).getDistance() <= radius) return ROTATE
        return corners.indices.minBy { (corners[it] - point).getDistanceSquared() }
            .takeIf { (corners[it] - point).getDistance() <= radius }
    }
}

private const val ROTATE = 4

internal fun PageElement.frame(transform: CanvasPageTransform): ObjectFrame? = when (this) {
    is ImageElement -> ObjectFrame(screenRect(transform), rotation)
    is TextElement -> ObjectFrame(screenRect(transform), rotation)
    else -> null
}

internal class ObjectDrag(
    private val frame: ObjectFrame, private val handle: Int, private val down: Offset,
) {
    private val rect = frame.rect
    private val diagonal = if (handle == ROTATE) Offset.Zero
        else (rect.corners()[handle] - rect.center).rotated(frame.angle) * 2f
    private val pivot = rect.center - diagonal / 2f

    fun update(point: Offset, page: Rect): ObjectFrame {
        if (handle == ROTATE) {
            fun angle(at: Offset) = atan2(at.y - rect.center.y, at.x - rect.center.x)
            if ((point - rect.center).getDistance() < 1f) return frame
            val delta = Math.toDegrees((angle(point) - angle(down)).toDouble()).toFloat()
            return frame.copy(angle = (frame.angle + delta) % 360f)
        }
        // 将位移投影到原对角线。按下位置不必刚好落在手柄中心。
        val move = point - down
        val scale = 1f + (move.x * diagonal.x + move.y * diagonal.y) / diagonal.getDistanceSquared()
        val bounds = frame.bounds
        fun limit(start: Float, end: Float, edge: Float) = if (end - start > 0.001f) (edge - start) / (end - start)
            else Float.POSITIVE_INFINITY
        val maximum = minOf(
            limit(pivot.x, bounds.right, page.right), limit(-pivot.x, -bounds.left, -page.left),
            limit(pivot.y, bounds.bottom, page.bottom), limit(-pivot.y, -bounds.top, -page.top),
        ).coerceAtLeast(1f)
        // 单个字的初始尺寸小于页面宽度的 4%，缩放下限与手柄触摸范围分开。
        val minimum = minOf(1f, 0.005f * page.minDimension / maxOf(rect.width, rect.height))
        val factor = scale.coerceIn(minimum, maximum)
        val center = pivot + diagonal * (factor / 2f)
        val half = Offset(rect.width, rect.height) * (factor / 2f)
        return frame.copy(rect = Rect(center - half, center + half))
    }

    fun place(element: PageElement, result: ObjectFrame, page: CanvasPageTransform): PageElement = when (element) {
        is ImageElement -> element.copy(
            rotation = result.angle,
            bounds = if (handle == ROTATE) element.bounds else
                page.logicalRect(result.rect.center, Offset(result.rect.width, result.rect.height) / 2f),
        )
        is TextElement -> if (handle == ROTATE) element.copy(rotation = result.angle) else element.copy(
            origin = page.toLogical(result.rect.topLeft), scale = element.scale * (result.rect.height / rect.height),
        )
        else -> error("Unsupported transform")
    }
}

private fun CanvasPageTransform.logicalRect(center: Offset, half: Offset): LogicalRect {
    val a = toLogical(center - half)
    val b = toLogical(center + half)
    return LogicalRect(a.x, a.y, maxOf(a.x + 1, b.x), maxOf(a.y + 1, b.y))
}

/** 裁剪框在未旋转的图片坐标中编辑，保存时把中心沿图片自身的轴平移。 */
internal fun ImageElement.cropped(transform: CanvasPageTransform, frame: Rect): ImageElement {
    val base = screenRect(transform)
    val center = base.center + (frame.center - base.center).rotated(rotation)
    val source = crop
    fun x(value: Float) = source.left + ((value - base.left) / base.width * (source.right - source.left)).roundToInt()
    fun y(value: Float) = source.top + ((value - base.top) / base.height * (source.bottom - source.top)).roundToInt()
    val left = x(frame.left).coerceIn(source.left, source.right - 1)
    val top = y(frame.top).coerceIn(source.top, source.bottom - 1)
    return copy(
        crop = LogicalRect(left, top, x(frame.right).coerceIn(left + 1, source.right),
            y(frame.bottom).coerceIn(top + 1, source.bottom)),
        bounds = transform.logicalRect(center, Offset(frame.width, frame.height) / 2f),
    )
}

internal fun Rect.adjustCorner(corner: Int, point: Offset, base: Rect): Rect {
    val minWidth = base.width * 0.05f
    val minHeight = base.height * 0.05f
    val fromLeft = corner == 0 || corner == 3
    val fromTop = corner < 2
    return Rect(
        if (fromLeft) point.x.coerceIn(base.left, (right - minWidth).coerceAtLeast(base.left)) else left,
        if (fromTop) point.y.coerceIn(base.top, (bottom - minHeight).coerceAtLeast(base.top)) else top,
        if (fromLeft) right else point.x.coerceIn((left + minWidth).coerceAtMost(base.right), base.right),
        if (fromTop) bottom else point.y.coerceIn((top + minHeight).coerceAtMost(base.bottom), base.bottom),
    )
}

internal fun Rect.corners() = listOf(topLeft, topRight, bottomRight, bottomLeft)
