package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.HomeCarouselSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseRequestTrackerTest {
    @Test
    fun homeReloadsAfterExplicitRefreshButNotWhenReturningToTheSameTab() {
        val tracker = BrowseRequestTracker()
        val first = HomeRequestKey(refresh = 0, sessionGeneration = 0)

        assertTrue(tracker.shouldLoadHome(first))
        tracker.markHomeAttempted(first)
        assertFalse(tracker.shouldLoadHome(first))
        assertTrue(tracker.shouldLoadHome(first.copy(refresh = 1)))
        assertTrue(tracker.shouldLoadHome(first.copy(sessionGeneration = 1)))
    }

    @Test
    fun carouselRetriesAndManualRefreshAreDistinctFromTabReentry() {
        val tracker = BrowseRequestTracker()
        val first = HomeCarouselRequestKey(0, 0, HomeCarouselSource.LATEST, 0)
        val retry = first.copy(retry = 1)
        val refresh = retry.copy(refresh = 1)

        assertTrue(tracker.shouldLoadCarousel(first))
        tracker.markCarouselAttempted(first)
        assertFalse(tracker.shouldLoadCarousel(first))
        assertTrue(tracker.shouldLoadCarousel(retry))
        tracker.markCarouselAttempted(retry)
        assertFalse(tracker.shouldLoadCarousel(retry))
        assertTrue(tracker.shouldLoadCarousel(refresh))
        assertTrue(tracker.shouldLoadCarousel(retry.copy(sessionGeneration = 1)))
    }
}
