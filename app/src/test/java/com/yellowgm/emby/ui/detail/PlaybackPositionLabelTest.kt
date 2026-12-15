package com.yellowgm.emby.ui.detail

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPositionLabelTest {
    @Test
    fun formatsEpisodeResumePositionLikeClockTime() {
        assertEquals("15:29", playbackPositionLabel(929L * 10_000_000L))
    }

    @Test
    fun includesHoursWhenPlaybackHasPassedOneHour() {
        assertEquals("1:02:03", playbackPositionLabel(3_723L * 10_000_000L))
    }
}
