package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class ImageSessionTest {
    private val source = StoredAccount(
        id = "second", userId = "user", userName = "test", serverUrl = "https://second.test",
        token = "second-test", routes = listOf(ServerRoute("lan", "局域网", "https://lan.test", verifiedServerId = "server")),
        activeRouteId = "lan", routeServerId = "server",
    )
    private val active = Session("https://first.test", "user", "test", "first-test", "device")

    @Test
    fun aggregateImageUsesSourceAccountAndSelectedRoute() {
        val selected = imageSessionFor(source.id, active, listOf(source))
        assertEquals("https://lan.test", selected?.serverUrl)
        assertEquals(source.token, selected?.token)
        val primary = source.copy(activeRouteId = null)
        assertEquals(source.serverUrl, imageSessionFor(source.id, active, listOf(primary))?.serverUrl)
    }

    @Test
    fun legacyOrMismatchedRouteFallsBackToPrimaryUrl() {
        for (account in listOf(source.copy(routeServerId = null), source.copy(routeServerId = "different"))) {
            assertEquals(source.serverUrl, imageSessionFor(source.id, active, listOf(account))?.serverUrl)
        }
    }

    @Test
    fun missingOrSignedOutSourceNeverFallsBackToActiveAccount() {
        assertNull(imageSessionFor(source.id, active, emptyList()))
        assertNull(imageSessionFor(source.id, active, listOf(source.copy(token = ""))))
        assertSame(active, imageSessionFor(null, active, listOf(source)))
    }
}
