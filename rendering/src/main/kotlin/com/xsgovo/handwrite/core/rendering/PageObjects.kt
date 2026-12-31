package com.xsgovo.handwrite.core.rendering

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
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
    val width = (0 until layout.lineCount).maxOf { layout.getLineRight(it) } * UNIT
    val height = layout.height * UNIT

    fun draw(canvas: Canvas) {
        val saved = canvas.save()
        canvas.translate(element.origin.x.toFloat(), element.origin.y.toFloat())
        canvas.scale(UNIT, UNIT)
        layout.draw(canvas)
        canvas.restoreToCount(saved)
    }

    private companion object { const val UNIT = 32f }
}
