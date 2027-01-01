package com.xsgovo.handwrite.feature.library

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import com.xsgovo.handwrite.core.document.BackgroundResourceRepository
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.rendering.PageRenderEngine
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

private const val MEMORY_BYTES = 20 * 1024 * 1024
private const val DISK_BYTES = 64 * 1024 * 1024
private const val PRELOAD_COUNT = 16

private val Document.thumbnailKey: String
    get() = "${id.value}_${lastActivePageId.value}_${modifiedAtEpochMillis}"

@Singleton
internal class LibraryThumbnails @Inject constructor(
    @ApplicationContext context: Context,
    private val documents: DocumentRepository,
    private val resources: BackgroundResourceRepository,
) {
    private class Preview(val key: String, val bitmap: Bitmap)

    private val memory = object : LruCache<Long, Preview>(MEMORY_BYTES) {
        override fun sizeOf(key: Long, value: Preview): Int = value.bitmap.allocationByteCount
    }
    private val disk by lazy { ThumbnailFiles(File(context.cacheDir, "library_thumbnails_v1")) }
    private val permits = Semaphore(2)
    private val locks = Array(16) { Mutex() }

    private fun lock(id: Long) = locks[id.hashCode().mod(locks.size)]

    fun peek(document: Document): Bitmap? =
        memory.get(document.id.value)?.takeIf { it.key == document.thumbnailKey }?.bitmap

    // 与默认排序一致，只解码已有封面，启动编辑器无需查询文档列表或读取页面。
    suspend fun preload() = withContext(Dispatchers.IO) {
        if (memory.size() > 0) return@withContext
        for ((id, key) in disk.recent()) {
            lock(id).withLock {
                if (memory.get(id) == null) read(id, key)
            }
        }
    }

    suspend fun load(document: Document): Bitmap? = withContext(Dispatchers.IO) {
        val id = document.id.value
        val key = document.thumbnailKey
        lock(id).withLock {
            peek(document) ?: permits.withPermit {
                read(id, key) ?: render(document)?.also {
                    memory.put(id, Preview(key, it))
                    disk.write(id, key, it)
                }
            }
        }
    }

    // 编辑器自动丢弃空白草稿时不会经过回收站。只使用包含回收站的完整列表核对缓存。
    suspend fun removeMissing(allDocuments: List<Document>) = withContext(Dispatchers.IO) {
        val cached = disk.snapshot().keys + memory.snapshot().keys
        val existing = allDocuments.mapTo(hashSetOf()) { it.id.value }
        val missing = cached - existing
        if (missing.isNotEmpty()) remove(missing.map(::DocumentId))
    }

    suspend fun remove(ids: List<DocumentId>) = withContext(Dispatchers.IO) {
        for (documentId in ids) {
            val id = documentId.value
            lock(id).withLock {
                memory.remove(id)
                disk.remove(id)
            }
        }
    }

    private fun read(id: Long, key: String): Bitmap? {
        val file = disk.get(id)?.takeIf { it.key == key }?.file ?: return null
        val bitmap = BitmapFactory.decodeFile(file.path)
        if (bitmap == null) {
            disk.remove(id)
        } else {
            memory.put(id, Preview(key, bitmap))
            file.setLastModified(System.currentTimeMillis())
        }
        return bitmap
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

// 每篇笔记只保留一个版本。记录写入时的大小，系统清理缓存后仍能正确扣减。
private class ThumbnailFiles(private val directory: File) : LruCache<Long, ThumbnailFiles.Entry>(DISK_BYTES) {
    class Entry(val file: File) {
        val bytes = file.length().toInt()
        val key = file.nameWithoutExtension
        val modifiedAt = key.substringAfterLast('_').toLongOrNull()
    }

    init {
        directory.listFiles().orEmpty()
            .map { it to it.lastModified() }
            .sortedBy { it.second }
            .forEach { (file, _) ->
                val id = file.name.substringBefore('_').toLongOrNull()
                if (id != null && file.extension == "png") put(id, Entry(file)) else file.delete()
            }
    }

    override fun sizeOf(key: Long, value: Entry): Int = value.bytes

    override fun entryRemoved(evicted: Boolean, key: Long, oldValue: Entry, newValue: Entry?) {
        if (oldValue.file != newValue?.file) oldValue.file.delete()
    }

    fun recent(): List<Pair<Long, String>> = snapshot().entries
        .sortedByDescending { it.value.modifiedAt }
        .take(PRELOAD_COUNT)
        .map { (id, entry) -> id to entry.key }

    fun write(id: Long, key: String, bitmap: Bitmap) {
        val temp = File(directory, "$id.tmp")
        try {
            directory.mkdirs()
            val encoded = temp.outputStream().buffered().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            val file = File(directory, "$key.png")
            if (encoded && temp.renameTo(file)) put(id, Entry(file))
        } catch (_: IOException) {
            // 缓存空间不足时仍可使用内存中的封面。
        } finally {
            temp.delete()
        }
    }
}
