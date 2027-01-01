package com.yellowgm.emby.data

import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.SocketPolicy
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class EmbyApiCancellationTest {
    @Test
    fun cancellingAnApiRequestClosesItsOkHttpCall() = runBlocking {
        // long：筛选切换或页面退出取消请求后，网络连接也应释放，而不只丢弃返回值。
        val server = MockWebServer()
        server.enqueue(MockResponse().setSocketPolicy(SocketPolicy.NO_RESPONSE))
        server.start()
        val api = EmbyApi(
            OkHttpClient.Builder().callTimeout(30, TimeUnit.SECONDS).build(),
            Json { ignoreUnknownKeys = true },
        )

        try {
            val session = Session(server.url("/").toString().trimEnd('/'), "user", "test", "token", "device")
            val request = async(Dispatchers.IO) { api.favorites(session, limit = 10) }
            assertNotNull(server.takeRequest(3, TimeUnit.SECONDS))
            request.cancelAndJoin()
            assertTrue(request.isCancelled)
        } finally {
            server.shutdown()
        }
    }
}
