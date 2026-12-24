package com.yellowgm.emby.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteFailoverTest {

    @Test
    fun keepsConfiguredOrderAndSkipsUnavailableOrWrongIdentityRoutes() = runBlocking {
        val attempted = mutableListOf<String>()
        val result = firstSuccessfulRoute(listOf("primary", "wrong-server", "backup")) { route ->
            attempted += route
            when (route) {
                "primary" -> throw IllegalStateException("offline")
                "wrong-server" -> throw IllegalStateException("server identity mismatch")
                else -> "verified-account"
            }
        }

        assertEquals(listOf("primary", "wrong-server", "backup"), attempted)
        assertEquals(RouteAttemptResult.Connected("verified-account"), result)
    }

    @Test
    fun preservesLastFailureWhenEveryRouteFails() = runBlocking {
        val lastFailure = IllegalStateException("account mismatch")
        val result = firstSuccessfulRoute(listOf(1, 2)) { route ->
            if (route == 1) throw IllegalStateException("offline")
            throw lastFailure
        }

        assertTrue(result is RouteAttemptResult.Exhausted)
        assertSame(lastFailure, (result as RouteAttemptResult.Exhausted).lastFailure)
    }

    @Test
    fun doesNotTurnCoroutineCancellationIntoAnotherRouteFailure() = runBlocking {
        val cancellation = CancellationException("owner left the screen")
        var attempted = 0
        try {
            firstSuccessfulRoute(listOf("primary", "backup")) {
                attempted += 1
                throw cancellation
            }
            throw AssertionError("Cancellation should escape route recovery")
        } catch (actual: CancellationException) {
            assertSame(cancellation, actual)
        }

        assertEquals(1, attempted)
    }
}
