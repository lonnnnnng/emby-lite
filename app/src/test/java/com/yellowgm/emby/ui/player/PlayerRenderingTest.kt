package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.PlaybackPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerRenderingTest {
    @Test
    fun renderOffsetsAreAppliedWithoutChangingPlaybackMilliseconds() {
        assertEquals(10_100_000L, renderTimeUs(10_000_000L, 100))
        assertEquals(9_900_000L, renderTimeUs(10_000_000L, -100))
    }

    @Test
    fun sleepTimerRoundsRemainingTimeUpAndExpiresAtItsDeadline() {
        assertEquals(2, sleepTimerRemainingMinutes(120_001L, 60_000L))
        assertEquals(1, sleepTimerRemainingMinutes(120_000L, 60_000L))
        assertEquals(0, sleepTimerRemainingMinutes(120_000L, 120_000L))
        assertFalse(sleepTimerExpired(0L, 500L))
        assertFalse(sleepTimerExpired(120_000L, 119_999L))
        assertTrue(sleepTimerExpired(120_000L, 120_000L))
    }

    @Test
    fun subtitleSelectionNoOpsOnlyWhenTheTrackIsActuallyAvailableOrAttached() {
        assertTrue(subtitleSelectionAlreadyApplied(3, 3, false, setOf(3), emptySet()))
        assertTrue(subtitleSelectionAlreadyApplied(3, 3, false, emptySet(), setOf(3)))
        assertFalse(subtitleSelectionAlreadyApplied(3, 3, false, emptySet(), emptySet()))
        assertFalse(subtitleSelectionAlreadyApplied(3, 3, true, setOf(3), emptySet()))
        assertTrue(subtitleSelectionAlreadyApplied(null, null, false, emptySet(), emptySet()))
    }

    @Test
    fun creditsAutoSkipOnlyStartsAtAValidMarkerBeforeTheEnd() {
        assertTrue(inCredits(90_000, 100_000, 90_000))
        assertTrue(inCredits(90_000, 100_000, 99_999))
        assertFalse(inCredits(null, 100_000, 90_000))
        assertFalse(inCredits(100_000, 100_000, 100_000))
        assertFalse(inCredits(90_000, 100_000, 100_000))
        assertFalse(inCredits(110_000, 100_000, 99_999))
    }

    @Test
    fun originalQualityDoesNotRequireAClientTranscodeWhenEmbySelectsTheFallback() {
        val plan = PlaybackPlan(itemId = "item", title = "demo", url = "https://media.example",
            isHls = false, transcode = true, mediaSourceId = "source", playSessionId = "play",
            startPositionMs = 0, durationMs = 100_000, videoLabel = null)
        assertTrue(acceptsPlaybackChange(0, null, plan))
        assertFalse(acceptsPlaybackChange(1, null, plan.copy(transcode = false)))
    }

    @Test
    fun missingAudioIndexUsesServerDefaultUnlessAudioWasExplicitlyDisabled() {
        assertFalse(audioOutputDisabledAfterStreamChange(null, false))
        assertTrue(audioOutputDisabledAfterStreamChange(null, true))
        assertFalse(audioOutputDisabledAfterStreamChange(2, true))
    }

    @Test
    fun playlistUsesSeasonAndEpisodeNumbersWithoutDuplicatingTheTitle() {
        val episode = EmbyItem(name = "止境", type = "Episode", parentIndexNumber = 1, indexNumber = 5)
        assertEquals("S1E5 · 止境", queueTitle(episode))
        assertEquals("S1E5", queueTitle(episode.copy(name = "S1E5")))
        assertEquals("E5 · 止境", queueTitle(episode.copy(parentIndexNumber = null)))
        assertEquals("止境", queueTitle(episode.copy(indexNumber = null)))
    }

    @Test
    fun trackAnnotationsPreserveServerNamesAndAvoidDuplicateDefaults() {
        val audio = TrackOption(1, "Chinese AAC stereo", isDefault = true)
        assertEquals("Chinese AAC stereo (默认)", audio.menuLabel())
        assertEquals("国语（默认）", audio.copy(label = "国语（默认）").menuLabel())
        assertEquals("国语 [3]", audio.copy(label = "国语 [3]", isDefault = false).menuLabel())
    }

    @Test
    fun trackChoiceLabelsHideInternalIndicesUnlessNamesAreDuplicated() {
        val single = listOf(TrackOption(3, "Chinese (默认 MOV_TEXT) [3]", isDefault = true))
        assertEquals(mapOf(3 to "Chinese (默认 MOV_TEXT)"), single.menuLabels())

        val duplicates = listOf(
            TrackOption(3, "国语 [3]"),
            TrackOption(4, "国语 [4]"),
        )
        assertEquals(mapOf(3 to "国语 [3]", 4 to "国语 [4]"), duplicates.menuLabels())
    }
}
