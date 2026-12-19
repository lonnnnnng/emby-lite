package com.yellowgm.emby.ui.browse

import org.junit.Assert.assertEquals
import org.junit.Test

class FeaturedCarouselPagingTest {
    @Test
    fun infinitePageNumbersMapAcrossBothCarouselEdges() {
        val firstPage = initialCarouselPage(4)

        assertEquals(0, carouselItemIndex(firstPage, 4))
        assertEquals(3, carouselItemIndex(firstPage - 1, 4))
        assertEquals(0, carouselItemIndex(firstPage + 4, 4))
        assertEquals(0, initialCarouselPage(1))
    }
}
