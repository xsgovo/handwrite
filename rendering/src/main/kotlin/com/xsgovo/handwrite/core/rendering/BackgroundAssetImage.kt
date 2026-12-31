package com.xsgovo.handwrite.core.rendering

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.xsgovo.handwrite.core.document.StoredResource
import com.xsgovo.handwrite.core.model.BackgroundAssetKind
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.LogicalRect
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.PDF_MIME_TYPE
import kotlin.math.roundToInt
import java.io.File
import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

sealed interface ImportedAsset {
    data class Pdf(val pageCount: Int) : ImportedAsset
    data class Image(val bounds: LogicalRect) : ImportedAsset
}

/** 只读页数或图片尺寸，预览图在页面可见时解码。 */
suspend fun inspectAsset(resource: StoredResource, size: LogicalSize): ImportedAsset? = withContext(Dispatchers.IO) {
    try {
        val path = resource.absolutePath
        if (resource.mimeType == PDF_MIME_TYPE) {
            ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
                PdfRenderer(descriptor).use { pdf ->
                    pdf.pageCount.takeIf { it > 0 }?.let { ImportedAsset.Pdf(it) }
                }
            }
        } else {
            val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, info)
            if (info.outWidth <= 0 || info.outHeight <= 0) return@withContext null
            val scale = 0.7 * minOf(size.width.toDouble() / info.outWidth, size.height.toDouble() / info.outHeight)
            val width = (info.outWidth * scale).roundToInt().coerceAtLeast(1)
            val height = (info.outHeight * scale).roundToInt().coerceAtLeast(1)
            val left = (size.width - width) / 2
            val top = (size.height - height) / 2
            ImportedAsset.Image(LogicalRect(left, top, left + width, top + height))
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }
}

@Composable
fun rememberBackgroundAssetImage(
    background: PageBackground,
    resource: StoredResource?,
): State<ImageBitmap?> = produceState<ImageBitmap?>(
    initialValue = null,
    key1 = background,
    key2 = resource?.absolutePath,
) {
    val asset = background as? PageBackground.Asset
    value = if (asset == null || resource?.id != asset.resourceId) {
        null
    } else {
        withContext(Dispatchers.IO) {
            runCatching {
                when (asset.kind) {
                    BackgroundAssetKind.IMAGE -> decodeImage(resource.absolutePath, PREVIEW_DECODE_EDGE)
                    BackgroundAssetKind.PDF -> decodePdf(resource.absolutePath, asset.pdfPageIndex ?: 0, PREVIEW_DECODE_EDGE)
                }.asImageBitmap()
            }.getOrNull()
        }
    }
}

internal fun decodeImage(path: String, maximumEdge: Int): Bitmap {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IOException("Unsupported image")
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > maximumEdge) sampleSize *= 2
    val options = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    return BitmapFactory.decodeFile(path, options) ?: throw IOException("Unable to decode image")
}

internal fun decodePdf(path: String, pageIndex: Int, maximumEdge: Int): Bitmap {
    ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { descriptor ->
        PdfRenderer(descriptor).use { renderer ->
            if (pageIndex !in 0 until renderer.pageCount) throw IOException("PDF page is unavailable")
            renderer.openPage(pageIndex).use { page ->
                // PDF 页面是矢量内容，可按任意分辨率光栅化而不损失信息，与位图 decodeImage
                // 不同，这里刻意不设放大上限，高分辨率导出时背景依然清晰。
                val scale = maximumEdge.toFloat() / maxOf(page.width, page.height)
                val bitmap = Bitmap.createBitmap(
                    (page.width * scale).toInt().coerceAtLeast(1),
                    (page.height * scale).toInt().coerceAtLeast(1),
                    Bitmap.Config.ARGB_8888,
                )
                bitmap.eraseColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                return bitmap
            }
        }
    }
}

private const val PREVIEW_DECODE_EDGE = 2_048
