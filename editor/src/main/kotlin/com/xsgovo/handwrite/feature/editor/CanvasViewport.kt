package com.xsgovo.handwrite.feature.editor

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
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

internal data class CanvasScrollbar(val thumb: Rect, val pagesPerPixel: Double)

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
    val maxPosition: Double = 0.0,
) {
    val first get() = slots.first()

    fun scrollbar(canvas: IntSize, density: Density): CanvasScrollbar? = with(density) {
        if (maxPosition <= 0.0) return null
        val inset = 4.dp.toPx()
        val track = canvas.height - 2 * inset
        if (track <= 0f) return null
        val visible = canvas.height / stepPx.toDouble()
        val height = (track * visible / (maxPosition + visible)).toFloat()
            .coerceAtLeast(minOf(40.dp.toPx(), track / 2))
        val travel = track - height
        if (travel <= 0f) return null
        val top = inset + (position / maxPosition * travel).toFloat()
        val right = canvas.width - inset
        CanvasScrollbar(Rect(right - 6.dp.toPx(), top, right, top + height), maxPosition / travel)
    }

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
            // 未建档的首页也占一页。只有写入末尾预留页后才开放下一页。
            val extent = pages.size.coerceAtLeast(1) + 1
            val visible = canvas.height / height.toDouble()
            val maxPosition = (extent - visible).coerceAtLeast(0.0)
            val scroll = (position ?: (activeIndex ?: 0).toDouble()).coerceIn(0.0, maxPosition)
            val start = scroll.toInt()
            val end = ceil(scroll + visible).toInt().coerceAtMost(extent)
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
            return CanvasViewport(slots, scroll, height, maxPosition)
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
