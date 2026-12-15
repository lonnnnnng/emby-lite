package com.yellowgm.emby.ui.search

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SearchRequestVersionTest {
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
