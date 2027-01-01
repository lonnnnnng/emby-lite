package com.yellowgm.emby.ui.accounts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Test

class ServerAddressTest {
    @Test
    fun supportsPastedUrlsAndSeparatePortAndProxyPath() {
        assertEquals("https://media.example.com/emby", serverAddress("https://media.example.com/emby/", "", ""))
        assertEquals("http://127.0.0.1:8096", serverAddress("127.0.0.1", "8096", ""))
        assertEquals("https://media.example.com:8443/media/emby", serverAddress("media.example.com/old", "8443", "/media/emby/"))
        assertEquals("http://[::1]:8096/emby", serverAddress("http://[::1]", "8096", "/emby"))
    }

    @Test
    fun rejectsInvalidPortAndCredentialsEmbeddedInAddress() {
        assertThrows(IllegalArgumentException::class.java) { serverAddress("localhost", "65536", "") }
        assertThrows(IllegalArgumentException::class.java) { serverAddress("https://name:secret@example.com", "", "") }
        assertThrows(IllegalArgumentException::class.java) { serverAddress("https://example.com?token=sample", "", "") }
    }

    @Test
    fun splitAndRebuildPreservesProtocolPortProxyPathAndIpv6() {
        listOf(
            "https://media.example.com:8443/proxy/emby" to "https://media.example.com:8443/proxy/emby",
            "https://media.example.com/proxy/emby" to "https://media.example.com/proxy/emby",
            "http://127.0.0.1:8096/emby" to "http://127.0.0.1:8096/emby",
            "http://[::1]:8096/emby" to "http://[::1]:8096/emby",
        ).forEach { (input, expected) ->
            val split = splitServerAddress(input)
            assertEquals(expected, serverAddress(split.address, split.port, ""))
        }
    }

    @Test
    fun reportsConnectionErrorsAgainstTheirOwnFields() {
        val errors = validateServerConnection("", "65536", "", "")
        assertEquals("请输入服务器地址", errors.address)
        assertEquals("端口须为 1–65535", errors.port)
        assertEquals("请输入账号", errors.username)
        assertEquals("请输入密码", errors.password)

        val passwordOptional = validateServerConnection("localhost", "", "emby", "", requirePassword = false)
        assertNull(passwordOptional.password)
        assertNull(passwordOptional.port)
    }

    @Test
    fun identifiesCleartextConnectionsAfterApplyingTheNormalAddressPolicy() {
        assertEquals(true, usesUnencryptedHttp("192.168.1.6", "8096"))
        assertEquals(true, usesUnencryptedHttp("http://media.example.com", ""))
        assertEquals(false, usesUnencryptedHttp("https://media.example.com", ""))
        assertEquals(false, usesUnencryptedHttp("media.example.com", ""))
        assertEquals(false, usesUnencryptedHttp("", ""))
    }
}
