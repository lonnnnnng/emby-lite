package com.yellowgm.emby.ui.search

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.QueryResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchPaginationTest {
    @Test
    fun firstPageRetainsServerTotalAndOffersMoreResults() {
        val page = mergeSearchPage(
            existingItems = emptyList(),
            currentOffset = 0,
            currentTotal = 0,
            response = QueryResult(items = listOf(EmbyItem(id = "1"), EmbyItem(id = "2")), totalRecordCount = 5),
            pageSize = 2,
        )

        assertEquals(listOf("1", "2"), page.items.map(EmbyItem::id))
        assertEquals(2, page.nextOffset)
        assertEquals(5, page.totalRecordCount)
        assertTrue(page.hasMore)
    }

    @Test
    fun nextOffsetUsesRawPageLengthWhileVisibleItemsAreDeduplicated() {
        val page = mergeSearchPage(
            existingItems = listOf(EmbyItem(id = "1"), EmbyItem(id = "2")),
            currentOffset = 2,
            currentTotal = 4,
            response = QueryResult(items = listOf(EmbyItem(id = "2"), EmbyItem(id = "3")), totalRecordCount = 4),
            pageSize = 2,
        )

        assertEquals(listOf("1", "2", "3"), page.items.map(EmbyItem::id))
        assertEquals(4, page.nextOffset)
        assertFalse(page.hasMore)
    }

    @Test
    fun emptyPageStopsPagingAndKeepsExistingItems() {
        val page = mergeSearchPage(
            existingItems = listOf(EmbyItem(id = "1")),
            currentOffset = 1,
            currentTotal = 8,
            response = QueryResult(items = emptyList(), totalRecordCount = 8),
            pageSize = 2,
        )

        assertEquals(listOf("1"), page.items.map(EmbyItem::id))
        assertEquals(1, page.nextOffset)
        assertFalse(page.hasMore)
    }

    @Test
    fun missingTotalFallsBackToFullPageThenStopsOnShortPage() {
        val full = mergeSearchPage(
            emptyList(), 0, 0,
            QueryResult(items = listOf(EmbyItem(id = "1"), EmbyItem(id = "2"))),
            pageSize = 2,
        )
        val last = mergeSearchPage(
            full.items, full.nextOffset, full.totalRecordCount,
            QueryResult(items = listOf(EmbyItem(id = "3"))),
            pageSize = 2,
        )

        assertTrue(full.hasMore)
        assertFalse(last.hasMore)
        assertEquals(listOf("1", "2", "3"), last.items.map(EmbyItem::id))
    }

    @Test
    fun searchResultsContinuePastTheSixtyItemFirstPage() {
        val firstItems = (1..60).map { EmbyItem(id = it.toString()) }
        val first = mergeSearchPage(
            existingItems = emptyList(),
            currentOffset = 0,
            currentTotal = 0,
            response = QueryResult(items = firstItems, totalRecordCount = 67),
        )
        val second = mergeSearchPage(
            existingItems = first.items,
            currentOffset = first.nextOffset,
            currentTotal = first.totalRecordCount,
            response = QueryResult(items = (61..67).map { EmbyItem(id = it.toString()) }, totalRecordCount = 67),
        )

        assertEquals(60, first.nextOffset)
        assertTrue(first.hasMore)
        assertEquals(67, second.items.size)
        assertEquals(67, second.nextOffset)
        assertFalse(second.hasMore)
    }
}
