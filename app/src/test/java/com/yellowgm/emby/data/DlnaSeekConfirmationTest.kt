package com.yellowgm.emby.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CancellationException
import kotlinx.coroutines.runBlocking

class DlnaSeekConfirmationTest {
    @Test
    fun failedPlayRollsBackReceiverUriBeforeReturningTheError() {
        // long：验证 URI 已切换但 Play 被拒绝时，失败返回前会停止接收端的半启动会话。
        val actions = mutableListOf<String>()
        val failure = runCatching {
            runBlocking {
                startDlnaTransaction(
                    setUri = { actions += "set-uri" },
                    startPlayback = { actions += "play"; error("renderer rejected Play") },
                    rollback = { actions += "stop" },
                )
            }
        }.exceptionOrNull()

        assertEquals("renderer rejected Play", failure?.message)
        assertEquals(listOf("set-uri", "play", "stop"), actions)
    }

    @Test
    fun cancelledPlayAlsoStopsThePartiallyConfiguredReceiver() {
        // long：面板关闭会取消 SOAP 调用，清理仍需在非取消上下文中完成。
        val actions = mutableListOf<String>()
        val failure = runCatching {
            runBlocking {
                startDlnaTransaction(
                    setUri = { actions += "set-uri" },
                    startPlayback = { actions += "play"; throw CancellationException("sheet closed") },
                    rollback = { actions += "stop" },
                )
            }
        }.exceptionOrNull()

        assertTrue(failure is CancellationException)
        assertEquals(listOf("set-uri", "play", "stop"), actions)
    }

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

    @Test
    fun waitsForReceiverPositionToAdvanceBeforeResuming() {
        // long：投影仪在流加载期间可能先回报 PLAYING 与零秒，此时 Seek 会被忽略，首帧推进后再恢复更可靠。
        assertTrue(isDlnaResumeReady("PLAYING", 1))
        assertTrue(isDlnaResumeReady("PAUSED_PLAYBACK", 1))
        assertFalse(isDlnaResumeReady("TRANSITIONING", 1))
        assertFalse(isDlnaResumeReady("PLAYING", 0))
        assertFalse(isDlnaResumeReady("PLAYING", null))
        assertFalse(isDlnaResumeReady("STOPPED", 1))
    }

    @Test
    fun rejectsSoapFaultEvenWhenRendererReturnsHttp200() {
        val body = """
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"><s:Body>
              <s:Fault><detail><UPnPError><errorCode>701</errorCode></UPnPError></detail></s:Fault>
            </s:Body></s:Envelope>
        """.trimIndent()

        assertEquals("设备未接受指令（UPnP 701）", dlnaSoapFailure(200, body))
        assertEquals("设备未接受指令（HTTP 500）", dlnaSoapFailure(500, ""))
        assertEquals(null, dlnaSoapFailure(200, "<response/>"))
    }

    @Test
    fun malformedDlnaSpeedIsNotPresentedAsOneX() {
        assertEquals(null, dlnaSpeedLabel("2/bad"))
        assertEquals(null, dlnaSpeedLabel("2/3/4"))
    }
}
