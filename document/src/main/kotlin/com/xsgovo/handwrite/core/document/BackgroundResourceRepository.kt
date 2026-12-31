package com.xsgovo.handwrite.core.document

import com.xsgovo.handwrite.core.model.DomainResult
import com.xsgovo.handwrite.core.model.ResourceId
import java.io.InputStream

data class StoredResource(
    val id: ResourceId,
    val sha256: String,
    val mimeType: String,
    val absolutePath: String,
    val byteSize: Long,
)

fun interface ResourceInput {
    fun open(): InputStream
}

/**
 * 图片和 PDF 的导入与查找契约。同字节内容按哈希去重，文档写入方维护背景和图片元素的引用计数。
 */
interface BackgroundResourceRepository {
    suspend fun import(
        mimeType: String,
        input: ResourceInput,
    ): DomainResult<StoredResource>

    suspend fun find(resourceId: ResourceId): DomainResult<StoredResource>

    suspend fun pruneUnreferenced(): DomainResult<Unit>
}
