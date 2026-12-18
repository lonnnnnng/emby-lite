package com.yellowgm.emby.ui.accounts

import org.junit.Assert.assertEquals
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
}
