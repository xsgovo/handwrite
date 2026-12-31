package com.xsgovo.handwrite.core.data.codec

import com.google.protobuf.InvalidProtocolBufferException
import com.xsgovo.handwrite.core.data.proto.AssetBackgroundPayload
import com.xsgovo.handwrite.core.data.proto.BackgroundPayload
import com.xsgovo.handwrite.core.data.proto.BackgroundTransformPayload
import com.xsgovo.handwrite.core.data.proto.BrushBlendMode
import com.xsgovo.handwrite.core.data.proto.LogicalRectPayload
import com.xsgovo.handwrite.core.data.proto.ImageElementPayload
import com.xsgovo.handwrite.core.data.proto.TextElementPayload
import com.xsgovo.handwrite.core.data.proto.ErasePathPayload
import com.xsgovo.handwrite.core.data.proto.PatternBackgroundPayload
import com.xsgovo.handwrite.core.data.proto.SolidBackgroundPayload
import com.xsgovo.handwrite.core.data.proto.StrokePayload
import com.xsgovo.handwrite.core.data.proto.StrokeSamplePayload
import com.xsgovo.handwrite.core.data.proto.TransparentBackgroundPayload
import com.xsgovo.handwrite.core.model.BackgroundAssetKind
import com.xsgovo.handwrite.core.model.BackgroundTransform
import com.xsgovo.handwrite.core.model.BrushId
import com.xsgovo.handwrite.core.model.BrushStyle
import com.xsgovo.handwrite.core.model.LogicalPoint
import com.xsgovo.handwrite.core.model.LogicalRect
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.ErasePath
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.StrokeElement
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PatternType
import com.xsgovo.handwrite.core.model.PressureSensitivity
import com.xsgovo.handwrite.core.model.ResourceId
import com.xsgovo.handwrite.core.model.StrokeSample

object PayloadCodec {
    const val STROKE_PAYLOAD_VERSION = 1
    const val IMAGE_PAYLOAD_VERSION = 1

    const val TEXT_PAYLOAD_VERSION = 1

    private fun LogicalRect.payload() = LogicalRectPayload.newBuilder()
        .setLeft(left).setTop(top).setRight(right).setBottom(bottom).build()

    private fun LogicalRectPayload.rect() = LogicalRect(left, top, right, bottom)

    fun encodeImage(image: ImageElement): ByteArray =
        ImageElementPayload.newBuilder()
            .setResourceId(image.resourceId.value)
            .setBounds(image.bounds.payload()).setRotation(image.rotation).setCrop(image.crop.payload())
            .build().toByteArray()

    fun decodeImage(bytes: ByteArray, id: ElementId, pageId: PageId, order: Long): ImageElement {
        val image = ImageElementPayload.parseFrom(bytes)
        return ImageElement(id, pageId, order, ResourceId(image.resourceId), image.bounds.rect(), image.rotation,
            if (image.hasCrop()) image.crop.rect() else ImageElement.FULL_IMAGE)
    }

    fun encodeText(element: TextElement): ByteArray = TextElementPayload.newBuilder()
        .setX(element.origin.x).setY(element.origin.y).setWidth(element.width)
        .setFontSize(element.fontSize).setArgb(element.argb).setText(element.text)
        .setScale(element.scale).setRotation(element.rotation).build().toByteArray()

    fun decodeText(bytes: ByteArray, id: ElementId, pageId: PageId, order: Long): TextElement {
        val text = TextElementPayload.parseFrom(bytes)
        return TextElement(id, pageId, order, LogicalPoint(text.x, text.y), text.width, text.fontSize, text.argb,
            text.text, if (text.hasScale()) text.scale else 1f, text.rotation)
    }

    fun encodeStroke(stroke: StrokeElement): ByteArray {
        val style = stroke.style
        val builder = StrokePayload.newBuilder()
            .setBrushId(style.id.value)
            .setArgb(style.argb)
            .setWidth(style.width)
            .setBlendMode(style.blendMode.toProto())
            .setPressureSensitivity(style.pressureSensitivity.toProto())
        var previous = LogicalPoint(0, 0)
        stroke.samples.forEach { sample ->
            val sampleBuilder = StrokeSamplePayload.newBuilder()
                .setDeltaX(sample.point.x - previous.x)
                .setDeltaY(sample.point.y - previous.y)
                .setPressure(sample.pressure)
                .setElapsedMillis(sample.elapsedMillis)
            sample.tiltX?.let(sampleBuilder::setTiltX)
            sample.tiltY?.let(sampleBuilder::setTiltY)
            builder.addSamples(sampleBuilder)
            previous = sample.point
        }
        stroke.erasures.forEach { path ->
            val erase = ErasePathPayload.newBuilder().setDiameter(path.diameter)
            path.points.forEach { erase.addCoordinates(it.x).addCoordinates(it.y) }
            builder.addErasures(erase)
        }
        return builder.build().toByteArray()
    }

    @Throws(InvalidProtocolBufferException::class)
    fun decodeStroke(bytes: ByteArray, id: ElementId, pageId: PageId, order: Long): StrokeElement {
        val payload = StrokePayload.parseFrom(bytes)
        val style = BrushStyle(
            id = BrushId(payload.brushId.ifBlank { BrushId.MONOLINE.value }),
            argb = payload.argb,
            width = payload.width.coerceAtLeast(1),
            blendMode = payload.blendMode.toDomain(),
            pressureSensitivity = payload.pressureSensitivity.toDomain(),
        )
        var previous = LogicalPoint(0, 0)
        val samples = payload.samplesList.map { sample ->
            val point = LogicalPoint(previous.x + sample.deltaX, previous.y + sample.deltaY)
            previous = point
            StrokeSample(
                point = point,
                pressure = sample.pressure.coerceIn(0, StrokeSample.MAX_PRESSURE),
                elapsedMillis = sample.elapsedMillis,
                tiltX = sample.takeIf { it.hasTiltX() }?.tiltX,
                tiltY = sample.takeIf { it.hasTiltY() }?.tiltY,
            )
        }
        require(samples.isNotEmpty())
        val erasures = payload.erasuresList.map { path ->
            require(path.coordinatesCount % 2 == 0)
            ErasePath(path.diameter, List(path.coordinatesCount / 2) { i ->
                LogicalPoint(path.getCoordinates(2 * i), path.getCoordinates(2 * i + 1))
            })
        }
        return StrokeElement(id, pageId, order, style, samples, erasures)
    }

    fun encodeBackground(background: PageBackground): ByteArray = background.toProto().toByteArray()

    @Throws(InvalidProtocolBufferException::class)
    fun decodeBackground(bytes: ByteArray): PageBackground = BackgroundPayload.parseFrom(bytes).toDomain()
}

internal fun PageBackground.toProto(): BackgroundPayload {
    val builder = BackgroundPayload.newBuilder()
    when (this) {
        is PageBackground.Solid -> builder.solid = SolidBackgroundPayload.newBuilder().setArgb(argb).build()
        PageBackground.Transparent -> builder.transparent = TransparentBackgroundPayload.getDefaultInstance()
        is PageBackground.Pattern -> builder.pattern = PatternBackgroundPayload.newBuilder()
            .setType(
                when (type) {
                    PatternType.LINED -> com.xsgovo.handwrite.core.data.proto.PatternType.PATTERN_TYPE_LINED
                    PatternType.GRID -> com.xsgovo.handwrite.core.data.proto.PatternType.PATTERN_TYPE_GRID
                },
            )
            .setBaseArgb(baseArgb)
            .build()
        is PageBackground.Asset -> {
            val transformBuilder = BackgroundTransformPayload.newBuilder()
                .setScalePermille(transform.scalePermille)
                .setTranslationX(transform.translation.x)
                .setTranslationY(transform.translation.y)
                .setRotationMilliDegrees(transform.rotationMilliDegrees)
            transform.crop?.let { crop ->
                transformBuilder.crop = LogicalRectPayload.newBuilder()
                    .setLeft(crop.left)
                    .setTop(crop.top)
                    .setRight(crop.right)
                    .setBottom(crop.bottom)
                    .build()
            }
            val assetBuilder = AssetBackgroundPayload.newBuilder()
                .setResourceId(resourceId.value)
                .setKind(
                    when (kind) {
                        BackgroundAssetKind.IMAGE -> com.xsgovo.handwrite.core.data.proto.BackgroundAssetKind.BACKGROUND_ASSET_KIND_IMAGE
                        BackgroundAssetKind.PDF -> com.xsgovo.handwrite.core.data.proto.BackgroundAssetKind.BACKGROUND_ASSET_KIND_PDF
                    },
                )
                .setTransform(transformBuilder)
            pdfPageIndex?.let(assetBuilder::setPdfPageIndex)
            builder.asset = assetBuilder.build()
        }
    }
    return builder.build()
}

internal fun BackgroundPayload.toDomain(): PageBackground = when (valueCase) {
    BackgroundPayload.ValueCase.SOLID -> PageBackground.Solid(solid.argb)
    BackgroundPayload.ValueCase.TRANSPARENT -> PageBackground.Transparent
    BackgroundPayload.ValueCase.PATTERN -> PageBackground.Pattern(
        type = when (pattern.type) {
            com.xsgovo.handwrite.core.data.proto.PatternType.PATTERN_TYPE_GRID -> PatternType.GRID
            else -> PatternType.LINED
        },
        baseArgb = pattern.baseArgb,
    )
    BackgroundPayload.ValueCase.ASSET -> PageBackground.Asset(
        resourceId = ResourceId(asset.resourceId),
        kind = when (asset.kind) {
            com.xsgovo.handwrite.core.data.proto.BackgroundAssetKind.BACKGROUND_ASSET_KIND_PDF -> BackgroundAssetKind.PDF
            else -> BackgroundAssetKind.IMAGE
        },
        pdfPageIndex = asset.takeIf { it.hasPdfPageIndex() }?.pdfPageIndex,
        transform = asset.transform.toDomain(),
    )
    else -> PageBackground.Solid()
}

private fun BackgroundTransformPayload.toDomain(): BackgroundTransform = BackgroundTransform(
    scalePermille = scalePermille.coerceAtLeast(1),
    translation = LogicalPoint(translationX, translationY),
    rotationMilliDegrees = rotationMilliDegrees,
    crop = takeIf { it.hasCrop() }?.crop?.let { LogicalRect(it.left, it.top, it.right, it.bottom) },
)

private fun com.xsgovo.handwrite.core.model.BrushBlendMode.toProto(): BrushBlendMode = when (this) {
    com.xsgovo.handwrite.core.model.BrushBlendMode.SOURCE_OVER -> BrushBlendMode.BRUSH_BLEND_MODE_SOURCE_OVER
    com.xsgovo.handwrite.core.model.BrushBlendMode.HIGHLIGHT -> BrushBlendMode.BRUSH_BLEND_MODE_HIGHLIGHT
}

private fun BrushBlendMode.toDomain(): com.xsgovo.handwrite.core.model.BrushBlendMode = when (this) {
    BrushBlendMode.BRUSH_BLEND_MODE_HIGHLIGHT -> com.xsgovo.handwrite.core.model.BrushBlendMode.HIGHLIGHT
    else -> com.xsgovo.handwrite.core.model.BrushBlendMode.SOURCE_OVER
}

private fun PressureSensitivity.toProto(): com.xsgovo.handwrite.core.data.proto.PressureSensitivity = when (this) {
    PressureSensitivity.LOW -> com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_LOW
    PressureSensitivity.STANDARD -> com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_STANDARD
    PressureSensitivity.HIGH -> com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_HIGH
    PressureSensitivity.OFF -> com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_OFF
}

private fun com.xsgovo.handwrite.core.data.proto.PressureSensitivity.toDomain(): PressureSensitivity = when (this) {
    com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_LOW -> PressureSensitivity.LOW
    com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_HIGH -> PressureSensitivity.HIGH
    com.xsgovo.handwrite.core.data.proto.PressureSensitivity.PRESSURE_SENSITIVITY_OFF -> PressureSensitivity.OFF
    else -> PressureSensitivity.STANDARD
}
