package com.xsgovo.handwrite.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import com.xsgovo.handwrite.core.model.ImageElement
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

internal fun ImageElement.contains(transform: CanvasPageTransform, point: Offset, padding: Float): Boolean {
    val rect = screenRect(transform)
    return rect.inflate(padding).contains(rect.center + (point - rect.center).rotated(-rotation))
}

internal data class Pinch(val first: Offset, val second: Offset) {
    val center = (first + second) / 2f
    private val vector = second - first
    val span = vector.getDistance().coerceAtLeast(1f)
    val angle = Math.toDegrees(atan2(vector.y, vector.x).toDouble()).toFloat()
}

internal fun ImageElement.transform(
    page: CanvasPageTransform,
    start: Pinch,
    now: Pinch,
): ImageElement {
    val rect = screenRect(page)
    val delta = now.angle - start.angle
    val angle = (rotation + delta) % 360f
    val rotated = rect.rotatedBounds(angle)
    val limit = minOf(page.pageRect.width / rotated.width, page.pageRect.height / rotated.height)
    val minScale = minOf(limit, 0.04f * page.pageRect.minDimension / maxOf(rect.width, rect.height))
    val factor = (now.span / start.span).coerceIn(minScale, limit)
    val desired = now.center + (rect.center - start.center).rotated(delta) * factor
    val roomX = ((page.pageRect.width - rotated.width * factor) / 2).coerceAtLeast(0f)
    val roomY = ((page.pageRect.height - rotated.height * factor) / 2).coerceAtLeast(0f)
    val distance = desired - page.pageRect.center
    val center = page.pageRect.center + Offset(distance.x.coerceIn(-roomX, roomX), distance.y.coerceIn(-roomY, roomY))
    val half = Offset(rect.width, rect.height) * (factor / 2f)
    return copy(rotation = angle, bounds = page.logicalRect(center, half))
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
