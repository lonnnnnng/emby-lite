package com.yellowgm.emby.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class HomeImagePrefetchTest {
    @Test
    fun removesBlankInvalidAndDuplicateRequestsWhileKeepingOrder() {
        val result = deduplicateHomeImagePrefetch(
            listOf(
                HomeImagePrefetchRequest("first", 960, 800),
                HomeImagePrefetchRequest("", 960, 800),
                HomeImagePrefetchRequest("bad-size", 0, 800),
                HomeImagePrefetchRequest("first", 300, 440),
                HomeImagePrefetchRequest("second", 360, 540),
            ),
        )

        assertEquals(
            listOf(
                HomeImagePrefetchRequest("first", 960, 800),
                HomeImagePrefetchRequest("second", 360, 540),
            ),
            result,
        )
    }

    @Test
    fun limitsPrefetchToStableFirstScreenBudget() {
        val requests = (1..5).map { HomeImagePrefetchRequest("image-$it", 300, 440) }

        assertEquals(3, deduplicateHomeImagePrefetch(requests, maxRequests = 3).size)
        assertEquals(emptyList<HomeImagePrefetchRequest>(), deduplicateHomeImagePrefetch(requests, maxRequests = 0))
    }
}
