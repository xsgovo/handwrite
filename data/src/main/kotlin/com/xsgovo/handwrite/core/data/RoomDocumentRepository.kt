package com.xsgovo.handwrite.core.data

import android.database.sqlite.SQLiteException
import androidx.room.withTransaction
import com.xsgovo.handwrite.core.data.codec.PayloadCodec
import com.xsgovo.handwrite.core.data.db.DocumentStateEntity
import com.xsgovo.handwrite.core.data.db.HandwriteDao
import com.xsgovo.handwrite.core.data.db.HandwriteDatabase
import com.xsgovo.handwrite.core.data.db.LibraryItemEntity
import com.xsgovo.handwrite.core.data.db.LibraryItemKinds
import com.xsgovo.handwrite.core.data.db.PageEntity
import com.xsgovo.handwrite.core.data.db.toDomain
import com.xsgovo.handwrite.core.data.db.toEntity
import com.xsgovo.handwrite.core.document.DocumentCommand
import com.xsgovo.handwrite.core.document.DocumentRepository
import com.xsgovo.handwrite.core.document.EpochClock
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.DocumentSnapshot
import com.xsgovo.handwrite.core.model.DomainFailure
import com.xsgovo.handwrite.core.model.DomainResult
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.Page
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageId
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomDocumentRepository(
    private val database: HandwriteDatabase,
    private val dao: HandwriteDao,
    private val clock: EpochClock,
) : DocumentRepository {
    override fun observeDocuments(): Flow<List<Document>> =
        dao.observeDocuments().map { documents -> documents.map { it.toDomain() } }

    override fun observeDocument(documentId: DocumentId): Flow<Document?> =
        dao.observeDocument(documentId.value).map { it?.toDomain() }

    override fun observePage(pageId: PageId): Flow<PageContent?> =
        dao.observePage(pageId.value).map { it?.toDomain() }

    override fun observePageContents(documentId: DocumentId): Flow<List<PageContent>> =
        dao.observePageBundles(documentId.value).map { bundles -> bundles.map { it.toDomain() } }

    override suspend fun loadSnapshot(documentId: DocumentId): DomainResult<DocumentSnapshot> = guardedWrite {
        database.withTransaction {
            val document = dao.findDocument(documentId.value)?.toDomain() ?: throw MissingDocumentException()
            val pages = dao.findPageBundles(documentId.value).map { it.toDomain() }
            if (pages.isEmpty()) throw MissingPageException()
            DocumentSnapshot(document, pages)
        }
    }

    override suspend fun createDocument(
        name: DisplayName,
        size: LogicalSize,
        background: PageBackground,
        nowEpochMillis: Long,
        layout: NoteLayout,
    ): DomainResult<DocumentId> = guardedWrite {
        database.withTransaction {
            val documentId = dao.insertLibraryItem(
                LibraryItemEntity(
                    kind = LibraryItemKinds.DOCUMENT,
                    name = name.value,
                    normalizedName = name.normalizedKey,
                    createdAtEpochMillis = nowEpochMillis,
                    modifiedAtEpochMillis = nowEpochMillis,
                ),
            )
            val pageId = dao.insertPage(
                PageEntity(
                    documentId = documentId,
                    orderKey = ORDER_STEP,
                    logicalWidth = size.width,
                    logicalHeight = size.height,
                    backgroundPayload = PayloadCodec.encodeBackground(background),
                ),
            )
            background.resourceIdOrNull()?.let { requireResourceReference(it.value, 1) }
            dao.insertDocumentState(DocumentStateEntity(documentId, pageId, layout.name))
            DocumentId(documentId)
        }
    }

    override suspend fun updateLayout(documentId: DocumentId, layout: NoteLayout): DomainResult<Unit> = guardedWrite {
        if (dao.updateLayout(documentId.value, layout.name) == 0) throw MissingDocumentException()
    }

    override suspend fun deleteDocument(documentId: DocumentId): DomainResult<Unit> = guardedWrite {
        database.withTransaction {
            val backgrounds = dao.findBackgroundsForDocument(documentId.value).map(PayloadCodec::decodeBackground)
            releaseImages(documentId, null)
            if (dao.deleteDocument(documentId.value) == 0) throw MissingDocumentException()
            backgrounds.forEach { it.resourceIdOrNull()?.let { id -> requireResourceReference(id.value, -1) } }
        }
    }

    override suspend fun addPage(
        documentId: DocumentId,
        size: LogicalSize,
        background: PageBackground,
        nowEpochMillis: Long,
    ): DomainResult<Page> = guardedWrite {
        database.withTransaction {
            val page = insertPage(documentId, dao.findMaxPageOrderKey(documentId.value), size, background)
            dao.touchDocument(documentId.value, nowEpochMillis)
            page
        }
    }

    private suspend fun insertPage(
        documentId: DocumentId,
        previousOrder: Long,
        size: LogicalSize,
        background: PageBackground,
    ): Page {
        val entity = PageEntity(
            documentId = documentId.value,
            orderKey = previousOrder + ORDER_STEP,
            logicalWidth = size.width,
            logicalHeight = size.height,
            backgroundPayload = PayloadCodec.encodeBackground(background),
        )
        val pageId = dao.insertPage(entity)
        background.resourceIdOrNull()?.let { requireResourceReference(it.value, 1) }
        return entity.copy(id = pageId).toDomain()
    }

    override suspend fun deletePage(documentId: DocumentId, pageId: PageId): DomainResult<Unit> = guardedWrite {
        database.withTransaction {
            if (dao.findDocumentIdForPage(pageId.value) != documentId.value) throw MissingPageException()
            if (dao.countPages(documentId.value) <= 1) throw LastPageException()
            val page = dao.findPages(documentId.value).firstOrNull { it.id == pageId.value }
                ?: throw MissingPageException()
            val background = PayloadCodec.decodeBackground(page.backgroundPayload)
            releaseImages(documentId, pageId)
            if (dao.deletePage(pageId.value) == 0) throw MissingPageException()
            background.resourceIdOrNull()?.let { requireResourceReference(it.value, -1) }
            // 最后活跃页被删除时回退到相邻页，优先前一个页面，否则取剩余第一页。
            val fallbackPageId = dao.findPageIdBefore(documentId.value, page.orderKey)
                ?: dao.findFirstPageId(documentId.value)
            if (fallbackPageId != null) {
                dao.replaceLastActivePageIfDeleted(documentId.value, pageId.value, fallbackPageId)
            }
            dao.touchDocument(documentId.value, clock.nowMillis())
        }
    }

    override suspend fun updateLastActivePage(documentId: DocumentId, pageId: PageId): DomainResult<Unit> =
        guardedWrite {
            database.withTransaction {
                if (dao.findDocumentIdForPage(pageId.value) != documentId.value) throw MissingPageException()
                if (dao.updateLastActivePage(documentId.value, pageId.value) == 0) throw MissingDocumentException()
            }
        }

    override suspend fun movePage(documentId: DocumentId, pageId: PageId, toIndex: Int): DomainResult<Unit> =
        guardedWrite {
            database.withTransaction {
                if (dao.findDocumentIdForPage(pageId.value) != documentId.value) throw MissingPageException()
                val pages = dao.findPages(documentId.value)
                val fromIndex = pages.indexOfFirst { it.id == pageId.value }
                if (fromIndex < 0 || toIndex !in pages.indices) throw MissingPageException()
                if (toIndex == fromIndex) return@withTransaction
                val reordered = pages.toMutableList().apply {
                    add(toIndex, removeAt(fromIndex))
                }
                // 唯一索引 (documentId, orderKey) 下整体重排：先挪临时键再按新顺序落位。
                reordered.forEach { dao.updatePageOrderKey(it.id, -1L - it.id) }
                var orderKey = ORDER_STEP
                reordered.forEach { page ->
                    dao.updatePageOrderKey(page.id, orderKey)
                    orderKey += ORDER_STEP
                }
                dao.touchDocument(documentId.value, clock.nowMillis())
            }
        }

    override suspend fun setPageBookmarked(
        documentId: DocumentId,
        pageId: PageId,
        bookmarked: Boolean,
    ): DomainResult<Unit> = guardedWrite {
        database.withTransaction {
            if (dao.findDocumentIdForPage(pageId.value) != documentId.value) throw MissingPageException()
            if (dao.updateBookmarked(pageId.value, bookmarked) == 0) throw MissingPageException()
        }
    }

    private suspend fun releaseImages(documentId: DocumentId, pageId: PageId?) {
        dao.findImages(documentId.value, pageId?.value).forEach { row ->
            val image = row.toDomain() as? ImageElement ?: return@forEach
            requireResourceReference(image.resourceId.value, -1)
        }
    }

    override suspend fun applyWithPages(
        documentId: DocumentId,
        throughIndex: Int,
        background: PageBackground,
        buildCommand: (List<Page>) -> DocumentCommand.ReplaceElements,
    ): DomainResult<DocumentCommand.ReplaceElements> = guardedWrite {
        database.withTransaction {
            val pages = dao.findPages(documentId.value).mapTo(mutableListOf()) { it.toDomain() }
            if (pages.isEmpty() || throughIndex !in 0..pages.size) throw MissingPageException()
            if (throughIndex == pages.size) {
                val last = pages.last()
                pages += insertPage(documentId, last.orderKey, last.size, background)
            }
            val command = buildCommand(pages)
            require(command.documentId == documentId)
            applyInTransaction(command)
            command
        }
    }

    override suspend fun apply(command: DocumentCommand): DomainResult<Unit> = guardedWrite {
        database.withTransaction { applyInTransaction(command) }
    }

    private suspend fun applyInTransaction(command: DocumentCommand) {
        for (pageId in command.pageIds) {
            if (dao.findDocumentIdForPage(pageId.value) != command.documentId.value) throw MissingPageException()
        }
        when (command) {
            is DocumentCommand.ReplaceElements -> {
                command.removed.groupBy { it.pageId }.forEach { (pageId, elements) ->
                    elements.chunked(900).forEach { batch ->
                        if (dao.deleteElements(pageId.value, batch.map { it.id.value }) != batch.size) {
                            throw MissingPageException()
                        }
                    }
                }
                command.removed.filterIsInstance<ImageElement>().forEach { requireResourceReference(it.resourceId.value, -1) }
                command.added.filterIsInstance<ImageElement>().forEach { requireResourceReference(it.resourceId.value, 1) }
                if (command.added.isNotEmpty()) dao.insertElements(command.added.map { it.toEntity() })
            }
            is DocumentCommand.UpdateBackground -> {
                val beforeResource = command.before.resourceIdOrNull()
                val afterResource = command.after.resourceIdOrNull()
                if (afterResource != beforeResource) {
                    afterResource?.let { requireResourceReference(it.value, 1) }
                }
                if (dao.updateBackground(command.pageId.value, PayloadCodec.encodeBackground(command.after)) == 0) {
                    throw MissingPageException()
                }
                if (afterResource != beforeResource) {
                    beforeResource?.let { requireResourceReference(it.value, -1) }
                }
            }
        }
        dao.touchDocument(command.documentId.value, clock.nowMillis())
    }

    private suspend fun <T> guardedWrite(
        block: suspend () -> T,
    ): DomainResult<T> = try {
        DomainResult.Success(block())
    } catch (exception: CancellationException) {
        throw exception
    } catch (exception: SQLiteException) {
        DomainResult.Failure(DomainFailure.DatabaseUnavailable)
    } catch (exception: MissingDocumentException) {
        DomainResult.Failure(DomainFailure.DocumentNotFound)
    } catch (exception: MissingPageException) {
        DomainResult.Failure(DomainFailure.PageNotFound)
    } catch (exception: LastPageException) {
        DomainResult.Failure(DomainFailure.LastPageRemaining)
    } catch (exception: MissingResourceException) {
        DomainResult.Failure(DomainFailure.ResourceNotFound)
    } catch (exception: IOException) {
        DomainResult.Failure(DomainFailure.DatabaseUnavailable)
    }

    private class MissingDocumentException : Exception()
    private class MissingPageException : Exception()
    private class LastPageException : Exception()

    private suspend fun requireResourceReference(resourceId: Long, delta: Long) {
        if (dao.adjustResourceReferenceCount(resourceId, delta) == 0) throw MissingResourceException()
    }

    private class MissingResourceException : Exception()

    private companion object {
        const val ORDER_STEP = 1_024L
    }
}

private fun PageBackground.resourceIdOrNull() = (this as? PageBackground.Asset)?.resourceId
