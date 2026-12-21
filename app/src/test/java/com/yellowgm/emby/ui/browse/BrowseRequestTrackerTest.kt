package com.yellowgm.emby.ui.browse

import com.yellowgm.emby.data.HomeCarouselSource
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowseRequestTrackerTest {
    @Test
    fun homeStartupGateReleasesAfterAllRequiredSnapshotsArrive() {
        val gate = HomeStartupGate()
        val required = setOf(HomeStartupPart.CAROUSEL, HomeStartupPart.LIBRARIES, HomeStartupPart.RESUME, HomeStartupPart.LAYOUT)
        gate.begin(sessionGeneration = 0, required = required)
        gate.complete(0, HomeStartupPart.CAROUSEL)
        gate.complete(0, HomeStartupPart.RESUME)
        gate.complete(0, HomeStartupPart.LIBRARIES)
        assertFalse(gate.isReady)
        gate.complete(0, HomeStartupPart.LAYOUT)
        assertTrue(gate.isReady)

        gate.begin(sessionGeneration = 1, required = required)
        assertFalse(gate.isReady)
    }

    @Test
    fun homeStartupSkeletonDoesNotCoverRefreshOrReadyContent() {
        assertTrue(shouldShowHomeStartupSkeleton(false, false, false))
        assertFalse(shouldShowHomeStartupSkeleton(false, true, false))
        assertFalse(shouldShowHomeStartupSkeleton(false, false, true))
        assertFalse(shouldShowHomeStartupSkeleton(true, false, false))
    }

    @Test
    fun homeStartupGateFailureReleasesCurrentGeneration() {
        val gate = HomeStartupGate()
        gate.begin(3, setOf(HomeStartupPart.CAROUSEL, HomeStartupPart.LAYOUT))
        gate.fail(3)
        assertTrue(gate.isReady)
    }

    @Test
    fun staleHomeStartupCallbacksCannotReleaseNewGeneration() {
        val gate = HomeStartupGate()
        gate.begin(3, setOf(HomeStartupPart.CAROUSEL))
        gate.begin(4, setOf(HomeStartupPart.CAROUSEL))
        gate.complete(3, HomeStartupPart.CAROUSEL)
        gate.fail(3)
        assertFalse(gate.isReady)
        gate.complete(4, HomeStartupPart.CAROUSEL)
        assertTrue(gate.isReady)
    }

    @Test
    fun coldStartLoadingDoesNotShowIndicatorButPullRefreshDoes() {
        assertFalse(shouldShowHomeBlockingLoading(isPullRefreshing = false, isLoading = true, hasContent = false))
        assertFalse(shouldShowHomePullIndicator(isPullRefreshing = false, hasContent = true))
        assertTrue(shouldShowHomeBlockingLoading(isPullRefreshing = true, isLoading = true, hasContent = false))
        assertFalse(shouldShowHomeBlockingLoading(isPullRefreshing = true, isLoading = true, hasContent = true))
        assertTrue(shouldShowHomePullIndicator(isPullRefreshing = true, hasContent = true))
        assertFalse(shouldShowHomePullIndicator(isPullRefreshing = true, hasContent = false))
    }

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
    fun carouselDoesNotReloadOnManualHomeRefreshOrTabReentry() {
        val tracker = BrowseRequestTracker()
        val first = HomeCarouselRequestKey(0, HomeCarouselSource.LATEST, 0)
        val retry = first.copy(retry = 1)
        val initialHome = HomeRequestKey(refresh = 0, sessionGeneration = 0)

        tracker.markHomeAttempted(initialHome)
        assertTrue(tracker.shouldLoadCarousel(first))
        tracker.markCarouselAttempted(first)
        assertFalse(tracker.shouldLoadCarousel(first))
        // long：首页下拉改变内容请求代次，轮播请求键不变，因此不会重复请求随机池。
        assertTrue(tracker.shouldLoadHome(initialHome.copy(refresh = 1)))
        assertFalse(tracker.shouldLoadCarousel(first))
        assertTrue(tracker.shouldLoadCarousel(retry))
        tracker.markCarouselAttempted(retry)
        assertFalse(tracker.shouldLoadCarousel(retry))
        assertTrue(tracker.shouldLoadCarousel(retry.copy(sessionGeneration = 1)))
    }
}
