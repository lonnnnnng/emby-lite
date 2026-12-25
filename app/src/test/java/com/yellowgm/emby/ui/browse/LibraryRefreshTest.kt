package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.EmbyItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRefreshTest {
    private fun item(id: String) = EmbyItem(id = id, name = id)

    @Test
    fun duplicateOnlyPageStillAdvancesTheServerCursor() {
        assertEquals(200, nextLibraryPageOffset(reset = false, currentOffset = 100, responseSize = 100,
            keptExistingTail = false))
        assertEquals(100, nextLibraryPageOffset(reset = true, currentOffset = 300, responseSize = 100,
            keptExistingTail = false))
        assertEquals(300, nextLibraryPageOffset(reset = true, currentOffset = 300, responseSize = 100,
            keptExistingTail = true))
    }

    @Test
    fun unchangedFirstPageKeepsLoadedTailAndUpdatesRefreshedItems() {
        val merged = mergeLibraryRefresh(
            currentItems = listOf(item("first"), item("second"), item("third"), item("fourth")),
            currentTotal = 8,
            refreshedItems = listOf(item("first"), item("second")),
            refreshedTotal = 8,
            preserveLoadedPages = true,
        )

        assertTrue(merged.keptExistingTail)
        assertEquals(listOf("first", "second", "third", "fourth"), merged.items.map { it.id })
    }

    @Test
    fun changedFirstPageDropsOldTailSoFilteredResultsCannotLeak() {
        val merged = mergeLibraryRefresh(
            currentItems = listOf(item("old-first"), item("old-second"), item("old-tail")),
            currentTotal = 8,
            refreshedItems = listOf(item("new-first"), item("new-second")),
            refreshedTotal = 8,
            preserveLoadedPages = true,
        )

        assertFalse(merged.keptExistingTail)
        assertEquals(listOf("new-first", "new-second"), merged.items.map { it.id })
    }

    @Test
    fun changedTotalDropsOldPagesEvenWhenFirstPageMatches() {
        val merged = mergeLibraryRefresh(
            currentItems = listOf(item("first"), item("second"), item("old-tail")),
            currentTotal = 8,
            refreshedItems = listOf(item("first"), item("second")),
            refreshedTotal = 9,
            preserveLoadedPages = true,
        )

        assertFalse(merged.keptExistingTail)
        assertEquals(listOf("first", "second"), merged.items.map { it.id })
    }

    @Test
    fun missingTotalKeepsAFullPageEligibleForAnotherRequest() {
        assertTrue(libraryPageHasMore(0, 100, 0, 100))
        assertFalse(libraryPageHasMore(0, 99, 0, 100))
        assertFalse(libraryPageHasMore(100, 100, 100, 100))
    }

    @Test
    fun refreshUsesRetainedCursorWhenLoadedTailIsPreserved() {
        assertFalse(libraryRefreshHasMore(
            refreshedPageSize = 100,
            refreshedTotal = 101,
            keptExistingTail = true,
            retainedPageCursor = 101,
            previousCanLoadMore = true,
            pageSize = 100,
        ))
        assertTrue(libraryRefreshHasMore(
            refreshedPageSize = 100,
            refreshedTotal = 101,
            keptExistingTail = true,
            retainedPageCursor = 100,
            previousCanLoadMore = true,
            pageSize = 100,
        ))
    }

    @Test
    fun refreshWithoutTotalKeepsPreviousPaginationStateOnlyWhenTailIsPreserved() {
        assertFalse(libraryRefreshHasMore(100, 0, true, 100, false, 100))
        assertTrue(libraryRefreshHasMore(100, 0, true, 100, true, 100))
        assertTrue(libraryRefreshHasMore(100, 0, false, 100, false, 100))
    }

    @Test
    fun emptyLaterPageCannotErasePreviouslyKnownTotal() {
        assertEquals(101, libraryPageTotalAfterResponse(
            previousTotal = 101,
            responseOffset = 101,
            responseSize = 0,
            responseTotal = 0,
        ))
        assertEquals(0, libraryPageTotalAfterResponse(
            previousTotal = 101,
            responseOffset = 0,
            responseSize = 0,
            responseTotal = 0,
        ))
    }
}
