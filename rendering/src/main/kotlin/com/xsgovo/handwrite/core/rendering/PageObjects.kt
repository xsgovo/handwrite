package com.xsgovo.handwrite.core.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.text.StaticLayout
import android.text.TextPaint
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.TextElement
import kotlin.math.roundToInt

/** 调用方已将画布变换到页面逻辑坐标。 */
fun Canvas.drawPlacedImage(image: ImageElement, bitmap: Bitmap) {
    val crop = image.crop
    fun pixel(value: Int, size: Int) = (value.toFloat() / ImageElement.CROP_UNIT * size).roundToInt()
    val left = pixel(crop.left, bitmap.width).coerceAtMost(bitmap.width - 1)
    val top = pixel(crop.top, bitmap.height).coerceAtMost(bitmap.height - 1)
    val source = Rect(left, top, pixel(crop.right, bitmap.width).coerceAtLeast(left + 1),
        pixel(crop.bottom, bitmap.height).coerceAtLeast(top + 1))
    val dest = with(image.bounds) { RectF(this.left.toFloat(), this.top.toFloat(), right.toFloat(), bottom.toFloat()) }
    val saved = save()
    rotate(image.rotation, dest.centerX(), dest.centerY())
    drawBitmap(bitmap, source, dest, imagePaint)
    restoreToCount(saved)
}

private val imagePaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

/** 用同一排版尺度确定换行和命中范围，避免缩略图和导出因像素取整改变行数。 */
class PageText(val element: TextElement) {
    private val layout = StaticLayout.Builder.obtain(
        element.text, 0, element.text.length,
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = element.argb
            textSize = element.fontSize / UNIT
        },
        (element.width / UNIT).roundToInt().coerceAtLeast(1),
    ).setIncludePad(false).build()
    private val unit = UNIT * element.scale
    val width = (0 until layout.lineCount).maxOf { layout.getLineRight(it) }.coerceAtLeast(1f) * unit
    val height = layout.height * unit

    fun offsetAt(x: Float, y: Float): Int =
        layout.getOffsetForHorizontal(layout.getLineForVertical((y / unit).toInt()), x / unit)

    fun cursorBottom(offset: Int) = layout.getLineBottom(layout.getLineForOffset(offset)) * unit

    // 变换预览只更新位置、倍率和角度，沿用已排好的各行。
    fun draw(canvas: Canvas, placement: TextElement = element, start: Int = -1, end: Int = start) {
        val saved = canvas.save()
        canvas.translate(placement.origin.x.toFloat(), placement.origin.y.toFloat())
        val ratio = placement.scale / element.scale
        canvas.rotate(placement.rotation, width * ratio / 2, height * ratio / 2)
        canvas.scale(UNIT * placement.scale, UNIT * placement.scale)
        if (start >= 0 && end != start) {
            val highlight = Path()
            layout.getSelectionPath(minOf(start, end), maxOf(start, end), highlight)
            canvas.drawPath(highlight, Paint().apply { color = 0x553B82F6 })
        }
        layout.draw(canvas)
        if (start >= 0 && start == end) {
            val line = layout.getLineForOffset(start)
            val x = layout.getPrimaryHorizontal(start)
            val cursor = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = element.argb
                strokeWidth = layout.paint.textSize / 16f
            }
            canvas.drawLine(x, layout.getLineTop(line).toFloat(), x, layout.getLineBottom(line).toFloat(), cursor)
        }
        canvas.restoreToCount(saved)
    }

    private companion object { const val UNIT = 32f }
}
