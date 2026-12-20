package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlaybackPreferenceTest {
    @Test
    fun choosesVersionByResolutionAndKeepsServerOrderForUnknownMedia() {
        val versions = listOf(
            MediaSource(id = "unknown"),
            MediaSource(id = "hd", mediaStreams = listOf(MediaStream(type = "Video", height = 720))),
            MediaSource(id = "uhd", mediaStreams = listOf(MediaStream(type = "Video", height = 2160))),
        )
        assertEquals("unknown", versions.preferredVersion(VersionPreference.SERVER)?.id)
        assertEquals("hd", versions.preferredVersion(VersionPreference.LOWEST)?.id)
        assertEquals("uhd", versions.preferredVersion(VersionPreference.HIGHEST)?.id)
    }

    @Test
    fun searchQualityUsesReportedRangeResolutionAndBitrate() {
        val dv = MediaStream(type = "Video", height = 2160, bitrate = 20_000_000, extendedVideoType = "DoviWithHdr10")
        assertEquals("杜比视界 · 4K · 20.0 Mbps", EmbyItem(mediaStreams = listOf(dv)).searchQualityLabel())
        val hdr = dv.copy(extendedVideoType = "DoviInvalid", videoRange = "HDR 10", height = 1080, bitrate = 890_000)
        assertEquals("HDR · 1080p · 890 kbps", EmbyItem(mediaStreams = listOf(hdr)).searchQualityLabel())
        assertNull(EmbyItem(mediaStreams = listOf(MediaStream(type = "Audio"))).searchQualityLabel())
    }

    @Test
    fun searchQualityUsesCommonBandForWideCompressedVideo() {
        val video = MediaStream(type = "Video", width = 1280, height = 538, bitrate = 745_583)
        assertEquals("720p · 745 kbps", EmbyItem(mediaStreams = listOf(video)).searchQualityLabel())
    }

    @Test
    fun searchQualityOmitsResolutionWhenOneVideoDimensionIsMissing() {
        val video = MediaStream(type = "Video", width = 1280, bitrate = 745_583)
        assertEquals("745 kbps", EmbyItem(mediaStreams = listOf(video)).searchQualityLabel())
    }

    @Test
    fun introOnlyUsesCompleteEmbyChapterMarkers() {
        val intro = ChapterInfo(startPositionTicks = 50_000_000L, markerType = "IntroStart")
        val end = ChapterInfo(startPositionTicks = 950_000_000L, markerType = "IntroEnd")
        val regular = ChapterInfo(startPositionTicks = 600_000_000L, markerType = "Chapter")
        assertEquals(5_000L to 95_000L, listOf(intro, regular, end).introBoundsMs())
        assertNull(listOf(intro, regular).introBoundsMs())
        assertNull(listOf(intro, end.copy(startPositionTicks = 10_000L)).introBoundsMs())
    }

    @Test
    fun playableChaptersHideIntroMarkersAndKeepOriginalImageIndices() {
        val start = ChapterInfo(startPositionTicks = 80_000_000L, markerType = "IntroStart")
        val end = ChapterInfo(startPositionTicks = 250_000_000L, markerType = "IntroEnd")
        val intro = ChapterInfo(startPositionTicks = 80_000_000L, markerType = "Chapter", name = "Intro", imageTag = "same")
        val program = ChapterInfo(startPositionTicks = 250_000_000L, name = "Main Program", imageTag = "same")
        val item = listOf(start, intro, end, program)
        val source = item.map { it.copy(imageTag = null) }

        assertEquals(
            listOf(ChapterMarker(8_000L, "Intro", "1/same"), ChapterMarker(25_000L, "Main Program", "3/same")),
            source.playableChapters(item) { index, tag -> "$index/$tag" },
        )
    }

    @Test
    fun matchesEmbyLanguageAliasesAndPrefersMatchingChineseScript() {
        val tracks = listOf("eng", "chi", "cht", "zho-Hans", "jpn")
        assertEquals("eng", preferredLanguageTrack(tracks, "en") { it })
        assertEquals("chi", preferredLanguageTrack(tracks, "zh") { it })
        assertEquals("zho-Hans", preferredLanguageTrack(tracks, "zh-Hans") { it })
        assertEquals("cht", preferredLanguageTrack(tracks, "zh-Hant") { it })
        assertNull(preferredLanguageTrack(listOf("chs"), "zh-Hant") { it })
    }

    @Test
    fun locatesEmbyThumbnailByPositionEvenWhenImageTagsRepeat() {
        val set = Json.decodeFromString(ThumbnailSet.serializer(), """
            {"AspectRatio":1.7778,"Thumbnails":[
                {"PositionTicks":0,"ImageTag":"same-tag"},
                {"PositionTicks":100000000,"ImageTag":"same-tag"},
                {"PositionTicks":300000000,"ImageTag":"same-tag"}
            ]}
        """.trimIndent())
        assertEquals(0L, set.frameAt(9_999)?.positionTicks)
        assertEquals(100_000_000L, set.frameAt(10_000)?.positionTicks)
        assertEquals(100_000_000L, set.frameAt(29_999)?.positionTicks)
        assertEquals(300_000_000L, set.frameAt(Long.MAX_VALUE)?.positionTicks)
        assertNull(ThumbnailSet().frameAt(0))
    }
}
