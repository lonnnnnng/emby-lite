package com.yellowgm.emby.data

import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.UnknownHostException
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import javax.net.ssl.SSLHandshakeException
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyApiConnectionDiagnosticsTest {

    @Test
    fun reportsConfiguredDnsTcpAndHttpStagesWithoutSendingCredentials() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        server.start()
        try {
            val report = api(client(resolvingToLoopback())).diagnose("http://emby.test:${server.port}/emby")

            assertTrue(report, report.contains("DNS ✓ OkHttp DNS"))
            assertTrue(report, report.contains("TCP ✓ 127.0.0.1:${server.port}"))
            assertTrue(report, report.contains("HTTP ✓ Emby 公共接口返回 200"))
            val request = server.takeRequest()
            assertTrue(request.path.orEmpty().startsWith("/emby/System/Info/Public"))
            assertFalse(request.headers.names().any { it.startsWith("X-Emby", ignoreCase = true) })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun reportsReverseProxyPathFailureSeparatelyFromNetworkStages() = runBlocking {
        val server = MockWebServer()
        server.enqueue(MockResponse().setResponseCode(404))
        server.start()
        try {
            val report = api(client(resolvingToLoopback())).diagnose("http://emby.test:${server.port}/wrong-prefix")

            assertTrue(report, report.contains("DNS ✓"))
            assertTrue(report, report.contains("TCP ✓"))
            assertTrue(report, report.contains("HTTP ✗ 找不到 /System/Info/Public"))
            assertTrue(server.takeRequest().path.orEmpty().startsWith("/wrong-prefix/System/Info/Public"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun reportsDnsFailureBeforeTryingHttp() = runBlocking {
        val client = client(object : Dns {
            override fun lookup(hostname: String): List<InetAddress> = throw UnknownHostException("test failure")
        })

        val report = api(client).diagnose("https://emby.test")

        assertTrue(report, report.startsWith("DNS ✗ emby.test"))
        assertTrue(report, report.contains("DNS 无法解析"))
        assertFalse(report.contains("HTTP"))
    }

    @Test
    fun letsConfiguredHttpProxyResolveTheTargetHost() = runBlocking {
        val proxyServer = MockWebServer()
        proxyServer.enqueue(MockResponse().setResponseCode(200).setBody("{}"))
        proxyServer.start()
        try {
            val proxy = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", proxyServer.port))
            val client = OkHttpClient.Builder()
                .proxy(proxy)
                .dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> = throw UnknownHostException("target DNS unavailable")
                })
                .build()

            val report = api(client).diagnose("http://emby.test:8096")

            assertTrue(report, report.contains("DNS — 检测到 HTTP 代理"))
            assertTrue(report, report.contains("TCP ✓ 127.0.0.1:${proxyServer.port}"))
            assertTrue(report, report.contains("HTTP ✓ Emby 公共接口返回 200"))
        } finally {
            proxyServer.shutdown()
        }
    }

    @Test
    fun reportsTlsHandshakeFailureSeparatelyFromHttpFailure() = runBlocking {
        val client = client(resolvingToLoopback()).newBuilder()
            .addInterceptor { throw SSLHandshakeException("test TLS failure") }
            .build()

        val report = api(client).diagnose("https://emby.test")

        assertTrue(report, report.contains("TLS ✗ TLS 握手或证书校验失败"))
        assertTrue(report, report.contains("HTTP ✗ 未取得响应"))
    }

    private fun api(client: OkHttpClient) = EmbyApi(client, Json, httpLog = { _, _ -> })

    private fun client(dns: Dns): OkHttpClient = OkHttpClient.Builder()
        .dns(dns)
        .proxy(Proxy.NO_PROXY)
        .build()

    private fun resolvingToLoopback(): Dns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> = if (hostname == "emby.test") {
            listOf(InetAddress.getByName("127.0.0.1"))
        } else {
            Dns.SYSTEM.lookup(hostname)
        }
    }
}
