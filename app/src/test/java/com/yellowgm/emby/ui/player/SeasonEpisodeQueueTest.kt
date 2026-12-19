package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.EmbyItem
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SeasonEpisodeQueueTest {
    private fun season(number: Int) = EmbyItem(id = "season-$number", type = "Season", indexNumber = number)
    private fun episode(season: Int, number: Int) = EmbyItem(id = "$season/$number", type = "Episode",
        seasonId = "season-$season", parentIndexNumber = season, indexNumber = number)

    @Test
    fun loadsOnlyNeighboringSeasonsAtBoundariesAndSharesReads() = runBlocking {
        val requested = mutableListOf<String?>()
        val one = episode(1, 1)
        val three = episode(3, 1)
        val queue = SeasonEpisodeQueue({ listOf(season(3), season(1), season(2)) }) { seasonId ->
            requested += seasonId
            when (seasonId) {
                one.seasonId -> listOf(one)
                three.seasonId -> listOf(three)
                else -> emptyList()
            }
        }

        assertTrue(queue.snapshot(one).canGoForward)
        assertEquals(listOf(one.seasonId), requested)
        assertEquals(three, queue.adjacent(one, forward = true))
        assertEquals(one, queue.adjacent(three, forward = false))
        assertNull(queue.adjacent(three, forward = true))
        assertEquals(listOf(one.seasonId, "season-2", three.seasonId), requested)
    }

    @Test
    fun usesFullQueueOnlyForPlaylistOrOldServersWithNoSeasons() = runBlocking {
        val first = episode(1, 1)
        val second = episode(2, 1)
        val requested = mutableListOf<String?>()
        val queue = SeasonEpisodeQueue({ emptyList() }) { seasonId ->
            requested += seasonId
            listOf(second, first)
        }

        assertEquals(second, queue.adjacent(first, forward = true))
        assertEquals(listOf(first, second), queue.loadPlaylist())
        assertEquals(listOf<String?>(null), requested)
    }

    @Test
    fun parentSeasonIdLocatesSeasonWhenLegacyEpisodeHasNoNumber() = runBlocking {
        val seasonOne = season(1)
        val seasonTwo = season(2)
        val current = EmbyItem(id = "second-season-episode", type = "Episode", parentId = seasonTwo.id, indexNumber = 1)
        val next = EmbyItem(id = "next", type = "Episode", parentId = seasonTwo.id, indexNumber = 2)
        val requested = mutableListOf<String?>()
        val queue = SeasonEpisodeQueue({ listOf(seasonOne, seasonTwo) }) { seasonId ->
            requested += seasonId
            if (seasonId == seasonTwo.id) listOf(current, next) else emptyList()
        }

        assertEquals(next, queue.adjacent(current, forward = true))
        assertEquals(listOf(seasonTwo.id), requested)
    }

    @Test
    fun fullQueuePreservesServerOrderWhenSeasonNumbersAreMissing() = runBlocking {
        val firstSeason = EmbyItem(id = "first", type = "Episode", parentId = "season-one", indexNumber = 1)
        val secondSeason = EmbyItem(id = "second", type = "Episode", parentId = "season-two", indexNumber = 1)
        val queue = SeasonEpisodeQueue({ emptyList() }) { listOf(firstSeason, secondSeason) }

        assertEquals(secondSeason, queue.adjacent(firstSeason, forward = true))
        assertEquals(listOf(firstSeason, secondSeason), queue.loadPlaylist())
    }
}
