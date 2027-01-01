package com.xsgovo.handwrite.core.data.db

import android.util.Log
import com.google.protobuf.InvalidProtocolBufferException
import com.xsgovo.handwrite.core.data.codec.PayloadCodec
import com.xsgovo.handwrite.core.model.DisplayName
import com.xsgovo.handwrite.core.model.Document
import com.xsgovo.handwrite.core.model.DocumentId
import com.xsgovo.handwrite.core.model.ElementId
import com.xsgovo.handwrite.core.model.FolderId
import com.xsgovo.handwrite.core.model.LibraryFolder
import com.xsgovo.handwrite.core.model.ImageElement
import com.xsgovo.handwrite.core.model.TextElement
import com.xsgovo.handwrite.core.model.LogicalSize
import com.xsgovo.handwrite.core.model.NameResult
import com.xsgovo.handwrite.core.model.Page
import com.xsgovo.handwrite.core.model.NoteLayout
import com.xsgovo.handwrite.core.model.PageBackground
import com.xsgovo.handwrite.core.model.PageContent
import com.xsgovo.handwrite.core.model.PageElement
import com.xsgovo.handwrite.core.model.PageId
import com.xsgovo.handwrite.core.model.StrokeElement

internal fun LibraryItemEntity.toFolder() = LibraryFolder(FolderId(id), persistedName(name))

internal fun DocumentBundle.toDomain(): Document = Document(
    id = DocumentId(item.id),
    name = persistedName(item.name),
    createdAtEpochMillis = item.createdAtEpochMillis,
    modifiedAtEpochMillis = item.modifiedAtEpochMillis,
    lastActivePageId = PageId(state.lastActivePageId),
    folderId = item.folderId?.let(::FolderId),
    trashedAtEpochMillis = item.trashedAtEpochMillis,
    layout = NoteLayout.entries.firstOrNull { it.name == state.layout } ?: NoteLayout.HORIZONTAL,
)

internal fun PageBundle.toDomain(): PageContent {
    val domainPage = page.toDomain()
    return PageContent(
        page = domainPage,
        elements = elements.sortedBy(PageElementEntity::orderKey).mapNotNull(PageElementEntity::toDomain),
    )
}

internal fun PageEntity.toDomain(): Page = Page(
    id = PageId(id),
    documentId = DocumentId(documentId),
    orderKey = orderKey,
    size = LogicalSize(logicalWidth, logicalHeight),
    background = persistedBackground(backgroundPayload),
    bookmarked = bookmarked,
)

internal fun PageElement.toEntity(): PageElementEntity = when (this) {
    is TextElement -> PageElementEntity(
        id.value, pageId.value, orderKey, PageElementTypes.TEXT, PayloadCodec.TEXT_PAYLOAD_VERSION, PayloadCodec.encodeText(this),
    )
    is ImageElement -> PageElementEntity(
        id = id.value,
        pageId = pageId.value,
        orderKey = orderKey,
        type = PageElementTypes.IMAGE,
        payloadVersion = PayloadCodec.IMAGE_PAYLOAD_VERSION,
        payload = PayloadCodec.encodeImage(this),
    )
    is StrokeElement -> PageElementEntity(
        id = id.value,
        pageId = pageId.value,
        orderKey = orderKey,
        type = PageElementTypes.STROKE,
        payloadVersion = PayloadCodec.STROKE_PAYLOAD_VERSION,
        payload = PayloadCodec.encodeStroke(this),
    )
    else -> error("Unsupported page element: ${this::class.qualifiedName}")
}

// One unreadable row must not break the whole library or page observation flow.
private fun persistedName(raw: String): DisplayName = when (val result = DisplayName.create(raw)) {
    is NameResult.Valid -> result.name
    is NameResult.Invalid -> {
        Log.w(LOG_TAG, "Falling back to default name after invalid persisted name (${result.problem})")
        (DisplayName.create(DEFAULT_DOCUMENT_NAME) as NameResult.Valid).name
    }
}

private fun persistedBackground(payload: ByteArray): PageBackground = try {
    PayloadCodec.decodeBackground(payload)
} catch (exception: InvalidProtocolBufferException) {
    Log.w(LOG_TAG, "Falling back to solid background after unreadable background payload", exception)
    PageBackground.Solid()
}

internal fun PageElementEntity.toDomain(): PageElement? {
    return try {
        when {
            type == PageElementTypes.IMAGE && payloadVersion == PayloadCodec.IMAGE_PAYLOAD_VERSION -> {
                PayloadCodec.decodeImage(payload, ElementId(id), PageId(pageId), orderKey)
            }
            type == PageElementTypes.TEXT && payloadVersion == PayloadCodec.TEXT_PAYLOAD_VERSION -> {
                PayloadCodec.decodeText(payload, ElementId(id), PageId(pageId), orderKey)
            }
            type == PageElementTypes.STROKE && payloadVersion == PayloadCodec.STROKE_PAYLOAD_VERSION -> {
                PayloadCodec.decodeStroke(payload, ElementId(id), PageId(pageId), orderKey)
            }
            else -> {
                Log.w(LOG_TAG, "Skipping unsupported element: $type v$payloadVersion")
                null
            }
        }
    } catch (exception: InvalidProtocolBufferException) {
        Log.w(LOG_TAG, "Skipping element with unreadable payload", exception)
        null
    } catch (exception: IllegalArgumentException) {
        Log.w(LOG_TAG, "Skipping element with out-of-range payload values", exception)
        null
    }
}

private const val LOG_TAG = "EntityMappers"
// 数据行名称缺失时的落库回退名：写入数据库后不随界面语言变化，因此不用字符串资源。
private const val DEFAULT_DOCUMENT_NAME = "未命名文档"
