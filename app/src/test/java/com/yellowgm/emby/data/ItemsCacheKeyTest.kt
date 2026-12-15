package com.yellowgm.emby.data

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemsCacheKeyTest {
    private fun key(serverUrl: String, userId: String, sortOrder: String = "Ascending") = ItemsCacheKey(
        serverUrl = serverUrl,
        userId = userId,
        parentId = "same-library-id",
        includeItemTypes = "Movie",
        startIndex = 0,
        limit = 48,
        sortBy = "SortName",
        sortOrder = sortOrder,
        recursive = false,
        filters = null,
    )

    @Test
    fun identicalLibrariesFromDifferentAccountsDoNotShareCachedItems() {
        assertNotEquals(key("http://one", "user-a"), key("http://one", "user-b"))
        assertNotEquals(key("http://one", "user-a"), key("http://two", "user-a"))
    }

    @Test
    fun sortOrderIsPartOfTheCachedQuery() {
        assertNotEquals(key("http://one", "user-a"), key("http://one", "user-a", "Descending"))
    }
}
