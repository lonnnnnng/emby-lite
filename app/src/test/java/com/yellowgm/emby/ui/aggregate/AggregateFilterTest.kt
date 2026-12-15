package com.yellowgm.emby.ui.aggregate

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.StoredAccount
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AggregateFilterTest {
    @Test
    fun searchMatchesTitleSeriesAndEpisodeAndIgnoresCase() {
        val episode = EmbyItem(name = "离乡", seriesName = "仙逆", type = "Episode", parentIndexNumber = 1, indexNumber = 1)

        assertTrue(mediaMatches(episode, "仙逆"))
        assertTrue(mediaMatches(episode, "S01E01"))
        assertTrue(mediaMatches(episode, "离乡"))
        assertTrue(mediaMatches(episode, "  仙逆  "))
        assertFalse(mediaMatches(episode, "斗破"))
    }

    @Test
    fun sameServerAccountsReceiveDistinctSectionNames() {
        val first = account("1", "viewer")
        val second = account("2", "guest")

        assertTrue(first.feedName(listOf(first, second)).endsWith("· viewer"))
        assertTrue(second.feedName(listOf(first, second)).endsWith("· guest"))
    }

    private fun account(id: String, user: String) = StoredAccount(
        id = id,
        serverUrl = "http://media.local:8096",
        serverName = "Home",
        userId = "user-$id",
        userName = user,
    )
}
