package com.yellowgm.emby.data

import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertEquals
import org.junit.Test

class ItemsCacheKeyTest {
    private fun key(serverUrl: String, userId: String, sortOrder: String = "Ascending") = ItemsCacheKey(
        serverUrl = serverUrl,
        userId = userId,
        tokenFingerprint = "token-$userId",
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
    fun firstPageRefreshInvalidatesOnlyLaterPagesOfTheSameQuery() {
        val firstPage = key("http://one", "user-a")
        val laterPage = firstPage.copy(startIndex = 100)
        val anotherUserPage = laterPage.copy(userId = "user-b")
        val anotherFilterPage = laterPage.copy(filters = "IsFavorite")

        assertEquals(true, isLaterPageOfItemsQuery(laterPage, firstPage))
        assertEquals(false, isLaterPageOfItemsQuery(firstPage, firstPage))
        assertEquals(false, isLaterPageOfItemsQuery(anotherUserPage, firstPage))
        assertEquals(false, isLaterPageOfItemsQuery(anotherFilterPage, firstPage))
    }

    @Test
    fun staleInFlightPageCannotReplaceARefreshedCacheGeneration() {
        assertEquals(false, isCurrentItemsCacheGeneration(requestGeneration = 3, currentGeneration = 4))
        assertEquals(true, isCurrentItemsCacheGeneration(requestGeneration = 4, currentGeneration = 4))
    }

    @Test
    fun sortOrderIsPartOfTheCachedQuery() {
        assertNotEquals(key("http://one", "user-a"), key("http://one", "user-a", "Descending"))
    }

    @Test
    fun rotatedTokensDoNotReusePersistedItemsFromThePreviousCredential() {
        val key = key("http://one", "user-a")
        assertNotEquals(key, key.copy(tokenFingerprint = "rotated-token"))
    }

    @Test
    fun facetSelectionsUseStableOrderAndDifferentServerSeparators() {
        val base = key("http://one", "user-a")
        val facets = LibraryFacets(
            setOf("9", "2"), setOf("2026", "2024"), setOf("TV-PG", "TV-14"), setOf("studio-b", "studio-a"), setOf("Drama", "Sci-Fi"),
        )
        val reordered = LibraryFacets(
            setOf("2", "9"), setOf("2024", "2026"), setOf("TV-14", "TV-PG"), setOf("studio-a", "studio-b"), setOf("Sci-Fi", "Drama"),
        )

        assertNotEquals(base, base.copy(facets = facets))
        assertEquals(base.copy(facets = facets), base.copy(facets = reordered))
        assertEquals(mapOf(
            "GenreIds" to "2,9", "Years" to "2024,2026", "OfficialRatings" to "TV-14|TV-PG",
            "StudioIds" to "studio-a|studio-b", "Tags" to "Drama|Sci-Fi",
        ),
            facets.queryParameters().toMap())
    }

    @Test
    fun studioAndTagFacetsUseEmbyCollectionEndpoints() {
        assertEquals("/Studios", LibraryFacet.STUDIO.path)
        assertEquals("/Tags", LibraryFacet.TAG.path)
    }
}
