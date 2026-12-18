package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
        assertFalse(other.copy(hiddenFromAggregate = true).isCrossServerSource(origin))
        assertFalse(other.copy(routeServerId = "server").isCrossServerSource(origin))
    }
}
