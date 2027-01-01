package com.xsgovo.handwrite.core.rendering

import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.ink.geometry.MutableVec
import com.xsgovo.handwrite.core.model.ErasePath
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.StrokeElement

/** 分段封存圆头轨迹，预览只重建最后一小段，持久化后仍使用相同的轮廓。 */
class EraserOutline(diameter: Int) {
    private val paint = Paint().apply {
        style = Paint.Style.STROKE
        strokeWidth = diameter.toFloat()
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val line = Path()
    private val frozen = Path()
    private val tail = Path()
    private val result = Path()
    private var length = 0
    private var firstX = 0f
    private var firstY = 0f
    private var dirty = true

    fun append(x: Float, y: Float) {
        if (length == 0) {
            firstX = x
            firstY = y
            line.moveTo(x, y)
        } else line.lineTo(x, y)
        if (++length == 48) {
            paint.getFillPath(line, tail)
            frozen.addPath(tail)
            line.rewind()
            line.moveTo(x, y)
            length = 1
        }
        dirty = true
    }

    fun path(): Path {
        if (dirty) {
            result.set(frozen)
            if (length == 1 && frozen.isEmpty) {
                result.addCircle(firstX, firstY, paint.strokeWidth / 2f, Path.Direction.CW)
            } else if (length > 1) {
                paint.getFillPath(line, tail)
                result.addPath(tail)
            }
            dirty = false
        }
        return result
    }
}

internal fun ErasePath.outline(): Path {
    val outline = EraserOutline(diameter)
    points.forEach { outline.append(it.x.toFloat(), it.y.toFloat()) }
    return outline.path()
}

/** 在手势结束后按真实笔形判断，仅给仍有可见部分的命中笔迹添加遮罩。 */
class PixelEraser(private val erase: ErasePath, size: LogicalSize) {
    private val mask = erase.outline()
    private val area = RectF().also { mask.computeBounds(it, true) }
    private val paper = Path().apply { addRect(0f, 0f, size.width.toFloat(), size.height.toFloat(), Path.Direction.CW) }

    fun apply(stroke: StrokeElement): StrokeElement? {
        val margin = stroke.style.width.toFloat()
        var left = Float.POSITIVE_INFINITY
        var top = Float.POSITIVE_INFINITY
        var right = Float.NEGATIVE_INFINITY
        var bottom = Float.NEGATIVE_INFINITY
        stroke.samples.forEach {
            val x = it.point.x.toFloat()
            val y = it.point.y.toFloat()
            left = minOf(left, x)
            top = minOf(top, y)
            right = maxOf(right, x)
            bottom = maxOf(bottom, y)
        }
        if (!area.intersects(left - margin, top - margin, right + margin, bottom + margin)) return stroke
        val shape = toInkStroke(stroke).shape
        val visible = Path()
        val vertex = MutableVec()
        repeat(shape.getRenderGroupCount()) { group ->
            repeat(shape.getOutlineCount(group)) { outline ->
                repeat(shape.getOutlineVertexCount(group, outline)) { index ->
                    shape.populateOutlinePosition(group, outline, index, vertex)
                    if (index == 0) visible.moveTo(vertex.x, vertex.y) else visible.lineTo(vertex.x, vertex.y)
                }
                visible.close()
            }
        }
        visible.op(paper, Path.Op.INTERSECT)
        stroke.erasures.forEach { visible.op(it.outline(), Path.Op.DIFFERENCE) }
        val hit = Path()
        if (hit.op(visible, mask, Path.Op.INTERSECT) && hit.isEmpty) return stroke
        if (visible.op(mask, Path.Op.DIFFERENCE) && visible.isEmpty) return null
        return stroke.copy(erasures = stroke.erasures + erase)
    }
}
