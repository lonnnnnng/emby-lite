package com.yellowgm.emby.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossServerMoviesTest {
    private fun movie(id: String, name: String, tmdb: String? = null, year: Int? = null) =
        EmbyItem(
            id = id,
            name = name,
            type = "Movie",
            productionYear = year,
            providerIds = tmdb?.let { mapOf("Tmdb" to it) }.orEmpty(),
        )

    @Test
    fun providerIdMatchIsConfirmedAndSameTitleWithoutIdNeedsConfirmation() {
        val origin = movie("a", "Sample", "123", 2025)
        assertEquals(true, crossServerMovieMatch(origin, movie("b", "Other", "123", 2020)))
        assertEquals(false, crossServerMovieMatch(origin, movie("c", "Sample", null, 2025)))
    }

    @Test
    fun conflictingProviderIdOrYearIsRejected() {
        val origin = movie("a", "Sample", "123", 2025)
        assertNull(crossServerMovieMatch(origin, movie("b", "Sample", "456", 2025)))
        assertNull(crossServerMovieMatch(origin, movie("c", "Sample", null, 2024)))
        assertNull(crossServerMovieMatch(origin, EmbyItem(id = "x", name = "Sample", type = "Series")))
    }

    @Test
    fun accountsForTheSameServerAndHiddenAccountsAreExcluded() {
        val origin = StoredAccount("a", "http://a", userId = "user", userName = "User", serverId = "server")
        val other = origin.copy(id = "b", serverUrl = "http://b", serverId = "other")
        assertEquals(true, other.isCrossServerSource(origin))
        assertFalse(other.copy(serverId = "server").isCrossServerSource(origin))
        assertTrue(other.copy(serverUrl = "http://a").isCrossServerSource(origin))
        assertFalse(other.copy(hiddenFromAggregate = true).isCrossServerSource(origin))
        assertFalse(other.copy(routeServerId = "server").isCrossServerSource(origin))
    }

    @Test
    fun overlappingLocalItemIdsDoNotOverrideProviderIdentityConflicts() {
        val origin = movie("shared-local-id", "Sample", "123", 2025)
        val sameServerLocalIdButDifferentMovie = movie("shared-local-id", "Sample", "456", 2025)

        assertNull(crossServerMovieMatch(origin, sameServerLocalIdButDifferentMovie))
    }

    @Test
    fun sourceSessionKeepsTheSourceServerRouteAndCredential() {
        val source = StoredAccount(
            id = "source",
            serverUrl = "http://source.example:8096",
            userId = "source-user",
            userName = "Source",
            token = "source-token",
            routes = listOf(ServerRoute("lan", "LAN", "http://source.lan:8096", "source-server")),
            activeRouteId = "lan",
            routeServerId = "source-server",
            serverId = "source-server",
        )

        val session = source.toSession()
        assertEquals("http://source.lan:8096", session.serverUrl)
        assertEquals("source-user", session.userId)
        assertEquals("source-token", session.token)
        assertEquals("source-server", session.serverId)
    }

    @Test
    fun crossServerQualityUsesBothDimensionsForUltrawideSources() {
        val labels = crossServerQualityLabels(
            listOf(
                MediaStream(type = "Video", width = 1920, height = 800),
                MediaStream(type = "Video", width = 3840, height = 1608),
                MediaStream(type = "Video", width = 3840, height = 1608),
            ),
        )

        assertEquals(listOf("4K", "1080p"), labels)
    }

    @Test
    fun exactProviderMatchSkipsAmbiguousTitleFallback() = runBlocking {
        val origin = movie("a", "Sample", "123", 2025)
        var fallbackRequested = false
        val results = resolveCrossServerCandidates(
            origin = origin,
            exactCandidates = listOf(movie("b", "Different title", "123", 2020)),
        ) {
            fallbackRequested = true
            listOf(movie("c", "Sample", year = 2025))
        }

        assertEquals(listOf("b"), results.map { it.first.id })
        assertTrue(results.single().second)
        assertFalse(fallbackRequested)
    }

    @Test
    fun titleFallbackDeduplicatesCandidatesAndKeepsAmbiguousMatchesUnverified() = runBlocking {
        val origin = movie("a", "Sample", "123", 2025)
        val results = resolveCrossServerCandidates(
            origin = origin,
            exactCandidates = listOf(movie("wrong", "Sample", "456", 2025)),
        ) {
            listOf(
                movie("same-title", "Sample", year = 2025),
                movie("same-title", "Sample", year = 2025),
                movie("remake", "Sample", year = 2024),
            )
        }

        assertEquals(listOf("same-title"), results.map { it.first.id })
        assertFalse(results.single().second)
    }
}
