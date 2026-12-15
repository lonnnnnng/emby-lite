package com.yellowgm.emby.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackCleanupTest {

    @Test
    fun releasesTranscodeAfterStopReport() = runBlocking {
        val events = mutableListOf<String>()

        runPlaybackCleanup(
            reportStop = { events += "stop" },
            releaseTranscode = { events += "release" },
        )

        assertEquals(listOf("stop", "release"), events)
    }

    @Test
    fun stopFailureDoesNotSkipTranscodeRelease() = runBlocking {
        val events = mutableListOf<String>()

        runPlaybackCleanup(
            reportStop = {
                events += "stop"
                error("simulated server failure")
            },
            releaseTranscode = { events += "release" },
        )

        assertEquals(listOf("stop", "release"), events)
    }
}
