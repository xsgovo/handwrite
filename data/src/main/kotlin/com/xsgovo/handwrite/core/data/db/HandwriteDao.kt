package com.xsgovo.handwrite.core.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface HandwriteDao {
    @Insert
    suspend fun insertLibraryItem(item: LibraryItemEntity): Long

    @Insert
    suspend fun insertDocumentState(state: DocumentStateEntity)

    @Insert
    suspend fun insertPage(page: PageEntity): Long

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertElements(elements: List<PageElementEntity>)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertResource(resource: ResourceEntity): Long

    @Transaction
    @Query("SELECT * FROM library_items WHERE kind = 'DOCUMENT' AND (:includeTrashed OR trashedAtEpochMillis IS NULL) ORDER BY normalizedName ASC")
    fun observeDocuments(includeTrashed: Boolean): Flow<List<DocumentBundle>>

    @Query("SELECT * FROM library_items WHERE kind = 'FOLDER' ORDER BY normalizedName, id")
    fun observeFolders(): Flow<List<LibraryItemEntity>>

    @Query("SELECT EXISTS(SELECT 1 FROM library_items WHERE kind = 'FOLDER' AND id = :id)")
    suspend fun folderExists(id: Long): Boolean

    @Query("UPDATE library_items SET name = :name, normalizedName = :key, modifiedAtEpochMillis = :now WHERE kind = 'FOLDER' AND id = :id")
    suspend fun renameFolder(id: Long, name: String, key: String, now: Long): Int

    @Query("UPDATE library_items SET folderId = NULL WHERE folderId = :id")
    suspend fun detachFolder(id: Long)

    @Query("DELETE FROM library_items WHERE kind = 'FOLDER' AND id = :id")
    suspend fun deleteFolder(id: Long): Int

    @Query("UPDATE library_items SET folderId = :folderId WHERE kind = 'DOCUMENT' AND id = :id AND trashedAtEpochMillis IS NULL")
    suspend fun moveDocument(id: Long, folderId: Long?): Int

    @Query("UPDATE library_items SET trashedAtEpochMillis = :now WHERE kind = 'DOCUMENT' AND id = :id AND trashedAtEpochMillis IS NULL")
    suspend fun trashDocument(id: Long, now: Long): Int

    @Query("UPDATE library_items SET trashedAtEpochMillis = NULL WHERE kind = 'DOCUMENT' AND id = :id AND trashedAtEpochMillis IS NOT NULL")
    suspend fun restoreDocument(id: Long): Int

    @Transaction
    @Query("SELECT * FROM library_items WHERE id = :documentId AND kind = 'DOCUMENT' AND trashedAtEpochMillis IS NULL")
    fun observeDocument(documentId: Long): Flow<DocumentBundle?>

    @Transaction
    @Query("SELECT * FROM pages WHERE id = :pageId")
    fun observePage(pageId: Long): Flow<PageBundle?>

    @Transaction
    @Query("SELECT * FROM library_items WHERE id = :documentId AND kind = 'DOCUMENT' AND trashedAtEpochMillis IS NULL")
    suspend fun findDocument(documentId: Long): DocumentBundle?

    @Transaction
    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY orderKey ASC")
    suspend fun findPageBundles(documentId: Long): List<PageBundle>

    @Transaction
    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY orderKey ASC")
    fun observePageBundles(documentId: Long): Flow<List<PageBundle>>

    @Query("SELECT * FROM pages WHERE documentId = :documentId ORDER BY orderKey ASC")
    suspend fun findPages(documentId: Long): List<PageEntity>

    @Query("SELECT COUNT(*) FROM pages WHERE documentId = :documentId")
    suspend fun countPages(documentId: Long): Int

    @Query("SELECT COALESCE(MAX(orderKey), 0) FROM pages WHERE documentId = :documentId")
    suspend fun findMaxPageOrderKey(documentId: Long): Long

    @Query("SELECT id FROM pages WHERE documentId = :documentId AND orderKey < :orderKey ORDER BY orderKey DESC LIMIT 1")
    suspend fun findPageIdBefore(documentId: Long, orderKey: Long): Long?

    @Query("SELECT id FROM pages WHERE documentId = :documentId ORDER BY orderKey ASC LIMIT 1")
    suspend fun findFirstPageId(documentId: Long): Long?

    @Query("DELETE FROM pages WHERE id = :pageId")
    suspend fun deletePage(pageId: Long): Int

    @Query("UPDATE document_states SET lastActivePageId = :pageId WHERE documentId = :documentId")
    suspend fun updateLastActivePage(documentId: Long, pageId: Long): Int

    @Query(
        "UPDATE document_states SET lastActivePageId = :fallbackPageId " +
            "WHERE documentId = :documentId AND lastActivePageId = :deletedPageId",
    )
    suspend fun replaceLastActivePageIfDeleted(documentId: Long, deletedPageId: Long, fallbackPageId: Long): Int

    @Query("UPDATE library_items SET modifiedAtEpochMillis = :now WHERE id = :documentId AND kind = 'DOCUMENT'")
    suspend fun touchDocument(documentId: Long, now: Long): Int

    @Query("SELECT documentId FROM pages WHERE id = :pageId")
    suspend fun findDocumentIdForPage(pageId: Long): Long?

    @Query("SELECT * FROM resources WHERE id = :resourceId")
    suspend fun findResource(resourceId: Long): ResourceEntity?

    @Query("SELECT * FROM resources WHERE sha256 = :sha256")
    suspend fun findResourceByHash(sha256: String): ResourceEntity?

    @Query("SELECT backgroundPayload FROM pages WHERE documentId = :documentId")
    suspend fun findBackgroundsForDocument(documentId: Long): List<ByteArray>

    @Query("SELECT e.* FROM page_elements e JOIN pages p ON e.pageId = p.id " +
        "WHERE p.documentId = :documentId AND (:pageId IS NULL OR e.pageId = :pageId) AND e.type = 'IMAGE'")
    suspend fun findImages(documentId: Long, pageId: Long?): List<PageElementEntity>

    @Query("SELECT EXISTS(SELECT 1 FROM page_elements WHERE pageId = :pageId)")
    suspend fun hasElements(pageId: Long): Boolean

    @Query("SELECT EXISTS(SELECT 1 FROM pages p JOIN page_elements e ON e.pageId = p.id WHERE p.documentId = :id)")
    suspend fun hasDocumentElements(id: Long): Boolean

    @Query("DELETE FROM page_elements WHERE pageId = :pageId AND id IN (:ids)")
    suspend fun deleteElements(pageId: Long, ids: List<Long>): Int

    @Query(
        "UPDATE library_items SET name = :name, normalizedName = :normalizedName, " +
            "modifiedAtEpochMillis = MAX(modifiedAtEpochMillis, :now) WHERE id = :documentId AND kind = 'DOCUMENT' AND trashedAtEpochMillis IS NULL",
    )
    suspend fun renameDocument(documentId: Long, name: String, normalizedName: String, now: Long): Int

    @Query("DELETE FROM library_items WHERE id = :documentId AND kind = 'DOCUMENT' AND (trashedAtEpochMillis IS NOT NULL) = :trashed")
    suspend fun deleteDocument(documentId: Long, trashed: Boolean): Int

    @Query("UPDATE pages SET backgroundPayload = :payload WHERE id = :pageId")
    suspend fun updateBackground(pageId: Long, payload: ByteArray): Int

    @Query("UPDATE pages SET bookmarked = :bookmarked WHERE id = :pageId")
    suspend fun updateBookmarked(pageId: Long, bookmarked: Boolean): Int

    @Query("UPDATE pages SET orderKey = :orderKey WHERE id = :pageId")
    suspend fun updatePageOrderKey(pageId: Long, orderKey: Long): Int

    @Query("UPDATE document_states SET layout = :layout WHERE documentId = :documentId")
    suspend fun updateLayout(documentId: Long, layout: String): Int

    @Query("UPDATE resources SET referenceCount = referenceCount + :delta WHERE id = :resourceId AND referenceCount + :delta >= 0")
    suspend fun adjustResourceReferenceCount(resourceId: Long, delta: Long): Int

    @Query("SELECT * FROM resources WHERE referenceCount = 0")
    suspend fun findUnreferencedResources(): List<ResourceEntity>

    @Query("DELETE FROM resources WHERE id = :resourceId AND referenceCount = 0")
    suspend fun deleteUnreferencedResource(resourceId: Long): Int
}
