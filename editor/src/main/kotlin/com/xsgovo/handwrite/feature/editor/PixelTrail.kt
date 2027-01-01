package com.xsgovo.handwrite.feature.editor

import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Path
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.xsgovo.handwrite.core.model.ErasePath
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.rendering.EraserOutline

internal class PixelTrail(private val diameter: Int) {
    private val paths = mutableMapOf<PageId, Segment>()
    private var revision by mutableIntStateOf(0)
    var finished = false
        private set

    fun append(id: PageId, point: LogicalPoint) {
        val segment = paths.getOrPut(id) { Segment(EraserOutline(diameter)) }
        if (point == segment.points.lastOrNull()) return
        segment.points += point
        segment.outline.append(point.x.toFloat(), point.y.toFloat())
        revision++
    }

    fun snapshot(): Map<PageId, ErasePath> {
        finished = true
        return paths.mapValues { ErasePath(diameter, it.value.points.toList()) }
    }

    fun clip(canvas: Canvas, id: PageId, origin: Offset, scale: Float) {
        if (revision == 0) return
        val segment = paths[id] ?: return
        segment.matrix.setScale(scale, scale)
        segment.matrix.postTranslate(origin.x, origin.y)
        segment.outline.path().transform(segment.matrix, segment.screen)
        canvas.clipOutPath(segment.screen)
    }

    private class Segment(val outline: EraserOutline) {
        val points = mutableListOf<LogicalPoint>()
        val matrix = Matrix()
        val screen = Path()
    }
}
