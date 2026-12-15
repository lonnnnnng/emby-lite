package com.yellowgm.emby.ui.common

import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SSLHandshakeException

class LoginSecurityTest {

    @Test
    fun tlsFailureExplainsThatCredentialsWereNotDowngradedToHttp() {
        val message = SSLHandshakeException("certificate rejected").userMessage()

        assertTrue(message.contains("未自动切换到明文 HTTP"))
        assertTrue(message.contains("手动填写 http://"))
    }
}
