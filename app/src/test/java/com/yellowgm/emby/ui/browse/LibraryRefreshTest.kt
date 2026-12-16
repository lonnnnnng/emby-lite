package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.EmbyItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LibraryRefreshTest {
    private fun item(id: String) = EmbyItem(id = id, name = id)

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
}
