package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.Session
import java.net.InetAddress
import java.net.ServerSocket
import java.net.SocketException
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackHttpTest {
    @Test
    fun playbackAuthenticatesSameOriginWithoutSendingIdentityToOtherOrigins() {
        val token = "local-test-token"
        LoopbackServer { _, headers ->
            if ("x-emby-token" in headers || "x-emby-authorization" in headers) "400 Bad Request" else "204 No Content"
        }.use { media ->
            LoopbackServer { path, headers ->
                val authenticated = headers["x-emby-token"] == token && "x-emby-authorization" in headers
                when {
                    !authenticated -> "401 Unauthorized"
                    path == "/emby/same-origin" -> "302 Found\r\nLocation: /emby/stream"
                    path == "/emby/redirect" -> "302 Found\r\nLocation: ${media.url}/video"
                    else -> "204 No Content"
                }
            }.use { emby ->
                val session = Session("${emby.url}/emby", "user", "test", token, "device")
                val client = OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS).build()
                    .withPlaybackIdentity(session)
                val urls = listOf(
                    "${emby.url}/emby/stream",
                    "${emby.url}/emby/same-origin",
                    "${emby.url}/emby/redirect",
                    "${media.url}/video",
                )
                for (url in urls) {
                    val request = Request.Builder().url(url).build()
                    client.newCall(request).execute().use { assertEquals(url, 204, it.code) }
                }
            }
        }
    }

    private class LoopbackServer(reply: (String, Map<String, String>) -> String) : AutoCloseable {
        private val server = ServerSocket(0, 8, InetAddress.getByName("127.0.0.1"))
        val url = "http://127.0.0.1:${server.localPort}"

        private val worker = thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = try {
                    server.accept()
                } catch (closed: SocketException) {
                    if (server.isClosed) break else throw closed
                }
                socket.use {
                    it.soTimeout = 5_000
                    val request = it.getInputStream().bufferedReader()
                    val path = request.readLine().split(' ')[1]
                    val headers = generateSequence(request::readLine).takeWhile(String::isNotEmpty).associate { line ->
                        line.substringBefore(':').lowercase() to line.substringAfter(':').trim()
                    }
                    val response = "HTTP/1.1 ${reply(path, headers)}\r\nContent-Length: 0\r\nConnection: close\r\n\r\n"
                    it.getOutputStream().write(response.toByteArray())
                }
            }
        }

        override fun close() {
            server.close()
            worker.join(1_000)
        }
    }
}
