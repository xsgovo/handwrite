package com.xsgovo.handwrite.feature.library

import android.graphics.Bitmap
import android.util.LruCache
import com.xsgovo.handwrite.core.document.BackgroundResourceRepository
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.rendering.PageRenderEngine
import javax.inject.Inject
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val MEMORY_BYTES = 20 * 1024 * 1024

internal class LibraryThumbnails @Inject constructor(
    private val documents: DocumentRepository,
    private val resources: BackgroundResourceRepository,
) {
    private val memory = object : LruCache<Document, Bitmap>(MEMORY_BYTES) {
        override fun sizeOf(key: Document, value: Bitmap): Int = value.allocationByteCount
    }
    private val permits = Semaphore(2)

    suspend fun load(document: Document): Bitmap? = memory.get(document) ?: permits.withPermit {
        withContext(Dispatchers.IO) {
            render(document)?.also { memory.put(document, it) }
        }
    }

    private suspend fun render(document: Document): Bitmap? {
        val engine = PageRenderEngine(resources)
        return try {
            val content = documents.observePage(document.lastActivePageId).first() ?: return null
            val size = content.page.size
            val scale = 512f / maxOf(size.width, size.height)
            engine.renderPage(
                content,
                (size.width * scale).roundToInt().coerceAtLeast(1),
                (size.height * scale).roundToInt().coerceAtLeast(1),
                forceOpaque = true,
            )
        } catch (exception: CancellationException) {
            throw exception
        } catch (_: Exception) {
            null
        } finally {
            engine.release()
        }
    }
}
