package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.MediaStream
import com.yellowgm.emby.data.PlaybackPlan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackStatsTest {

    @Test
    fun mapsHillsStyleSourceVideoMetadataSeparatelyFromActivePlayback() {
        val sourceVideo = MediaStream(
            type = "Video",
            codec = "hevc",
            videoRange = "DOVI",
            videoRangeType = "DOVIWithHDR10",
            extendedVideoType = "DOVI",
            extendedVideoSubTypeDescription = "Profile 8.1",
            width = 3840,
            height = 2160,
            averageFrameRate = 23.976f,
            bitDepth = 10,
            colorPrimaries = "bt2020",
            colorSpace = "bt2020nc",
            colorTransfer = "smpte2084",
        )
        val plan = PlaybackPlan(
            itemId = "item",
            title = "Example",
            url = "https://media.example/video",
            isHls = false,
            transcode = true,
            mediaSourceId = "source",
            playSessionId = "session",
            startPositionMs = 0,
            durationMs = 100_000,
            videoLabel = null,
            container = "mkv",
            sourceContainer = "mkv",
            sourceSizeBytes = 15_000_000_000,
            sourceBitrate = 25_000_000,
            sourceVideo = sourceVideo,
        )

        val stats = buildStats(plan, video = null, audio = null)

        assertEquals(15_000_000_000, stats.sourceSizeBytes)
        assertEquals(25_000_000L, stats.sourceBitrate)
        assertEquals("MKV", stats.sourceContainer)
        assertEquals("3840x2160", "${stats.sourceWidth}x${stats.sourceHeight}")
        assertEquals("HEVC", stats.sourceCodec)
        assertEquals("DOVI", stats.sourceDynamicRange)
        assertEquals("Profile 8.1", stats.sourceDolbyVisionProfile)
        assertEquals(10, stats.sourceBitDepth)
        assertNull(stats.audioCodec)
        assertNull(stats.width)
    }

    @Test
    fun keepsActiveDecoderFormatSeparateFromSourceMetadata() {
        val plan = PlaybackPlan(
            itemId = "item",
            title = "Example",
            url = "https://media.example/transcode.m3u8",
            isHls = true,
            transcode = true,
            mediaSourceId = "source",
            playSessionId = "session",
            startPositionMs = 0,
            durationMs = 100_000,
            videoLabel = null,
        )
        val activeVideo = androidx.media3.common.Format.Builder()
            .setWidth(1920)
            .setHeight(1080)
            .setFrameRate(25f)
            .setAverageBitrate(4_000_000)
            .setCodecs("avc1.640028")
            .build()
        val activeAudio = androidx.media3.common.Format.Builder()
            .setChannelCount(2)
            .setSampleRate(48_000)
            .setAverageBitrate(192_000)
            .setCodecs("mp4a.40.2")
            .build()

        val stats = buildStats(plan, activeVideo, activeAudio)

        assertEquals(1920, stats.width)
        assertEquals(1080, stats.height)
        assertEquals(25f, stats.frameRate)
        assertEquals(4_000_000, stats.videoBitrate)
        assertEquals(2, stats.audioChannels)
        assertEquals(48_000, stats.audioSampleRate)
        assertNull(stats.sourceWidth)
        assertNull(stats.sourceBitrate)
    }

    @Test
    fun formatsSourceSizeAndBitrateUsingHillsStyleBinaryUnits() {
        assertEquals("1 KB", formatStatsSize(1024))
        assertEquals("1.5 MB", formatStatsSize(1_572_864))
        assertEquals("1 Mbps", formatStatsBitrate(1_048_576))
        assertNull(formatStatsSize(null))
        assertNull(formatStatsBitrate(0))
    }
}
