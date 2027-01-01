package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.PlayerControlPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

class BackgroundPlaybackModeTest {

    @Test
    fun backgroundAudioOnlyKeepsAudioWithoutVideoAndWorksWithoutVideoBackgroundPreference() {
        val controls = PlayerControlPreferences(backgroundAudioOnly = true)

        assertEquals(
            BackgroundPlaybackMode.AUDIO_ONLY,
            backgroundPlaybackMode(foreground = false, inPictureInPicture = false, controls = controls),
        )
    }

    @Test
    fun existingBackgroundPlaybackContinuesVideoWhenAudioOnlyIsDisabled() {
        val controls = PlayerControlPreferences(backgroundPlayback = true)

        assertEquals(
            BackgroundPlaybackMode.VIDEO,
            backgroundPlaybackMode(foreground = false, inPictureInPicture = false, controls = controls),
        )
    }

    @Test
    fun noBackgroundPreferencePausesAndPictureInPictureKeepsVideoForegrounded() {
        assertEquals(
            BackgroundPlaybackMode.PAUSE,
            backgroundPlaybackMode(foreground = false, inPictureInPicture = false, controls = PlayerControlPreferences()),
        )
        assertEquals(
            BackgroundPlaybackMode.FOREGROUND,
            backgroundPlaybackMode(
                foreground = false,
                inPictureInPicture = true,
                controls = PlayerControlPreferences(backgroundAudioOnly = true),
            ),
        )
    }

    @Test
    fun backgroundAudioOnlySuppressesAutomaticPictureInPicture() {
        val controls = PlayerControlPreferences(autoPictureInPicture = true, backgroundAudioOnly = true)

        assertEquals(false, shouldAutomaticallyEnterPictureInPicture(controls, playing = true, inPictureInPicture = false))
        assertEquals(true, shouldAutomaticallyEnterPictureInPicture(controls.copy(backgroundAudioOnly = false), playing = true, inPictureInPicture = false))
        assertEquals(false, shouldAutomaticallyEnterPictureInPicture(controls.copy(backgroundAudioOnly = false), playing = false, inPictureInPicture = false))
    }

    @Test
    fun lockScreenContinuesPlaybackIndependentlyFromReturnToHomePreference() {
        assertEquals(BackgroundPlaybackMode.AUDIO_ONLY,
            backgroundPlaybackMode(false, false, PlayerControlPreferences(continueOnLockScreen = true), true))
        assertEquals(BackgroundPlaybackMode.PAUSE,
            backgroundPlaybackMode(false, false, PlayerControlPreferences(continueOnLockScreen = false), true))
    }

    @Test
    fun lockScreenDoesNotClosePictureInPicturePlayback() {
        assertEquals(false, shouldCloseAfterPictureInPicture(false, false, true))
        assertEquals(true, shouldCloseAfterPictureInPicture(false, false, false))
    }

    @Test
    fun removingTaskKeepsAnActiveRequestedBackgroundSession() {
        assertEquals(true, shouldKeepPlaybackAfterTaskRemoved(
            backgroundRequested = true,
            hasPlayer = true,
            playbackEnded = false,
            playbackIdle = false,
        ))
        assertEquals(false, shouldKeepPlaybackAfterTaskRemoved(true, true, playbackEnded = true, playbackIdle = false))
        assertEquals(false, shouldKeepPlaybackAfterTaskRemoved(true, true, playbackEnded = false, playbackIdle = true))
        assertEquals(false, shouldKeepPlaybackAfterTaskRemoved(false, true, playbackEnded = false, playbackIdle = false))
        assertEquals(false, shouldKeepPlaybackAfterTaskRemoved(true, false, playbackEnded = false, playbackIdle = true))
    }

    @Test
    fun unlockingReturnsToForegroundVideoMode() {
        val controls = PlayerControlPreferences(continueOnLockScreen = true)

        assertEquals(BackgroundPlaybackMode.AUDIO_ONLY, backgroundPlaybackMode(false, false, controls, screenLocked = true))
        assertEquals(BackgroundPlaybackMode.FOREGROUND, backgroundPlaybackMode(true, false, controls, screenLocked = false))
    }
}
