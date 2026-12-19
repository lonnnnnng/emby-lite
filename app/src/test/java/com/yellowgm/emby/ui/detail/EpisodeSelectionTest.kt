package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EpisodeDestination
import com.yellowgm.emby.data.UserItemData
import com.yellowgm.emby.ui.Routes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpisodeSelectionTest {
    private fun episode(id: String, season: Int, number: Int, position: Long = 0, played: Boolean = false) =
        EmbyItem(
            id = id, seriesId = "series", type = "Episode", parentIndexNumber = season, indexNumber = number,
            userData = UserItemData(playbackPositionTicks = position, played = played),
        )

    @Test
    fun resumeOpensSeriesDetailsAndPrefersTheSpecificEpisode() {
        val selected = episode("second", 2, 3, position = 300)
        val seasons = groupSeasons(listOf(selected, episode("first", 1, 1, 120), episode("other", 2, 1, 400)))
        assertEquals("detail/series?episodeId=second", Routes.detail(selected))
        assertEquals("detail/second", Routes.detail(selected, EpisodeDestination.EPISODE))
        assertEquals(selected, selectPlayTarget(seasons.values.flatten(), selected.id))
        assertEquals(selected, selectPlayTarget(seasons.getValue(2), selected.id))
        assertEquals("first", selectPlayTarget(seasons.getValue(1), selected.id)?.id)
    }

    @Test
    fun missingEpisodeSelectsTheFirstUnwatchedRegularEpisodeInSeasonOrder() {
        val seasons = groupSeasons(listOf(
            episode("special", 0, 1), episode("later", 2, 1),
            episode("next", 1, 2), episode("done", 1, 1, played = true),
        ))
        assertEquals(listOf(1, 2, 0), seasons.keys.toList())
        assertEquals("next", selectPlayTarget(seasons.values.flatten(), "removed")?.id)
        assertNull(selectPlayTarget(emptyList(), "removed"))
    }

    @Test
    fun movieAndStandaloneEpisodeOpenTheirOwnDetails() {
        assertEquals("detail/movie", Routes.detail(EmbyItem(id = "movie", type = "Movie")))
        assertEquals("detail/single", Routes.detail(EmbyItem(id = "single", type = "Episode")))
    }

    @Test
    fun seasonIdDisambiguatesDuplicateSeasonNumbers() {
        val first = DetailSeason("first-season", 1, "第一季", 10)
        val duplicate = DetailSeason("same-number", 1, "另一季", 6)
        val current = episode("target", 1, 2).copy(seasonId = duplicate.id)

        assertEquals(duplicate, seasonForEpisode(listOf(first, duplicate), current))
        assertNull(seasonForEpisode(listOf(first, duplicate), current.copy(seasonId = null)))
    }

    @Test
    fun parentSeasonIdLocatesEpisodesWhenLegacyServerOmitsSeasonNumber() {
        val first = DetailSeason("season-a", null, "季", 2)
        val second = DetailSeason("season-b", null, "季", 2)
        val current = EmbyItem(id = "target", type = "Episode", parentId = second.id, indexNumber = 1)

        assertEquals(second, seasonForEpisode(listOf(first, second), current))
    }

    @Test
    fun legacyGroupingKeepsSeasonFoldersSeparateWithoutSeasonNumbers() {
        val episodes = listOf(
            EmbyItem(id = "a2", type = "Episode", parentId = "season-a", indexNumber = 2),
            EmbyItem(id = "b1", type = "Episode", parentId = "season-b", indexNumber = 1),
            EmbyItem(id = "a1", type = "Episode", parentId = "season-a", indexNumber = 1),
        )
        val groups = groupLegacySeasons(episodes)
        val seasons = groups.map { group ->
            DetailSeason(group.id, group.number, "季", group.episodes.size, group.episodes.mapTo(linkedSetOf()) { it.id })
        }

        assertEquals(listOf("season-a", "season-b"), groups.map { it.id })
        assertEquals(listOf("a1", "a2"), groups.first().episodes.map { it.id })
        assertEquals("season-b", seasonForEpisode(seasons, episodes[1])?.id)
    }

    @Test
    fun doesNotGuessTheFirstSeasonWhenAResumeTargetCannotBeMatched() {
        val first = DetailSeason("first", 1, "第一季", 10)
        val second = DetailSeason("second", 2, "第二季", 10)

        assertNull(initialSeriesSeason(listOf(first, second), matchedSeason = null, targetCouldNotBeLocated = true))
        assertEquals(first, initialSeriesSeason(listOf(first), matchedSeason = null, targetCouldNotBeLocated = true))
        assertEquals(second, initialSeriesSeason(listOf(first, second), matchedSeason = second, targetCouldNotBeLocated = true))
        assertEquals(first, initialSeriesSeason(listOf(first, second), matchedSeason = null, targetCouldNotBeLocated = false))
    }
}
