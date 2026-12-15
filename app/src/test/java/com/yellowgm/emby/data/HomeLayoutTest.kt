package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeLayoutTest {
    @Test
    fun oldServerPreferenceKeepsNewRecentRowEnabledByDefault() {
        val layout = EmbyRepository.HomeLayout.decode("resume=1|nextup=0|libraries=1")

        assertTrue(layout.showLatest)
        assertEquals(false, layout.showNextUp)
    }

    @Test
    fun recentRowVisibilitySurvivesEncoding() {
        val layout = EmbyRepository.HomeLayout(showLatest = false)

        assertEquals(false, EmbyRepository.HomeLayout.decode(layout.encode()).showLatest)
    }
}
