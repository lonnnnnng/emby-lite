package com.yellowgm.emby.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ItemPagingTest {

    @Test
    fun collectsEveryPageForLongSeasonDirectories() = runBlocking {
        val requestedOffsets = mutableListOf<Int>()
        val result = collectItemPages(limit = 300) { offset, limit ->
            requestedOffsets += offset
            val items = (offset until minOf(offset + limit, 650)).map { EmbyItem(id = "episode-$it") }
            QueryResult(items = items, totalRecordCount = 650)
        }

        assertEquals(650, result.size)
        assertEquals(listOf(0, 300, 600), requestedOffsets)
    }

    @Test
    fun stopsWhenServerIgnoresLaterPageOffset() = runBlocking {
        val requestedOffsets = mutableListOf<Int>()
        val firstPage = (0 until 300).map { EmbyItem(id = "episode-$it") }
        val result = collectItemPages(limit = 300) { offset, _ ->
            requestedOffsets += offset
            QueryResult(items = firstPage, totalRecordCount = 900)
        }

        assertEquals(300, result.size)
        assertEquals(listOf(0, 300), requestedOffsets)
        assertTrue(result.all { it.id.startsWith("episode-") })
    }

    @Test
    fun continuesThroughFullPagesWhenAnOlderServerOmitsTotalCount() = runBlocking {
        val requestedOffsets = mutableListOf<Int>()
        val result = collectItemPages(limit = 2) { offset, limit ->
            requestedOffsets += offset
            val items = when (offset) {
                0 -> listOf(EmbyItem(id = "item-1"), EmbyItem(id = "item-2"))
                2 -> listOf(EmbyItem(id = "item-3"), EmbyItem(id = "item-4"))
                else -> listOf(EmbyItem(id = "item-5"))
            }
            assertEquals(limit, 2)
            QueryResult(items = items)
        }

        assertEquals(listOf(0, 2, 4), requestedOffsets)
        assertEquals(listOf("item-1", "item-2", "item-3", "item-4", "item-5"), result.map(EmbyItem::id))
    }

    @Test
    fun mergesFavoritePagesAndUsesRawResponseLengthForTheNextOffset() {
        val first = mergeItemPage(
            existingItems = emptyList(),
            currentOffset = 0,
            currentTotal = 0,
            response = QueryResult(
                items = listOf(EmbyItem(id = "movie-1"), EmbyItem(id = "movie-2")),
                totalRecordCount = 5,
            ),
            pageSize = 2,
        )
        val second = mergeItemPage(
            existingItems = first.items,
            currentOffset = first.nextOffset,
            currentTotal = first.totalRecordCount,
            response = QueryResult(
                items = listOf(EmbyItem(id = "movie-2"), EmbyItem(id = "movie-3")),
                totalRecordCount = 5,
            ),
            pageSize = 2,
        )

        assertEquals(listOf("movie-1", "movie-2"), first.items.map(EmbyItem::id))
        assertTrue(first.hasMore)
        assertEquals(4, second.nextOffset)
        assertEquals(listOf("movie-1", "movie-2", "movie-3"), second.items.map(EmbyItem::id))
        assertTrue(second.hasMore)
    }

    @Test
    fun stopsAfterAnEmptyPageWhenTheServerDoesNotReturnTotalCount() {
        val page = mergeItemPage(
            existingItems = listOf(EmbyItem(id = "movie-1")),
            currentOffset = 1,
            currentTotal = 0,
            response = QueryResult(),
            pageSize = ITEM_PAGE_SIZE,
        )

        assertEquals(listOf("movie-1"), page.items.map(EmbyItem::id))
        assertEquals(1, page.nextOffset)
        assertEquals(0, page.totalRecordCount)
        assertTrue(!page.hasMore)
    }

    @Test
    fun favoritePagingAdvancesByRawCountWhenIdsAreBlankOrDuplicated() {
        val page = mergeItemPage(
            existingItems = listOf(EmbyItem(id = "movie-1")),
            currentOffset = 2,
            currentTotal = 4,
            response = QueryResult(
                items = listOf(EmbyItem(id = ""), EmbyItem(id = "movie-1"), EmbyItem(id = "movie-2")),
                totalRecordCount = 4,
            ),
            pageSize = ITEM_PAGE_SIZE,
        )

        assertEquals(listOf("movie-1", "movie-2"), page.items.map(EmbyItem::id))
        assertEquals(5, page.nextOffset)
        assertEquals(4, page.totalRecordCount)
        assertTrue(!page.hasMore)
    }
}
