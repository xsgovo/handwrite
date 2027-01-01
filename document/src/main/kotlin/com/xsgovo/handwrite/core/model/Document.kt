package com.xsgovo.handwrite.core.model

enum class NoteLayout {
    HORIZONTAL,
    VERTICAL,
    INFINITE,
}

data class LibraryFolder(val id: FolderId, val name: DisplayName)

data class Document(
    val id: DocumentId,
    val name: DisplayName,
    val createdAtEpochMillis: Long,
    val modifiedAtEpochMillis: Long,
    val lastActivePageId: PageId,
    val layout: NoteLayout = NoteLayout.HORIZONTAL,
    val folderId: FolderId? = null,
    val trashedAtEpochMillis: Long? = null,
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

data class ImageElement(
    override val id: ElementId,
    override val pageId: PageId,
    override val orderKey: Long,
    val resourceId: ResourceId,
    val bounds: LogicalRect,
    val rotation: Float = 0f,
    val crop: LogicalRect = FULL_IMAGE,
) : PageElement {
    init {
        require(bounds.left < bounds.right && bounds.top < bounds.bottom)
        require(rotation.isFinite())
        require(crop.left >= 0 && crop.top >= 0 && crop.right <= CROP_UNIT && crop.bottom <= CROP_UNIT)
        require(crop.left < crop.right && crop.top < crop.bottom)
    }

    companion object {
        const val CROP_UNIT = 100_000
        val FULL_IMAGE = LogicalRect(0, 0, CROP_UNIT, CROP_UNIT)
    }
}

data class TextElement(
    override val id: ElementId,
    override val pageId: PageId,
    override val orderKey: Long,
    val origin: LogicalPoint,
    val width: Int,
    val fontSize: Int,
    val argb: Int,
    val text: String,
    val scale: Float = 1f,
    val rotation: Float = 0f,
) : PageElement {
    init {
        require(width > 0 && fontSize > 0 && text.isNotBlank())
        require(scale.isFinite() && scale > 0f && rotation.isFinite())
    }
}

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
