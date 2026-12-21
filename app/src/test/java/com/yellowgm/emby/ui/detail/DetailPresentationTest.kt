package com.yellowgm.emby.ui.detail

import com.yellowgm.emby.data.ExternalUrlInfo
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.MediaStream
import com.yellowgm.emby.data.mediaResolutionLabel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPresentationTest {
    @Test
    fun resumeProgressUsesCurrentRuntimeAndStaysWithinButtonBounds() {
        assertEquals(0.25f, resumeProgressFraction(25L, 100L)!!, 0.001f)
        assertEquals(1f, resumeProgressFraction(120L, 100L)!!, 0f)
        assertEquals(null, resumeProgressFraction(0L, 100L))
        assertEquals(null, resumeProgressFraction(20L, null))
        assertEquals(null, resumeProgressFraction(20L, 0L))
    }

    @Test
    fun mediaResolutionUsesCommonLabelsAndIgnoresDimensionOrientation() {
        assertEquals("720p", mediaResolutionLabel(1280, 720))
        assertEquals("720p", mediaResolutionLabel(960, 538))
        assertEquals("480p", mediaResolutionLabel(720, 404))
        assertEquals("1080p", mediaResolutionLabel(1920, 1080))
        assertEquals("1080p", mediaResolutionLabel(1080, 1920))
        assertEquals("2K", mediaResolutionLabel(2560, 1440))
        assertEquals("3K", mediaResolutionLabel(3200, 1800))
        assertEquals("4K", mediaResolutionLabel(3840, 2160))
        assertEquals("8K", mediaResolutionLabel(7680, 4320))
        assertEquals(null, mediaResolutionLabel(null, null))
    }

    @Test
    fun externalLinksUseServerUrlsAndSafeProviderFallbacks() {
        val links = buildExternalLinks(
            externalUrls = listOf(
                ExternalUrlInfo(name = "IMDb", url = "https://imdb.example/title/tt123"),
                ExternalUrlInfo(name = "Unsafe", url = "javascript:alert(1)"),
            ),
            providerIds = mapOf("Tmdb" to "456", "Tvdb" to "789", "Trakt" to "012"),
            itemType = "Series",
        )

        assertEquals(listOf("IMDb", "TheMovieDb", "TheTVDB", "Trakt"), links.map { it.name })
        assertEquals("https://www.themoviedb.org/tv/456", links[1].url)
        assertEquals("https://thetvdb.com/series/789", links[2].url)
        assertEquals("https://trakt.tv/shows/012", links[3].url)
    }

    @Test
    fun mediaFieldsIncludeVideoAudioAndSourceProperties() {
        val fields = mediaStreamFields(
            stream = MediaStream(
                type = "Video",
                index = 1,
                codec = "h264",
                width = 1920,
                height = 1080,
                bitrate = 2_621_440,
                averageFrameRate = 25f,
                colorSpace = "bt709",
                isDefault = true,
            ),
            source = MediaSource(
                container = "mp4",
                size = 1_610_612_736,
                bitrate = 2_621_440,
            ),
        ).associate { it.label to it.value }

        assertEquals("1080p · 1920 × 1080", fields["分辨率"])
        assertEquals("25.00 fps", fields["帧率"])
        assertEquals("bt709", fields["色彩空间"])
        assertEquals("是", fields["默认轨道"])
        assertEquals("1.5 GB", fields["文件大小"])
        assertTrue(fields.containsKey("片源码率"))
    }
}
