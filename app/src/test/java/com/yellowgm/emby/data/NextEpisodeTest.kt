package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NextEpisodeTest {

    @Test
    fun choosesEpisodeAfterCurrentFromServerOrder() {
        val episodes = listOf(
            episode("e1", 1, 1),
            episode("e2", 1, 2),
            episode("e3", 1, 3),
        )

        assertEquals("e3", selectNextEpisode("e2", episodes)?.id)
    }

    @Test
    fun missingCurrentEpisodeFallsBackToLowestSeasonAndEpisode() {
        val episodes = listOf(
            episode("e3", 1, 3),
            episode("e1", 1, 1),
            episode("e2", 1, 2),
        )

        assertEquals("e1", selectNextEpisode("missing", episodes)?.id)
    }

    @Test
    fun lastEpisodeHasNoNextEpisode() {
        assertNull(selectNextEpisode("e1", listOf(episode("e1", 1, 1))))
    }

    private fun episode(id: String, season: Int, index: Int) = EmbyItem(
        id = id,
        name = id,
        type = "Episode",
        seriesId = "series-1",
        parentIndexNumber = season,
        indexNumber = index,
    )
}
