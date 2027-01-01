package com.xsgovo.handwrite.core.rendering

import android.graphics.Matrix
import android.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.ink.brush.Brush
import androidx.ink.brush.BrushBehavior
import androidx.ink.brush.BrushFamily
import androidx.ink.brush.BrushTip
import androidx.ink.brush.InputToolType
import androidx.ink.brush.StockBrushes
import androidx.ink.brush.behavior.EasingFunction
import androidx.ink.brush.behavior.ResponseNode
import androidx.ink.brush.behavior.SourceNode
import androidx.ink.brush.behavior.TargetNode
import androidx.ink.geometry.AffineTransform
import androidx.ink.geometry.ImmutableBox
import androidx.ink.geometry.ImmutableVec
import androidx.ink.geometry.Intersection.intersects
import androidx.ink.rendering.android.canvas.CanvasStrokeRenderer
import androidx.ink.strokes.MutableStrokeInputBatch
import androidx.ink.strokes.Stroke
import com.xsgovo.handwrite.core.model.BrushId
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.PressureSensitivity
import com.xsgovo.handwrite.core.model.StrokeElement
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

class PreparedStroke internal constructor(internal val ink: Stroke, internal val masks: List<Path>)

class InkDocumentRenderer {
    private val renderer = CanvasStrokeRenderer.create()
    private val strokeCache = StableIdCache<ElementId, PreparedStroke>()

    // 绘制路径上复用的变换矩阵；本类的绘制调用都在主线程，无并发写风险。
    private val scratchTransform = Matrix()

    fun prepare(strokes: List<StrokeElement>): List<PreparedStroke> =
        strokeCache.update(strokes, StrokeElement::id) { element ->
            PreparedStroke(toInkStroke(element), element.erasures.map { it.outline() })
        }

    fun draw(
        scope: DrawScope,
        strokes: List<PreparedStroke>,
        scale: Float,
        left: Float,
        top: Float,
    ) {
        if (strokes.isEmpty()) return
        drawStrokes(scope, scale, left, top) { canvas, transform ->
            for (stroke in strokes) {
                if (stroke.masks.isEmpty()) {
                    renderer.draw(canvas, stroke.ink, transform)
                } else {
                    val saved = canvas.save()
                    stroke.masks.forEach { canvas.clipOutPath(it) }
                    renderer.draw(canvas, stroke.ink, transform)
                    canvas.restoreToCount(saved)
                }
            }
        }
    }

    fun drawInProgress(
        scope: DrawScope,
        strokes: List<Stroke>,
        scale: Float,
        left: Float,
        top: Float,
    ) {
        if (strokes.isEmpty()) return
        drawStrokes(scope, scale, left, top) { canvas, transform ->
            strokes.forEach { renderer.draw(canvas, it, transform) }
        }
    }

    private inline fun drawStrokes(
        scope: DrawScope,
        scale: Float,
        left: Float,
        top: Float,
        draw: (android.graphics.Canvas, Matrix) -> Unit,
    ) {
        val transform = scratchTransform.apply {
            setValues(
                floatArrayOf(
                    scale, 0f, left,
                    0f, scale, top,
                    0f, 0f, 1f,
                ),
            )
        }
        scope.drawIntoCanvas { canvas ->
            val nativeCanvas = canvas.nativeCanvas
            val saveCount = nativeCanvas.save()
            try {
                // Ink 的 strokeToScreenTransform 参数不会应用到 canvas（见 CanvasStrokeRenderer
                // 的 API 注释），仅供抗锯齿与纹理质量计算；真正定位笔画的是这里的 concat。
                // 两处传同一个矩阵是刻意的，不要删掉任何一处。
                nativeCanvas.concat(transform)
                draw(nativeCanvas, transform)
            } finally {
                nativeCanvas.restoreToCount(saveCount)
            }
        }
    }
}

internal class StableIdCache<Key, Value> {
    private val entries = mutableMapOf<Key, Value>()

    fun <Source> update(
        sources: List<Source>,
        keyOf: (Source) -> Key,
        create: (Source) -> Value,
    ): List<Value> {
        val activeKeys = HashSet<Key>(sources.size)
        val values = ArrayList<Value>(sources.size)
        sources.forEach { source ->
            val key = keyOf(source)
            activeKeys += key
            values += entries.getOrPut(key) { create(source) }
        }
        entries.keys.retainAll(activeKeys)
        return values
    }
}

fun createInkBrush(
    brushId: BrushId,
    argb: Int,
    size: Float,
    pressureSensitivity: PressureSensitivity,
): Brush = Brush.createWithColorIntArgb(
    family = when {
        brushId == BrushId.HIGHLIGHTER -> StockBrushes.highlighter()
        !brushRendersWithPressure(brushId, pressureSensitivity) -> StockBrushes.marker()
        else -> pressureResponsiveFamily
    },
    colorIntArgb = argb,
    size = size.coerceAtLeast(0.1f),
    epsilon = (size * 0.01f).coerceAtLeast(0.05f),
)

// 压力在全范围影响笔宽，曲线必须与 pressureWidthMultiplier 保持一致，湿墨与已提交笔迹才不会跳变。
// 1.1.0 起行为以节点图构建：源(压力) → 响应曲线(平方根) → 目标(笔尖尺寸)。
private val pressureResponsiveFamily: BrushFamily by lazy {
    BrushFamily(
        tip = BrushTip(
            behaviors = listOf(
                BrushBehavior(
                    listOf(
                        TargetNode(
                            target = TargetNode.Target.SIZE_MULTIPLIER,
                            targetModifierRangeStart = PRESSURE_MIN_WIDTH_FACTOR,
                            targetModifierRangeEnd = 1f,
                            input = ResponseNode(
                                responseCurve = squareRootEasing,
                                input = SourceNode(
                                    source = SourceNode.Source.NORMALIZED_PRESSURE,
                                    sourceValueRangeStart = 0f,
                                    sourceValueRangeEnd = 1f,
                                ),
                            ),
                        ),
                    ),
                ),
            ),
        ),
    )
}

// 用 (k², k) 为节点的折线逼近平方根，节点处与导出曲线完全重合，节点间误差小于 1% 笔宽。
private val squareRootEasing: EasingFunction by lazy {
    EasingFunction.Linear(
        listOf(0f, 0.0625f, 0.25f, 0.5625f, 1f).map { point ->
            ImmutableVec(point, sqrt(point))
        },
    )
}

// 用已成形的笔迹判定页面归属，笔尖中心在纸外时，笔锋仍可能覆盖纸面。
fun Stroke.intersectsPage(size: LogicalSize, top: Int = 0): Boolean {
    val bounds = shape.computeBoundingBox() ?: return false
    val bottom = top + size.height
    if (bounds.xMax <= 0 || bounds.xMin >= size.width || bounds.yMax <= top || bounds.yMin >= bottom) {
        return false
    }
    if (bounds.xMin >= 0 && bounds.xMax <= size.width && bounds.yMin >= top && bounds.yMax <= bottom) {
        return true
    }
    val paper = ImmutableBox.fromTwoPoints(
        ImmutableVec(0f, top.toFloat()),
        ImmutableVec(size.width.toFloat(), bottom.toFloat()),
    )
    return shape.intersects(paper, AffineTransform.IDENTITY)
}

internal fun toInkStroke(stroke: StrokeElement): Stroke {
    val inputs = MutableStrokeInputBatch()
    stroke.samples.forEach { sample ->
        val tilt = sample.tiltVector()
        inputs.add(
            type = InputToolType.STYLUS,
            x = sample.point.x.toFloat(),
            y = sample.point.y.toFloat(),
            elapsedTimeMillis = sample.elapsedMillis.toLong(),
            pressure = sample.pressure.toFloat() / com.xsgovo.handwrite.core.model.StrokeSample.MAX_PRESSURE,
            tiltRadians = tilt?.first ?: androidx.ink.strokes.StrokeInput.NO_TILT,
            orientationRadians = tilt?.second ?: androidx.ink.strokes.StrokeInput.NO_ORIENTATION,
        )
    }
    return Stroke(
        brush = createInkBrush(
            brushId = stroke.style.id,
            argb = stroke.style.argb,
            size = stroke.style.width.toFloat(),
            pressureSensitivity = stroke.style.pressureSensitivity,
        ),
        inputs = inputs,
    )
}

private fun com.xsgovo.handwrite.core.model.StrokeSample.tiltVector(): Pair<Float, Float>? {
    val x = tiltX ?: return null
    val y = tiltY ?: return null
    val normalizedX = x.toFloat() / com.xsgovo.handwrite.core.model.StrokeSample.MAX_TILT
    val normalizedY = y.toFloat() / com.xsgovo.handwrite.core.model.StrokeSample.MAX_TILT
    val magnitude = hypot(normalizedX, normalizedY).coerceIn(0f, 1f)
    return asin(magnitude) to atan2(normalizedY, normalizedX).let { if (it < 0f) it + TWO_PI else it }
}

private const val TWO_PI = (Math.PI * 2).toFloat()
