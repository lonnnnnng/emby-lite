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
}
