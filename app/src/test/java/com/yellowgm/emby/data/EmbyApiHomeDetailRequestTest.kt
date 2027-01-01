package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyApiHomeDetailRequestTest {
    private val api = EmbyApi(OkHttpClient(), Json)
    private val session = Session(
        serverUrl = "http://emby.example:8096",
        userId = "user-1",
        userName = "Test",
        token = "token",
        deviceId = "device-1",
    )

    @Test
    fun homeResumeUsesHillsWindowAndRetainsFieldsNeededByCards() {
        val requestUrl = api.resumeUrl(session)

        assertEquals("/Users/user-1/Items/Resume", requestUrl.encodedPath)
        assertEquals("50", requestUrl.queryParameter("Limit"))
        assertEquals("0", requestUrl.queryParameter("StartIndex"))
        assertEquals("", requestUrl.queryParameter("ParentId"))
        assertEquals("Video", requestUrl.queryParameter("MediaTypes"))
        assertEquals("1", requestUrl.queryParameter("ImageTypeLimit"))
        assertTrue(requestUrl.queryParameter("Fields").orEmpty().contains("CanDownload"))
        assertTrue(requestUrl.queryParameter("Fields").orEmpty().contains("RunTimeTicks"))
    }

    @Test
    fun homeLatestAndNextUpUseDocumentedFieldsAndLimits() {
        val latest = api.latestUrl(session, "library-1")
        assertEquals("/Users/user-1/Items/Latest", latest.encodedPath)
        assertEquals("library-1", latest.queryParameter("ParentId"))
        assertEquals("20", latest.queryParameter("limit"))
        assertEquals("1", latest.queryParameter("ImageTypeLimit"))
        assertTrue(latest.queryParameter("Fields").orEmpty().contains("PrimaryImageAspectRatio"))
        assertTrue(latest.queryParameter("Fields").orEmpty().contains("Path"))

        val nextUp = api.nextUpUrl(session)
        assertEquals("/Shows/NextUp", nextUp.encodedPath)
        assertEquals("user-1", nextUp.queryParameter("UserId"))
        assertEquals("false", nextUp.queryParameter("EnableResumable"))
        assertEquals("30", nextUp.queryParameter("Limit"))
        assertEquals("0", nextUp.queryParameter("StartIndex"))
        assertTrue(nextUp.queryParameter("Fields").orEmpty().contains("People"))
        assertTrue(nextUp.queryParameter("Fields").orEmpty().contains("Chapters"))
    }

    @Test
    fun randomCarouselRequestsDocumentedArtworkMetadata() {
        val requestUrl = api.carouselRequest(session, HomeCarouselSource.RANDOM_UNWATCHED).url

        assertEquals("Random", requestUrl.queryParameter("SortBy"))
        assertEquals("IsUnplayed", requestUrl.queryParameter("Filters"))
        assertTrue(requestUrl.queryParameter("Fields").orEmpty().contains("PrimaryImageAspectRatio"))
        assertTrue(requestUrl.queryParameter("Fields").orEmpty().contains("ProviderIds"))
        assertTrue(requestUrl.queryParameter("Fields").orEmpty().contains("CanDownload"))
    }

    @Test
    fun detailRequestsIncludeHillsImageMetadataAndUiFields() {
        val item = api.itemUrl(session, "item-1")
        assertEquals("/Users/user-1/Items/item-1", item.encodedPath)
        assertEquals("Primary,Backdrop,Thumb,Logo", item.queryParameter("EnableImageTypes"))
        assertEquals("1", item.queryParameter("ImageTypeLimit"))
        assertTrue(item.queryParameter("Fields").orEmpty().contains("People"))
        assertTrue(item.queryParameter("Fields").orEmpty().contains("MediaSources"))
        assertTrue(item.queryParameter("Fields").orEmpty().contains("Trickplay"))

        val similar = api.similarUrl(session, "item-1")
        assertEquals("20", similar.queryParameter("Limit"))
        assertEquals("Primary,Backdrop,Thumb,Logo", similar.queryParameter("EnableImageTypes"))
        assertTrue(similar.queryParameter("Fields").orEmpty().contains("PrimaryImageAspectRatio"))

        val seasons = api.seasonsUrl(session, "series-1")
        assertEquals("user-1", seasons.queryParameter("UserId"))
        assertEquals("1", seasons.queryParameter("ImageTypeLimit"))
        assertTrue(seasons.queryParameter("Fields").orEmpty().contains("RecursiveItemCount"))
        assertTrue(seasons.queryParameter("Fields").orEmpty().contains("ProviderIds"))
    }

    @Test
    fun backgroundAudioUsesSeekableHlsAtSelectedBitrate() {
        val stream = api.audioOnlyStreamUrl(
            session = session,
            itemId = "episode-1",
            mediaSourceId = "source-2",
            playSessionId = "play-session-3",
            audioStreamIndex = 4,
            bitrateKbps = 96,
        ).toHttpUrl()

        assertEquals("/audio/episode-1/main.m3u8", stream.encodedPath)
        assertEquals("source-2", stream.queryParameter("MediaSourceId"))
        assertEquals("play-session-3", stream.queryParameter("PlaySessionId"))
        assertEquals("device-1", stream.queryParameter("DeviceId"))
        assertEquals("ts", stream.queryParameter("Container"))
        assertEquals("aac", stream.queryParameter("AudioCodec"))
        assertEquals("96000", stream.queryParameter("AudioBitRate"))
        assertEquals("2", stream.queryParameter("MaxAudioChannels"))
        assertEquals("4", stream.queryParameter("AudioStreamIndex"))
        assertEquals("false", stream.queryParameter("EnableAutoStreamCopy"))
        assertEquals(null, stream.queryParameter("StartTimeTicks"))
        assertEquals("token", stream.queryParameter("api_key"))
        assertEquals("false", stream.queryParameter("Static"))
    }

    @Test
    fun backgroundAudioBitrateIsClampedToSupportedRange() {
        val stream = api.audioOnlyStreamUrl(session, "episode-1", "source-1", null, null, 1)
        assertEquals("32000", stream.toHttpUrl().queryParameter("AudioBitRate"))
    }

    @Test
    fun audioOnlyPlaybackProfileOffersAudioHlsWithoutVideoCapabilities() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"MediaSources":[]}"""))
        server.start()
        val localApi = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val localSession = session.copy(serverUrl = server.url("/").toString())

        try {
            kotlinx.coroutines.runBlocking {
                localApi.playbackInfo(
                    session = localSession,
                    itemId = "episode-1",
                    forceTranscode = false,
                    maxHeight = 1080,
                    audioOnly = true,
                )
            }
            val request = server.takeRequest()
            val profile = Json.parseToJsonElement(request.body.readUtf8())
                .jsonObject["DeviceProfile"]!!.jsonObject
            val directTypes = profile["DirectPlayProfiles"]!!.jsonArray.map {
                it.jsonObject["Type"]!!.jsonPrimitive.content
            }
            val transcodeProfiles = profile["TranscodingProfiles"]!!.jsonArray.map { it.jsonObject }

            assertEquals("/Items/episode-1/PlaybackInfo", request.requestUrl?.encodedPath)
            assertEquals(listOf("Audio"), directTypes)
            assertEquals(1, transcodeProfiles.size)
            assertEquals("Audio", transcodeProfiles.single()["Type"]!!.jsonPrimitive.content)
            assertEquals("hls", transcodeProfiles.single()["Protocol"]!!.jsonPrimitive.content)
            assertEquals("aac", transcodeProfiles.single()["AudioCodec"]!!.jsonPrimitive.content)
            assertTrue(profile["CodecProfiles"]!!.jsonArray.none {
                it.jsonObject["Type"]?.jsonPrimitive?.content == "Video"
            })
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun episodePagingAndBoxSetMembershipKeepTheirOwnRequestSemantics() {
        val episodes = api.episodesUrl(session, "series-1", startIndex = 300, seasonId = "season-2")
        assertEquals("/Shows/series-1/Episodes", episodes.encodedPath)
        assertEquals("season-2", episodes.queryParameter("SeasonId"))
        assertEquals("300", episodes.queryParameter("StartIndex"))
        assertEquals("300", episodes.queryParameter("Limit"))
        assertEquals("Primary,Backdrop,Thumb,Logo", episodes.queryParameter("EnableImageTypes"))
        assertTrue(episodes.queryParameter("Fields").orEmpty().contains("Chapters"))
        assertTrue(episodes.queryParameter("Fields").orEmpty().contains("People"))
        assertTrue(episodes.queryParameter("Fields").orEmpty().contains("PremiereDate"))
        assertTrue(episodes.queryParameter("Fields").orEmpty().contains("SeriesInfo"))

        val boxSets = api.boxSetsContainingUrl(session, "movie-1")
        assertEquals("/Users/user-1/Items", boxSets.encodedPath)
        assertEquals("BoxSet", boxSets.queryParameter("IncludeItemTypes"))
        assertEquals("movie-1", boxSets.queryParameter("ListItemIds"))
        assertEquals("true", boxSets.queryParameter("Recursive"))
    }

    @Test
    fun favoritesRequestsCanContinueFromThePreviousPage() {
        val firstPage = api.favoritesUrl(session, limit = 60, startIndex = 0)
        val laterPage = api.favoritesUrl(session, limit = 60, startIndex = 60)

        assertEquals("0", firstPage.queryParameter("StartIndex"))
        assertEquals("60", firstPage.queryParameter("Limit"))
        assertEquals("60", laterPage.queryParameter("StartIndex"))
        assertEquals("IsFavorite", laterPage.queryParameter("Filters"))
        assertEquals("true", laterPage.queryParameter("Recursive"))
        assertEquals("Movie,Series,Episode,Video,MusicVideo,Audio,BoxSet", laterPage.queryParameter("IncludeItemTypes"))
    }

    @Test
    fun favoritesRequestKeepsTheExplicitAccountsFullIdentity() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"Items":[],"TotalRecordCount":0}"""))
        server.start()
        val sourceSession = session.copy(
            serverUrl = server.url("/").toString().trimEnd('/'),
            userId = "source-user",
            token = "source-token",
            deviceId = "source-device",
        )
        val activeSession = sourceSession.copy(userId = "active-user", token = "active-token", deviceId = "active-device")
        val localApi = EmbyApi(OkHttpClient(), Json, currentSession = { activeSession }, httpLog = { _, _ -> })

        try {
            kotlinx.coroutines.runBlocking { localApi.favorites(sourceSession, limit = 10) }
            val request = server.takeRequest()

            assertEquals("source-user", request.requestUrl?.queryParameter("UserId"))
            assertEquals("source-token", request.getHeader("X-Emby-Token"))
            assertEquals("source-device", request.getHeader("X-Emby-Device-Id"))
            assertTrue(request.getHeader("X-Emby-Authorization").orEmpty().contains("DeviceId=\"source-device\""))
        } finally {
            server.shutdown()
        }
    }
}
