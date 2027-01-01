package com.xsgovo.handwrite.core.document

import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.DocumentSnapshot
import com.xsgovo.handwrite.core.model.DomainResult
import com.xsgovo.handwrite.core.model.FolderId
import com.xsgovo.handwrite.core.model.LibraryFolder
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.Page
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.ResourceId
import kotlinx.coroutines.flow.Flow

/** 文档、页面与元素数据的读写契约；失败统一以 [DomainResult] 报告。 */
interface DocumentRepository {
    fun observeDocuments(includeTrashed: Boolean = false): Flow<List<Document>>

    fun observeFolders(): Flow<List<LibraryFolder>>

    suspend fun createFolder(name: DisplayName, moveId: DocumentId? = null): DomainResult<FolderId>

    suspend fun renameFolder(id: FolderId, name: DisplayName): DomainResult<Unit>

    /** 解除所有笔记的分类，保留笔记及回收状态。 */
    suspend fun deleteFolder(id: FolderId): DomainResult<Unit>

    suspend fun moveDocument(documentId: DocumentId, folderId: FolderId?): DomainResult<Unit>

    suspend fun trashDocument(documentId: DocumentId): DomainResult<Unit>

    suspend fun restoreDocument(documentId: DocumentId): DomainResult<Unit>

    /** 仅永久删除仍在回收站中的指定笔记。 */
    suspend fun purgeTrash(ids: List<DocumentId>): DomainResult<Unit>

    fun observeDocument(documentId: DocumentId): Flow<Document?>

    fun observePage(pageId: PageId): Flow<PageContent?>

    /** 观察文档的全部页面，每项含该页元素；与 [observePage] 的区别是覆盖整个文档而非单页。 */
    fun observePageContents(documentId: DocumentId): Flow<List<PageContent>>

    suspend fun loadSnapshot(documentId: DocumentId): DomainResult<DocumentSnapshot>

    suspend fun createDocument(
        name: DisplayName,
        size: LogicalSize,
        background: PageBackground,
        nowEpochMillis: Long,
        layout: NoteLayout = NoteLayout.HORIZONTAL,
        folderId: FolderId? = null,
    ): DomainResult<DocumentId>

    suspend fun updateLayout(documentId: DocumentId, layout: NoteLayout): DomainResult<Unit>

    /** 首页作为目标页背景，其余页紧接目标页插入，返回包含实际页面 ID 的可逆命令。 */
    suspend fun importPdf(
        documentId: DocumentId,
        pageId: PageId,
        resourceId: ResourceId,
        pageCount: Int,
    ): DomainResult<DocumentCommand.ImportPdf>

    suspend fun renameDocument(documentId: DocumentId, name: DisplayName): DomainResult<Unit>

    /** 仅当编辑器草稿仍为空且未回收时删除，返回是否实际清理。 */
    suspend fun discardBlankDocument(documentId: DocumentId): DomainResult<Boolean>

    suspend fun addPage(
        documentId: DocumentId,
        size: LogicalSize,
        background: PageBackground,
        nowEpochMillis: Long,
    ): DomainResult<Page>

    suspend fun deletePage(documentId: DocumentId, pageId: PageId): DomainResult<Unit>

    // 页面移动以目标位置索引表达：页面以 orderKey 排序，不以数组位置作为身份。
    suspend fun movePage(documentId: DocumentId, pageId: PageId, toIndex: Int): DomainResult<Unit>

    suspend fun setPageBookmarked(
        documentId: DocumentId,
        pageId: PageId,
        bookmarked: Boolean,
    ): DomainResult<Unit>

    suspend fun updateLastActivePage(documentId: DocumentId, pageId: PageId): DomainResult<Unit>

    /** 在同一事务中最多追加一页，以实际页面 ID 构造并执行元素命令。目标索引不允许跳过空页。 */
    suspend fun applyWithPages(
        documentId: DocumentId,
        throughIndex: Int,
        background: PageBackground,
        buildCommand: (List<Page>) -> DocumentCommand.ReplaceElements,
    ): DomainResult<DocumentCommand.ReplaceElements>

    /** 应用元素或背景修改，调用方据此维护撤销/重做历史。 */
    suspend fun apply(command: DocumentCommand): DomainResult<Unit>
}
