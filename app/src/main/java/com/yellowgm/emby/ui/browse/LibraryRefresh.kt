package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.EmbyItem

internal data class LibraryRefreshMerge(
    val items: List<EmbyItem>,
    val keptExistingTail: Boolean,
)

internal fun mergeLibraryRefresh(
    currentItems: List<EmbyItem>,
    currentTotal: Int,
    refreshedItems: List<EmbyItem>,
    refreshedTotal: Int,
    preserveLoadedPages: Boolean,
): LibraryRefreshMerge {
    val sameFirstPage = preserveLoadedPages &&
        currentItems.take(refreshedItems.size).map { it.id } == refreshedItems.map { it.id } &&
        currentTotal == refreshedTotal
    val merged = if (sameFirstPage) {
        refreshedItems + currentItems.drop(refreshedItems.size)
    } else {
        refreshedItems
    }
    // long：同一首屏和总数均未变化时保留后续已加载卡片，刷新不会把用户停留的网格位置清空。
    return LibraryRefreshMerge(merged.distinctBy { it.id }, keptExistingTail = sameFirstPage)
}

// long：服务端分页游标按原始响应长度推进，即使页面去重后没有增加可见卡片也要继续拉取下一页。
internal fun nextLibraryPageOffset(reset: Boolean, currentOffset: Int, responseSize: Int, keptExistingTail: Boolean): Int = when {
    keptExistingTail -> currentOffset
    reset -> responseSize
    else -> currentOffset + responseSize
}

// long：旧 Emby 可能省略 TotalRecordCount。满页继续探测，短页或空页才结束，避免把首屏误判成完整媒体库。
internal fun libraryPageHasMore(offset: Int, responseSize: Int, total: Int, pageSize: Int = 100): Boolean {
    if (responseSize <= 0) return false
    val next = offset + responseSize
    return if (total > 0) next < total else responseSize >= pageSize
}

// long：刷新若保留了旧尾页，下一页游标已经越过首屏；按该游标和新总数判断，避免重复请求空页。
internal fun libraryRefreshHasMore(
    refreshedPageSize: Int,
    refreshedTotal: Int,
    keptExistingTail: Boolean,
    retainedPageCursor: Int,
    previousCanLoadMore: Boolean,
    pageSize: Int = 100,
): Boolean = when {
    !keptExistingTail -> libraryPageHasMore(0, refreshedPageSize, refreshedTotal, pageSize)
    refreshedTotal > 0 -> retainedPageCursor < refreshedTotal
    else -> previousCanLoadMore
}

// long：后续空页的缺失总数不能抹掉首屏已确认的数量，第一页真正为空时仍显示空结果。
internal fun libraryPageTotalAfterResponse(
    previousTotal: Int,
    responseOffset: Int,
    responseSize: Int,
    responseTotal: Int,
): Int = if (responseOffset > 0 && responseSize == 0 && responseTotal <= 0 && previousTotal > 0) {
    previousTotal
} else {
    responseTotal
}
