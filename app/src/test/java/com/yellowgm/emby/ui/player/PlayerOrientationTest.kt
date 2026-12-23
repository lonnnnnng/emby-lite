package com.yellowgm.emby.ui.player

import android.content.pm.ActivityInfo
import android.content.res.Configuration
import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerOrientationTest {
    @Test
    fun unspecifiedPortraitEntryRestoresPortrait() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT,
            playerOrientationToRestore(
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED,
                Configuration.ORIENTATION_PORTRAIT,
            ),
        )
    }

    @Test
    fun explicitOrientationIsPreserved() {
        assertEquals(
            ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
            playerOrientationToRestore(
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE,
                Configuration.ORIENTATION_PORTRAIT,
            ),
        )
    }
}
