package com.xsgovo.handwrite.core.model

enum class NoteLayout {
    HORIZONTAL,
    VERTICAL,
    INFINITE,
}

data class Document(
    val id: DocumentId,
    val name: DisplayName,
    val createdAtEpochMillis: Long,
    val modifiedAtEpochMillis: Long,
    val lastActivePageId: PageId,
    val layout: NoteLayout = NoteLayout.HORIZONTAL,
) {
    init {
        require(createdAtEpochMillis >= 0)
        require(modifiedAtEpochMillis >= createdAtEpochMillis)
    }
}

data class Page(
    val id: PageId,
    val documentId: DocumentId,
    val orderKey: Long,
    val size: LogicalSize,
    val background: PageBackground,
    val bookmarked: Boolean = false,
)

data class PageContent(
    val page: Page,
    val elements: List<PageElement>,
) {
    init {
        require(elements.all { it.pageId == page.id })
        require(elements.zipWithNext().all { (left, right) -> left.orderKey <= right.orderKey })
    }
}

data class DocumentSnapshot(
    val document: Document,
    val pages: List<PageContent>,
) {
    init {
        require(pages.isNotEmpty())
        require(pages.all { it.page.documentId == document.id })
        require(pages.zipWithNext().all { (left, right) -> left.page.orderKey <= right.page.orderKey })
    }
}
