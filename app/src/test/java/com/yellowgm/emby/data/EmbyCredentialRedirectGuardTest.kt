package com.yellowgm.emby.data

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.TimeUnit

class EmbyCredentialRedirectGuardTest {
    @Test
    fun embyTokenHeaderDoesNotFollowCrossOriginRedirect() {
        val source = MockWebServer()
        val destination = MockWebServer()
        source.start()
        destination.start()
        try {
            source.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", destination.url("/private")),
            )
            destination.enqueue(MockResponse().setResponseCode(200).setBody("unexpected"))

            val request = Request.Builder()
                .url(source.url("/Items"))
                .header("X-Emby-Token", "secret-token")
                .build()
            val response = guardedClient().newCall(request).execute()

            response.use {
                assertEquals(302, it.code)
                assertNull(it.header("Location"))
            }
            assertEquals("secret-token", source.takeRequest().getHeader("X-Emby-Token"))
            assertNull(destination.takeRequest(100, TimeUnit.MILLISECONDS))
        } finally {
            source.shutdown()
            destination.shutdown()
        }
    }

    @Test
    fun apiKeyQueryDoesNotFollowCrossOriginRedirect() {
        val source = MockWebServer()
        val destination = MockWebServer()
        source.start()
        destination.start()
        try {
            source.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", destination.url("/image")),
            )
            destination.enqueue(MockResponse().setResponseCode(200).setBody("unexpected"))

            val request = Request.Builder()
                .url(source.url("/Items/1/Images/Primary?api_key=secret-token"))
                .build()
            val response = guardedClient().newCall(request).execute()

            response.use { assertEquals(302, it.code) }
            assertNull(destination.takeRequest(100, TimeUnit.MILLISECONDS))
        } finally {
            source.shutdown()
            destination.shutdown()
        }
    }

    @Test
    fun sameOriginRedirectStillWorksForAuthenticatedRequests() {
        val server = MockWebServer()
        server.start()
        try {
            server.enqueue(MockResponse().setResponseCode(302).addHeader("Location", "/Items/next"))
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

            val request = Request.Builder()
                .url(server.url("/Items"))
                .header("X-Emby-Token", "secret-token")
                .build()
            val response = guardedClient().newCall(request).execute()

            response.use { assertEquals(200, it.code) }
            assertEquals("secret-token", server.takeRequest().getHeader("X-Emby-Token"))
            assertEquals("secret-token", server.takeRequest().getHeader("X-Emby-Token"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun credentialFreeRequestCanFollowCrossOriginRedirect() {
        val source = MockWebServer()
        val destination = MockWebServer()
        source.start()
        destination.start()
        try {
            source.enqueue(
                MockResponse()
                    .setResponseCode(302)
                    .addHeader("Location", destination.url("/public")),
            )
            destination.enqueue(MockResponse().setResponseCode(200).setBody("ok"))

            val request = Request.Builder().url(source.url("/System/Info/Public")).build()
            val response = guardedClient().newCall(request).execute()

            response.use { assertEquals(200, it.code) }
            assertEquals("/public", destination.takeRequest().path)
        } finally {
            source.shutdown()
            destination.shutdown()
        }
    }

    private fun guardedClient(): OkHttpClient = OkHttpClient.Builder()
        .addNetworkInterceptor(EmbyCredentialRedirectGuard())
        .build()
}
