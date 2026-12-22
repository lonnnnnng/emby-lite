package com.yellowgm.emby.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerSeekTrackTest {
    @Test
    fun keepsThumbVisibleAtBothEndsOfTheTrack() {
        // long：零进度和片尾都要保留可见滑块，避免用户误以为进度控件尚未加载。
        assertEquals(7f, seekThumbCenterX(0f, 100f, 7f), 0.001f)
        assertEquals(50f, seekThumbCenterX(0.5f, 100f, 7f), 0.001f)
        assertEquals(93f, seekThumbCenterX(1f, 100f, 7f), 0.001f)
    }

    @Test
    fun clampsInvalidProgressAndSmallTrackGeometry() {
        assertEquals(7f, seekThumbCenterX(-1f, 100f, 7f), 0.001f)
        assertEquals(93f, seekThumbCenterX(2f, 100f, 7f), 0.001f)
        assertEquals(4f, seekThumbCenterX(0f, 8f, 7f), 0.001f)
    }
}
