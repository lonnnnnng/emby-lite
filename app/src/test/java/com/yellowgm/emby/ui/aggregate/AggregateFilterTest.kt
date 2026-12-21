package com.yellowgm.emby.ui.aggregate

import com.yellowgm.emby.data.StoredAccount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AggregateFilterTest {
    @Test
    fun newerAggregateRequestOwnsTheSectionResult() {
        val versions = SectionRequestVersions()
        val section = SectionKey("account", com.yellowgm.emby.data.EmbyRepository.Feed.RESUME)
        val first = versions.begin(section)
        val second = versions.begin(section)

        assertEquals(false, versions.isCurrent(section, first))
        assertEquals(true, versions.isCurrent(section, second))
    }

    @Test
    fun completedSectionFetchesAgainOnlyAfterExplicitRetry() {
        assertTrue(shouldFetchAggregateSection(hasSection = false, retryVersion = 0))
        assertTrue(shouldFetchAggregateSection(hasSection = true, retryVersion = 1))
        assertEquals(false, shouldFetchAggregateSection(hasSection = true, retryVersion = 0))
    }

    @Test
    fun aggregateSectionShowsTerminalStateOnlyAfterRequestFinishes() {
        assertEquals(false, isAggregateSectionSettled(hasSection = false, loading = true))
        assertEquals(false, isAggregateSectionSettled(hasSection = true, loading = true))
        assertTrue(isAggregateSectionSettled(hasSection = true, loading = false))
    }

    @Test
    fun sameServerAccountsReceiveDistinctSectionNames() {
        val first = account("1", "viewer")
        val second = account("2", "guest")

        assertTrue(first.feedName(listOf(first, second)).endsWith("· viewer"))
        assertTrue(second.feedName(listOf(first, second)).endsWith("· guest"))
    }

    @Test
    fun librariesGroupAccountsByEmbyServerIdAcrossDifferentRoutes() {
        val lan = account("1", "viewer").copy(serverUrl = "http://media.local:8096", serverId = "server-1")
        val wan = account("2", "guest").copy(serverUrl = "https://media.example.com/emby", serverId = "server-1")
        val other = account("3", "viewer").copy(serverUrl = "http://other.local:8096", serverId = "server-2")

        val groups = aggregateServerGroups(listOf(lan, wan, other))

        assertEquals(2, groups.size)
        assertEquals(listOf(lan, wan), groups.first().accounts)
        assertEquals("id:server-1", groups.first().key)
    }

    @Test
    fun librariesNormalizeUrlWhenServerIdIsUnavailable() {
        val first = account("1", "viewer").copy(serverUrl = "HTTP://media.local:8096/")
        val second = account("2", "guest").copy(serverUrl = "http://media.local:8096")

        assertEquals(1, aggregateServerGroups(listOf(first, second)).size)
    }

    private fun account(id: String, user: String) = StoredAccount(
        id = id,
        serverUrl = "http://media.local:8096",
        serverName = "Home",
        userId = "user-$id",
        userName = user,
    )
}
