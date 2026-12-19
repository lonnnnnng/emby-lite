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
}
