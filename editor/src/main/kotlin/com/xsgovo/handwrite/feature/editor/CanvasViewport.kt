package com.xsgovo.handwrite.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import androidx.ink.strokes.Stroke
import androidx.ink.strokes.StrokeInput
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.StrokeSample
import com.xsgovo.handwrite.core.rendering.intersectsPage
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal data class PageInk(val index: Int, val pageId: PageId?, val samples: List<StrokeSample>)

internal data class CanvasSlot(
    val index: Int,
    val pageId: PageId?,
    val transform: CanvasPageTransform,
    val logicalTop: Int,
) {
    fun toPageInk(samples: List<StrokeSample>): PageInk {
        val local = if (logicalTop == 0) samples else samples.map {
            it.copy(point = LogicalPoint(it.point.x, it.point.y - logicalTop))
        }
        return PageInk(index, pageId, local)
    }
}

// 滚动位置以页为单位。湿墨坐标原点始终在首个可见页，长距离滚动不会降低落笔精度。
internal class CanvasViewport(
    val slots: List<CanvasSlot>,
    val position: Double,
    val stepPx: Float,
) {
    val first get() = slots.first()
    fun scrollBy(from: Double, dy: Float): Double =
        (from - dy / stepPx).coerceAtLeast(0.0)

    // 先确定纸面是否被笔形覆盖，保留完整轨迹供 Ink 重建。纸边不作为新的起笔或收笔。
    fun pageInk(stroke: Stroke): List<PageInk> {
        val touched = slots.filter { stroke.intersectsPage(it.transform.pageSize, it.logicalTop) }
        if (touched.isEmpty()) return emptyList()
        val samples = stroke.toSamples()
        if (samples.isEmpty()) return emptyList()
        return touched.map { it.toPageInk(samples) }
    }

    companion object {
        fun create(
            canvas: IntSize,
            page: LogicalSize,
            zoom: Float,
            pan: Offset,
            layout: NoteLayout,
            pages: List<PageContent>,
            activeIndex: Int?,
            activeId: PageId?,
            position: Double?,
        ): CanvasViewport {
            if (layout != NoteLayout.INFINITE || canvas.width == 0 || canvas.height == 0) {
                val transform = CanvasPageTransform.create(canvas, page, zoom, pan)
                return CanvasViewport(listOf(CanvasSlot(activeIndex ?: 0, activeId, transform, 0)), 0.0, 1f)
            }
            val scale = canvas.width.toFloat() / page.width * zoom
            val width = page.width * scale
            val height = page.height * scale
            val scroll = position ?: (activeIndex ?: 0).toDouble()
            val start = scroll.toInt()
            val end = ceil(scroll + canvas.height / height).toInt()
            val limit = ((width - canvas.width) / 2f).coerceAtLeast(0f)
            val left = (canvas.width - width) / 2f + pan.x.coerceIn(-limit, limit)
            val slots = (start until end).map { index ->
                val top = ((index - scroll) * height).toFloat()
                val rect = Rect(left, top, left + width, top + height)
                CanvasSlot(
                    index = index,
                    pageId = pages.getOrNull(index)?.page?.id ?: activeId?.takeIf { index == 0 && pages.isEmpty() },
                    transform = CanvasPageTransform(page, scale, rect, Offset(limit, 0f)),
                    logicalTop = (index - start) * page.height,
                )
            }
            return CanvasViewport(slots, scroll, height)
        }
    }
}

private fun Stroke.toSamples(): List<StrokeSample> = buildList(inputs.size) {
    val input = StrokeInput()
    repeat(inputs.size) { index ->
        inputs.populate(index, input)
        val point = LogicalPoint(input.x.roundToInt(), input.y.roundToInt())
        val elapsed = input.elapsedTimeMillis.coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
        // 只去掉坐标取整后重复的同一时刻报点。停笔时不同时间的压力仍参与笔形计算。
        val previous = lastOrNull()
        if (previous?.elapsedMillis == elapsed && previous.point == point) return@repeat
        val tilt = input.toTiltVector()
        add(
            StrokeSample(
                point = point,
                pressure = if (input.hasPressure) {
                    (input.pressure * StrokeSample.MAX_PRESSURE).roundToInt().coerceIn(0, StrokeSample.MAX_PRESSURE)
                } else {
                    StrokeSample.MAX_PRESSURE
                },
                elapsedMillis = elapsed,
                tiltX = tilt?.first,
                tiltY = tilt?.second,
            ),
        )
    }
}

private fun StrokeInput.toTiltVector(): Pair<Int, Int>? {
    if (!hasTilt || !hasOrientation) return null
    val magnitude = sin(tiltRadians)
    return (
        magnitude * cos(orientationRadians) * StrokeSample.MAX_TILT
    ).roundToInt().coerceIn(StrokeSample.MIN_TILT, StrokeSample.MAX_TILT) to (
        magnitude * sin(orientationRadians) * StrokeSample.MAX_TILT
    ).roundToInt().coerceIn(StrokeSample.MIN_TILT, StrokeSample.MAX_TILT)
}
