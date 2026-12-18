package com.yellowgm.emby.ui.search

import com.yellowgm.emby.data.StoredAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestVersionTest {
    @Test
    fun hidesPrivateSourcesOnlyFromAggregateSearch() {
        val home = StoredAccount(id = "home", serverUrl = "https://home.example", userId = "one", userName = "Home")
        val hidden = home.copy(id = "hidden", userId = "two", hiddenFromAggregate = true)
        val backup = home.copy(id = "backup", serverUrl = "https://backup.example")
        val accounts = listOf(home, hidden, backup)

        assertEquals(listOf(home, backup), searchSources(accounts, home.id, aggregate = true))
        assertEquals(listOf(hidden), searchSources(accounts, hidden.id, aggregate = false))
        assertEquals(emptyList<StoredAccount>(), searchSources(accounts, "removed", aggregate = false))
    }

    @Test
    fun olderQueryCannotPublishAfterNewerQueryStarts() {
        val version = SearchRequestVersion()
        val oldRequest = version.next()
        val currentRequest = version.next()

        assertFalse(version.isCurrent(oldRequest))
        assertTrue(version.isCurrent(currentRequest))
    }

    @Test
    fun clearingSearchInvalidatesInFlightRequest() {
        val version = SearchRequestVersion()
        val inFlight = version.next()

        version.next()

        assertFalse(version.isCurrent(inFlight))
    }
}
