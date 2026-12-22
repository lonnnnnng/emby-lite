package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaSeekConfirmationTest {
    @Test
    fun acceptsOnlyPositionReadbackWithinFiveSeconds() {
        // long：接收端位置按整秒返回，验证边界容差不会把旧位置或缺失位置误判成跳转成功。
        assertTrue(dlnaPositionMatches(95, 100))
        assertTrue(dlnaPositionMatches(105, 100))
        assertFalse(dlnaPositionMatches(94, 100))
        assertFalse(dlnaPositionMatches(106, 100))
        assertFalse(dlnaPositionMatches(null, 100))
    }

    @Test
    fun retainsConfirmedProgressWhenReconnectReportsAnEmptySession() {
        // long：投影仪重启后会短暂回报 1 秒，避免进度轮询覆盖断线前确认的位置。
        assertTrue(shouldRetainDlnaPositionAfterReconnect(true, 190, 1))
        assertTrue(shouldRetainDlnaPositionAfterReconnect(true, 190, 0))
        assertFalse(shouldRetainDlnaPositionAfterReconnect(true, 190, 187))
        assertFalse(shouldRetainDlnaPositionAfterReconnect(false, 190, 1))
        assertFalse(shouldRetainDlnaPositionAfterReconnect(true, null, 1))
    }

    @Test
    fun exposesOnlyPositiveSpeedsAdvertisedByRendererScpd() {
        val scpd = """
            <scpd xmlns="urn:schemas-upnp-org:service-1-0">
              <serviceStateTable>
                <stateVariable sendEvents="no">
                  <name>TransportPlaySpeed</name>
                  <dataType>string</dataType>
                  <allowedValueList>
                    <allowedValue>1/2</allowedValue>
                    <allowedValue>1</allowedValue>
                    <allowedValue>2</allowedValue>
                    <allowedValue>-1</allowedValue>
                    <allowedValue>0</allowedValue>
                  </allowedValueList>
                </stateVariable>
              </serviceStateTable>
            </scpd>
        """.trimIndent()

        assertEquals(listOf("1", "1/2", "2"), parseDlnaPlaySpeeds(scpd))
        assertEquals(listOf("1"), parseDlnaPlaySpeeds("<scpd/>"))
    }

    @Test
    fun formatsDlnaSpeedLabelsAndTransportStates() {
        assertEquals("0.5x", dlnaSpeedLabel("1/2"))
        assertEquals("2.0x", dlnaSpeedLabel("2"))
        assertEquals(null, dlnaSpeedLabel("-1"))
        assertTrue(isDlnaPlayingState("PLAYING"))
        assertTrue(isDlnaPlayingState("TRANSITIONING"))
        assertFalse(isDlnaPlayingState("PAUSED_PLAYBACK"))
        assertFalse(isDlnaPlayingState(null))
    }
}
