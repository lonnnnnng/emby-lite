package com.yellowgm.emby.di

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImageCacheExpiryManagerTest {
    @Test
    fun cacheExpiresAtTheConfiguredDayBoundary() {
        val lastClearedAt = 10_000L
        val oneDay = 24L * 60L * 60L * 1000L

        assertFalse(imageCacheExpired(lastClearedAt, lastClearedAt + oneDay - 1L, 1))
        assertTrue(imageCacheExpired(lastClearedAt, lastClearedAt + oneDay, 1))
    }

    @Test
    fun disabledExpiryAndClockRollbackDoNotClearCache() {
        assertFalse(imageCacheExpired(10_000L, 100_000L, 0))
        assertFalse(imageCacheExpired(10_000L, 9_999L, 1))
        assertFalse(imageCacheExpired(0L, 100_000L, 1))
    }
}
