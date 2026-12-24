package com.yellowgm.emby.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackBufferPolicyTest {
    @Test
    fun ordinaryDeviceUsesConfigurableHillsSizedBufferDefaults() {
        val policy = playbackBufferPolicy(isLowRamDevice = false)

        assertEquals(60_000, policy.minBufferMs)
        assertEquals(300_000, policy.maxBufferMs)
        assertEquals(200 * 1024 * 1024, policy.targetBufferBytes)
        assertEquals(500, policy.bufferForPlaybackMs)
        assertEquals(2_000, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(15_000, policy.backBufferDurationMs)
        assertEquals(true, policy.retainBackBufferFromKeyframe)
    }

    @Test
    fun settingsCanAdjustBufferDurationAndByteBudget() {
        val policy = playbackBufferPolicy(
            isLowRamDevice = false,
            bufferSizeMb = 512,
            bufferDurationSeconds = 180,
        )

        assertEquals(60_000, policy.minBufferMs)
        assertEquals(180_000, policy.maxBufferMs)
        assertEquals(512 * 1024 * 1024, policy.targetBufferBytes)
    }

    @Test
    fun lowRamDevicesClampConfiguredValuesAndDoNotRetainBackBuffer() {
        val policy = playbackBufferPolicy(isLowRamDevice = true)

        assertEquals(50_000, policy.minBufferMs)
        assertEquals(120_000, policy.maxBufferMs)
        assertEquals(LOW_RAM_BUFFER_SIZE_MB * 1024 * 1024, policy.targetBufferBytes)
        assertEquals(500, policy.bufferForPlaybackMs)
        assertEquals(2_000, policy.bufferForPlaybackAfterRebufferMs)
        assertEquals(0, policy.backBufferDurationMs)
        assertEquals(false, policy.retainBackBufferFromKeyframe)
    }

    @Test
    fun bufferSettingsAreClampedToSupportedBounds() {
        val policy = playbackBufferPolicy(isLowRamDevice = false, bufferSizeMb = Int.MAX_VALUE, bufferDurationSeconds = 1)

        assertEquals(MIN_BUFFER_DURATION_SECONDS * 1_000, policy.maxBufferMs)
        assertEquals(MAX_BUFFER_SIZE_MB * 1024 * 1024, policy.targetBufferBytes)
    }

    @Test
    fun ordinaryDeviceBufferBudgetRespectsAvailableAppHeap() {
        val policy = playbackBufferPolicy(
            isLowRamDevice = false,
            bufferSizeMb = 1024,
            memoryClassMb = 384,
        )

        assertEquals(256 * 1024 * 1024, policy.targetBufferBytes)
    }

    @Test
    fun nextEpisodePreloadSizeIsClampedAndConvertedToBytes() {
        assertEquals(16L * 1024 * 1024, episodePreloadLimitBytes(16))
        assertEquals(2L * 1024 * 1024, episodePreloadLimitBytes(Int.MIN_VALUE))
        assertEquals(64L * 1024 * 1024, episodePreloadLimitBytes(Int.MAX_VALUE))
    }
}
