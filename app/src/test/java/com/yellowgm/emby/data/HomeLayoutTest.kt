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

    @Test
    fun dailyRecommendationsAreStableLimitedAndExcludeEpisodeRows() {
        val candidates = listOf(
            EmbyItem(id = "movie-1", type = "Movie"),
            EmbyItem(id = "series-1", type = "Series"),
            EmbyItem(id = "episode", type = "Episode"),
            EmbyItem(id = "movie-1", type = "Movie"),
            EmbyItem(id = "video", type = "Video"),
            EmbyItem(id = "movie-2", type = "Movie"),
            EmbyItem(id = "series-2", type = "Series"),
            EmbyItem(id = "movie-3", type = "Movie"),
            EmbyItem(id = "series-3", type = "Series"),
            EmbyItem(id = "movie-4", type = "Movie"),
        )

        val first = selectDailyRecommendations(candidates, dailySeed = 20261215)

        assertEquals(first, selectDailyRecommendations(candidates, dailySeed = 20261215))
        assertEquals(5, first.size)
        assertEquals(5, first.map { it.id }.distinct().size)
        assertEquals(true, first.all { it.type == "Movie" || it.type == "Series" })
    }
}
