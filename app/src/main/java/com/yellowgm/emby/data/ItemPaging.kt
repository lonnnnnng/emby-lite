package com.yellowgm.emby.data

internal const val ITEM_PAGE_SIZE = 60

internal data class ItemPage(
    val items: List<EmbyItem>,
    val nextOffset: Int,
    val totalRecordCount: Int,
    val hasMore: Boolean,
)

internal fun mergeItemPage(
    existingItems: List<EmbyItem>,
    currentOffset: Int,
    currentTotal: Int,
    response: QueryResult,
    pageSize: Int,
): ItemPage {
    require(pageSize > 0)
    val received = response.items
    val nextOffset = currentOffset + received.size
    val total = response.totalRecordCount.takeIf { it > 0 } ?: currentTotal
    val merged = (if (currentOffset == 0) emptyList() else existingItems)
        .plus(received.filter { it.id.isNotBlank() })
        .distinctBy(EmbyItem::id)
    // long：服务端总数缺失时只把满页视作可能还有后续，下一次空页会结束请求，避免死循环。
    val hasMore = received.isNotEmpty() && if (total > 0) nextOffset < total else received.size >= pageSize
    return ItemPage(merged, nextOffset, total, hasMore)
}
