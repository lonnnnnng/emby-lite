package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AggregateFeedCacheTest {
    @Test
    fun invalidationIsScopedToTheChangedAccountAndFeed() {
        val cache = AggregateFeedCache()
        val resumeKey = AggregateFeedCache.Key("account-a", EmbyRepository.Feed.RESUME)
        val favoritesKey = AggregateFeedCache.Key("account-a", EmbyRepository.Feed.FAVORITES)
        val otherAccountKey = AggregateFeedCache.Key("account-b", EmbyRepository.Feed.RESUME)
        cacheItem(cache, resumeKey, EmbyItem(id = "resume"))
        cacheItem(cache, favoritesKey, EmbyItem(id = "favorite"))
        cacheItem(cache, otherAccountKey, EmbyItem(id = "other"))

        cache.invalidate("account-a", setOf(EmbyRepository.Feed.RESUME))

        assertEquals(1L, cache.revision(resumeKey))
        assertEquals(0L, cache.revision(favoritesKey))
        assertNull(cache.cached(resumeKey))
        assertEquals(listOf(EmbyItem(id = "favorite")), cache.cached(favoritesKey))
        assertEquals(listOf(EmbyItem(id = "other")), cache.cached(otherAccountKey))
    }

    @Test
    fun inFlightResponseCannotRestoreItemsAfterInvalidation() {
        val cache = AggregateFeedCache()
        val key = AggregateFeedCache.Key("account-a", EmbyRepository.Feed.RESUME)
        val oldRequest = cache.beginRequest(key)

        cache.invalidate("account-a", setOf(EmbyRepository.Feed.RESUME))

        assertFalse(cache.cacheIfCurrent(key, oldRequest, listOf(EmbyItem(id = "stale")), accountExists = true))
        assertNull(cache.cached(key))
    }

    @Test
    fun onlyLatestRequestCanReplaceTheCachedSnapshot() {
        val cache = AggregateFeedCache()
        val key = AggregateFeedCache.Key("account-a", EmbyRepository.Feed.FAVORITES)
        val older = cache.beginRequest(key)
        val newer = cache.beginRequest(key)

        assertFalse(cache.cacheIfCurrent(key, older, listOf(EmbyItem(id = "old")), accountExists = true))
        assertTrue(cache.cacheIfCurrent(key, newer, listOf(EmbyItem(id = "new")), accountExists = true))
        assertEquals(listOf(EmbyItem(id = "new")), cache.cached(key))
    }

    @Test
    fun cacheReadAndResponseAreRejectedAfterInvalidation() {
        val cache = AggregateFeedCache()
        val key = AggregateFeedCache.Key("account-a", EmbyRepository.Feed.RESUME)
        cacheItem(cache, key, EmbyItem(id = "old"))
        val request = cache.beginRequest(key)
        assertEquals(listOf(EmbyItem(id = "old")), cache.cachedIfCurrent(key, request))
        cache.invalidate("account-a", setOf(EmbyRepository.Feed.RESUME))

        assertNull(cache.cachedIfCurrent(key, request))
        assertFalse(cache.isCurrent(key, request))
        assertFalse(cache.cacheIfCurrent(key, request, listOf(EmbyItem(id = "stale")), accountExists = true))
    }

    private fun cacheItem(cache: AggregateFeedCache, key: AggregateFeedCache.Key, item: EmbyItem) {
        val request = cache.beginRequest(key)
        assertTrue(cache.cacheIfCurrent(key, request, listOf(item), accountExists = true))
    }
}
