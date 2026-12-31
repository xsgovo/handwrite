package com.xsgovo.handwrite.feature.editor

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.core.graphics.withSave
import com.xsgovo.handwrite.core.document.StoredResource
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.ResourceId
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.rendering.PageText
import com.xsgovo.handwrite.core.rendering.drawPlacedImage
import com.xsgovo.handwrite.core.rendering.rememberResourceImage

internal typealias ResourceLookup = suspend (ResourceId) -> StoredResource?

internal data class PageImage(val element: ImageElement, val bitmap: ImageBitmap)

@Composable
private fun rememberResource(id: ResourceId, lookup: ResourceLookup) = key(id) {
    produceState<StoredResource?>(null) { value = lookup(id) }.value
}

@Composable
internal fun rememberPaperBackground(
    background: PageBackground?,
    lookup: ResourceLookup,
    edge: Int = 2048,
): ImageBitmap? {
    if (background !is PageBackground.Asset) return null
    val resource = rememberResource(background.resourceId, lookup)
    return rememberResourceImage(resource, background.pdfPageIndex, edge).value
}

@Composable
internal fun rememberPageImages(
    elements: List<PageElement>,
    lookup: ResourceLookup,
    edge: Int = 2048,
): List<PageImage> {
    val images = remember(elements) { elements.filterIsInstance<ImageElement>() }
    if (images.isEmpty()) return emptyList()
    val bitmaps = remember(images) { images.map { it.resourceId }.distinct() }.associateWith { id ->
        key(id) { rememberResourceImage(rememberResource(id, lookup), null, edge).value }
    }
    return images.mapNotNull { image -> bitmaps[image.resourceId]?.let { PageImage(image, it) } }
}

@Composable
internal fun rememberPageTexts(elements: List<PageElement>): List<PageText> =
    remember(elements) { elements.filterIsInstance<TextElement>().map(::PageText) }

internal fun DrawScope.drawObjects(
    images: List<PageImage>,
    texts: List<PageText>,
    origin: Offset,
    scale: Float,
    selection: LassoState?,
    movingIds: Set<ElementId>,
    offset: Offset,
    draft: TextDraft?,
) {
    if (images.isEmpty() && texts.isEmpty() && draft == null) return
    val canvas = drawContext.canvas.nativeCanvas
    canvas.withSave {
        translate(origin.x, origin.y)
        scale(scale, scale)
        for (image in images) {
            val obj = selection?.preview(image.element) as? ImageElement ?: image.element
            withSave {
                if (obj.id in movingIds) translate(offset.x / scale, offset.y / scale)
                drawPlacedImage(obj, image.bitmap.asAndroidBitmap())
            }
        }
        for (text in texts) {
            if (text.element.id == draft?.original?.id) {
                draft.draw(this)
                continue
            }
            withSave {
                if (text.element.id in movingIds) translate(offset.x / scale, offset.y / scale)
                text.draw(this, selection?.preview(text.element) as? TextElement ?: text.element)
            }
        }
        if (draft != null && draft.original == null) draft.draw(this)
    }
}

private fun TextDraft.draw(canvas: android.graphics.Canvas) {
    if (saving) preview.draw(canvas)
    else preview.draw(canvas, start = value.selection.start, end = value.selection.end)
}
