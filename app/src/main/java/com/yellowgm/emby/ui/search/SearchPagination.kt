package com.yellowgm.emby.ui.search

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.QueryResult

internal const val SEARCH_PAGE_SIZE = 60

internal data class SearchPageState(
    val items: List<EmbyItem>,
    val nextOffset: Int,
    val totalRecordCount: Int,
    val hasMore: Boolean,
)

internal fun mergeSearchPage(
    existingItems: List<EmbyItem>,
    currentOffset: Int,
    currentTotal: Int,
    response: QueryResult,
    pageSize: Int = SEARCH_PAGE_SIZE,
): SearchPageState {
    val received = response.items
    val nextOffset = currentOffset + received.size
    val total = response.totalRecordCount.takeIf { it > 0 } ?: currentTotal
    val incoming = received.filter { it.id.isNotBlank() }
    val merged = (if (currentOffset == 0) emptyList() else existingItems)
        .plus(incoming)
        .distinctBy(EmbyItem::id)
    // long：游标按服务端原始条数推进，去重只影响展示；缺省总数时用满页判断并在空页停止。
    val hasMore = received.isNotEmpty() && if (total > 0) {
        nextOffset < total
    } else {
        received.size >= pageSize
    }
    return SearchPageState(merged, nextOffset, total, hasMore)
}
