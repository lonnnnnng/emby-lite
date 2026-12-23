package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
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
}
