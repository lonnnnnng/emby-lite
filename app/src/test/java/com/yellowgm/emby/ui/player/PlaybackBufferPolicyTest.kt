package com.yellowgm.emby.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackBufferPolicyTest {
    @Test
    fun startupAndRecoveryThresholdsUseShortWaits() {
        val policy = playbackBufferPolicy(isLowRamDevice = false)

        assertEquals(60_000, policy.minBufferMs)
        assertEquals(120_000, policy.maxBufferMs)
        assertEquals(256 * 1024 * 1024, policy.targetBufferBytes)
        assertEquals(500, policy.bufferForPlaybackMs)
        assertEquals(2_000, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(15_000, policy.backBufferDurationMs)
        assertEquals(true, policy.retainBackBufferFromKeyframe)
    }

    @Test
    fun lowRamDevicesDoNotRetainBackBuffer() {
        val policy = playbackBufferPolicy(isLowRamDevice = true)

        assertEquals(50_000, policy.minBufferMs)
        assertEquals(50_000, policy.maxBufferMs)
        assertEquals(null, policy.targetBufferBytes)
        assertEquals(500, policy.bufferForPlaybackMs)
        assertEquals(2_000, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(0, policy.backBufferDurationMs)
        assertEquals(false, policy.retainBackBufferFromKeyframe)
    }
}
