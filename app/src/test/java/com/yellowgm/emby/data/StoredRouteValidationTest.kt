package com.yellowgm.emby.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StoredRouteValidationTest {
    private fun account(serverUrl: String, routeUrl: String) = StoredAccount(
        id = "account-1",
        serverUrl = serverUrl,
        userId = "user-1",
        userName = "EmbyUser",
        password = "saved-password",
        token = "expired-token",
        deviceId = "device-1",
        routes = listOf(ServerRoute("backup", "Backup", routeUrl, verifiedServerId = "server-1")),
        routeServerId = "server-1",
    )

    @Test
    fun expiredTokenIsReauthenticatedOnlyAfterRouteIdentityIsVerified() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ServerName":"Emby","Version":"4.10.3.0","Id":"server-1"}"""))
        server.enqueue(MockResponse().setResponseCode(401).setBody("{}"))
        server.enqueue(
            MockResponse().setBody(
                """{"AccessToken":"fresh-token","ServerId":"server-1","User":{"Id":"user-1","Name":"EmbyUser"}}""",
            ),
        )
        server.enqueue(MockResponse().setBody("""{"Id":"user-1","Name":"EmbyUser"}"""))
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val account = account("http://primary.example:8096", server.url("/backup/").toString())

        try {
            val validated = validateStoredRoute(api, account, "backup")
            val refreshedUser = api.currentUser(validated.toSession(), forRoute = true)
            val publicProbe = server.takeRequest()
            val rejectedToken = server.takeRequest()
            val authentication = server.takeRequest()
            val acceptedFreshToken = server.takeRequest()

            assertEquals("fresh-token", validated.token)
            assertEquals("backup", validated.activeRouteId)
            assertEquals("server-1", validated.routeServerId)
            assertEquals("user-1", refreshedUser.id)
            assertEquals("/backup/System/Info/Public", publicProbe.requestUrl?.encodedPath)
            assertNull(publicProbe.getHeader("X-Emby-Token"))
            assertEquals("expired-token", rejectedToken.getHeader("X-Emby-Token"))
            assertEquals("/backup/Users/AuthenticateByName", authentication.requestUrl?.encodedPath)
            assertTrue(authentication.body.readUtf8().contains("saved-password"))
            assertNull(authentication.getHeader("X-Emby-Token"))
            assertEquals("fresh-token", acceptedFreshToken.getHeader("X-Emby-Token"))
            assertEquals("expired-token", account.token)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun routeWithDifferentServerIdIsRejectedBeforeSendingSavedCredentials() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ServerName":"Other Emby","Id":"server-other"}"""))
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val account = account("http://primary.example:8096", server.url("/backup/").toString())

        try {
            val failure = runCatching { validateStoredRoute(api, account, "backup") }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals(1, server.requestCount)
            assertEquals("expired-token", account.token)
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun reauthenticationCannotReplaceAccountWithAnotherUser() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"ServerName":"Emby","Id":"server-1"}"""))
        server.enqueue(MockResponse().setResponseCode(403).setBody("{}"))
        server.enqueue(
            MockResponse().setBody(
                """{"AccessToken":"wrong-user-token","ServerId":"server-1","User":{"Id":"user-other","Name":"Other"}}""",
            ),
        )
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val account = account("http://primary.example:8096", server.url("/backup/").toString())

        try {
            val failure = runCatching { validateStoredRoute(api, account, "backup") }.exceptionOrNull()
            assertTrue(failure is IllegalStateException)
            assertEquals("expired-token", account.token)
            assertEquals(3, server.requestCount)
        } finally {
            server.shutdown()
        }
    }
}
