package com.yellowgm.emby.ui.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackServiceArtworkTest {
    @Test
    fun staleArtworkRequestCannotReplaceTheCurrentEpisodeArtwork() {
        assertTrue(isCurrentNotificationArtworkRequest(8, 8, "episode-8.jpg", "episode-8.jpg"))
        assertFalse(isCurrentNotificationArtworkRequest(7, 8, "episode-7.jpg", "episode-8.jpg"))
        assertFalse(isCurrentNotificationArtworkRequest(8, 8, "episode-7.jpg", "episode-8.jpg"))
    }
}
