package com.yellowgm.emby.ui.player

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerGestureSafetyTest {

    @Test
    fun pendingTapStillProtectsTheControlAreaAfterTheHudHides() {
        val firstTap = PlayerBackgroundTap(Offset(60f, 250f), 1_000L, listOf(Rect(76f, 176f, 174f, 324f)))

        assertTrue(firstTap.isCloseTo(Offset(75f, 250f), 1_120L))
        assertTrue(firstTap.protects(Offset(77f, 250f)))
        assertFalse(firstTap.protects(Offset(75f, 250f)))
        assertFalse(firstTap.isCloseTo(Offset(75f, 250f), 1_300L))
    }
}
