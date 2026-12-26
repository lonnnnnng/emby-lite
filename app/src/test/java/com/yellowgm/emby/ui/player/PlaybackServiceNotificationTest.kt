package com.yellowgm.emby.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackServiceNotificationTest {
    @Test
    fun customNotificationPlacesNextEpisodeBeforeForwardWhenAvailable() {
        assertEquals(
            listOf(
                PlaybackNotificationAction(PlaybackNotificationActionKind.REWIND, "快退"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.PLAY_PAUSE, "暂停"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.NEXT_EPISODE, "下一集"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.FORWARD, "快进"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.STOP, "停止"),
            ),
            playbackNotificationActions(hasNextEpisodeAction = true, playing = true),
        )
    }

    @Test
    fun customNotificationKeepsPlayPauseAndForwardOrderWithoutNextEpisode() {
        assertEquals(
            listOf(
                PlaybackNotificationAction(PlaybackNotificationActionKind.REWIND, "快退"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.PLAY_PAUSE, "播放"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.FORWARD, "快进"),
                PlaybackNotificationAction(PlaybackNotificationActionKind.STOP, "停止"),
            ),
            playbackNotificationActions(hasNextEpisodeAction = false, playing = false),
        )
    }
}
