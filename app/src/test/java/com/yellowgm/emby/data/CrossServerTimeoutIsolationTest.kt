package com.yellowgm.emby.data

import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.InterruptedIOException
import java.util.concurrent.TimeUnit

class CrossServerTimeoutIsolationTest {
    private fun session(baseUrl: String, userId: String, token: String) = Session(
        serverUrl = baseUrl,
        userId = userId,
        userName = userId,
        token = token,
        deviceId = "device-$userId",
    )

    @Test
    fun slowSourceTimesOutWithoutBlockingAnotherServerMatch() = runBlocking {
        val slowServer = MockWebServer()
        val fastServer = MockWebServer()
        slowServer.enqueue(
            MockResponse()
                .setBody("""{"Items":[{"Id":"slow-item","Name":"Sample","Type":"Movie"}],"TotalRecordCount":1}""")
                .setBodyDelay(4_500, TimeUnit.MILLISECONDS),
        )
        fastServer.enqueue(
            MockResponse().setBody("""{"Items":[{"Id":"fast-item","Name":"Sample","Type":"Movie"}],"TotalRecordCount":1}"""),
        )
        slowServer.start()
        fastServer.start()
        val slowApi = EmbyApi(OkHttpClient(), kotlinx.serialization.json.Json, httpLog = { _, _ -> })
        val fastApi = EmbyApi(OkHttpClient(), kotlinx.serialization.json.Json, httpLog = { _, _ -> })

        try {
            coroutineScope {
                // long：来源服务器并行查询时，慢源必须只在自己的 4 秒请求时限内失败。
                val slow = async {
                    runCatching {
                        slowApi.matchingTitles(session(slowServer.url("/").toString(), "slow-user", "slow-token"), title = "Sample")
                    }
                }
                val fastStartedAt = System.nanoTime()
                val fast = async {
                    runCatching {
                        fastApi.matchingTitles(session(fastServer.url("/").toString(), "fast-user", "fast-token"), title = "Sample")
                    }
                }
                val fastResult = fast.await()
                val fastElapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - fastStartedAt)
                val slowResult = slow.await()

                assertTrue(fastResult.isSuccess)
                assertEquals(listOf("fast-item"), fastResult.getOrThrow().map { it.id })
                assertTrue("fast source waited $fastElapsedMs ms", fastElapsedMs < 2_500)
                assertTrue(slowResult.exceptionOrNull() is InterruptedIOException)
                assertEquals(1, fastServer.requestCount)
                assertEquals(1, slowServer.requestCount)
            }
        } finally {
            slowServer.shutdown()
            fastServer.shutdown()
        }
    }
}
