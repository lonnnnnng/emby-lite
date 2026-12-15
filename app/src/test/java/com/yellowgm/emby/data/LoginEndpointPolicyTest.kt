package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

class LoginEndpointPolicyTest {

    @Test
    fun tlsFailureMayTryLegacyPathButPreservesHttpsScheme() {
        val fallback = legacyEndpointFallback("https://emby.example/", SSLHandshakeException("bad cert"))

        assertEquals("https://emby.example/emby", fallback)
    }

    @Test
    fun unrelatedConnectionFailureDoesNotInventAnotherEndpoint() {
        assertNull(legacyEndpointFallback("https://emby.example", java.io.IOException("network unreachable")))
    }
}
