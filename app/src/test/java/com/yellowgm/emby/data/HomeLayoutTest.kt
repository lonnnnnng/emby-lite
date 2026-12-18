package com.yellowgm.emby.data

import java.time.LocalDate
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class HomeLayoutTest {
    private val session = Session("http://example.test/emby", "first", "测试", "test-token", "device")

    @Test
    fun oldServerPreferenceKeepsNewRecentRowEnabledByDefault() {
        val layout = EmbyRepository.HomeLayout.decode("resume=1|nextup=0|libraries=1")

        assertTrue(layout.showLatest)
        assertEquals(false, layout.showNextUp)
    }

    @Test
    fun recentRowVisibilitySurvivesEncoding() {
        val layout = EmbyRepository.HomeLayout(showLatest = false)

        assertEquals(false, EmbyRepository.HomeLayout.decode(layout.encode()).showLatest)
    }

    @Test
    fun libraryOrderUsesIdsAndAppendsNewLibraries() {
        val libraries = listOf(
            EmbyItem(id = "a", name = "原名称"),
            EmbyItem(id = "b", name = "新媒体库"),
            EmbyItem(id = "c", name = "改名后的媒体库"),
        )
        val layout = HomeLibraryLayout(listOf("c", "removed", "a"), hidden = setOf("a"))
        assertEquals(listOf("c", "a", "b"), layout.arrange(libraries).map(EmbyItem::id))
    }

    @Test
    fun recommendationCardsPreferArtworkAndKeepServerOrder() {
        val candidates = listOf(
            movie("poster-first"),
            movie("landscape").copy(backdropImageTags = listOf("backdrop")),
            movie("episode").copy(type = "Episode"),
            movie("logo").copy(imageTags = mapOf("Primary" to "poster", "Logo" to "logo")),
            movie("already-played").copy(userData = UserItemData(played = true)),
            movie("missing-image").copy(imageTags = emptyMap()),
            movie("landscape"),
            movie("poster-second").copy(type = "Series"),
            movie("poster-third"),
            movie("poster-fourth"),
        )

        assertEquals(
            listOf("landscape", "logo", "poster-first", "poster-second", "poster-third"),
            selectHomeRecommendations(candidates, HomeCarouselSource.RANDOM_UNWATCHED).map { it.id },
        )
    }

    @Test
    fun dailyCacheSeparatesAccountRouteAndDateAndDropsPlayedCards() = runBlocking {
        val cache = DailyRecommendationCache()
        val today = LocalDate.of(2026, 12, 18)
        assertEquals("first", cache.load(session, today) { listOf(movie("first")) }.single().id)
        assertEquals("first", cache.load(session, today) { error("same-day refresh hit the server") }.single().id)
        val otherUser = session.copy(userId = "second")
        assertEquals("second", cache.load(otherUser, today) { listOf(movie("second")) }.single().id)
        val otherRoute = session.copy(serverUrl = "http://example.test:8096/emby")
        assertTrue(cache.load(otherRoute, today) { emptyList() }.isEmpty())
        assertTrue(cache.load(otherRoute, today) { error("empty results should be cached") }.isEmpty())

        cache.invalidatePlayed(session, "first")
        assertEquals("third", cache.load(session, today) { listOf(movie("third")) }.single().id)
        assertEquals("next", cache.load(session, today.plusDays(1)) { listOf(movie("next")) }.single().id)
    }

    @Test
    fun failedRecommendationRequestCanBeRetried() = runBlocking {
        val cache = DailyRecommendationCache()
        try {
            cache.load(session) { throw java.io.IOException("temporary error") }
            fail("The caller must receive the error")
        } catch (_: java.io.IOException) {
            assertEquals("retry", cache.load(session) { listOf(movie("retry")) }.single().id)
        }
    }

    @Test
    fun carouselSourcesSendTheirOwnSortAndFilterToTheSelectedSession() {
        val api = EmbyApi(OkHttpClient(), Json)
        val request = api.carouselRequest(session, HomeCarouselSource.RANDOM_UNWATCHED)
        val url = request.url
        assertEquals("/emby/Users/first/Items", url.encodedPath)
        assertEquals("true", url.queryParameter("Recursive"))
        assertEquals("Random", url.queryParameter("SortBy"))
        assertNull(url.queryParameter("SortOrder"))
        assertNull(url.queryParameter("ParentId"))
        assertEquals("IsUnplayed", url.queryParameter("Filters"))
        assertEquals("Movie,Series", url.queryParameter("IncludeItemTypes"))
        assertEquals("Primary,Backdrop", url.queryParameter("ImageTypes"))
        assertEquals("Primary,Backdrop,Thumb,Logo", url.queryParameter("EnableImageTypes"))
        assertEquals("20", url.queryParameter("Limit"))
        assertEquals("0", url.queryParameter("StartIndex"))
        assertEquals(session.token, request.header("X-Emby-Token"))
        assertSame(session, request.tag(Session::class.java))

        val latest = api.carouselRequest(session, HomeCarouselSource.LATEST).url
        assertEquals("DateCreated,SortName", latest.queryParameter("SortBy"))
        assertEquals("Descending", latest.queryParameter("SortOrder"))
        assertNull(latest.queryParameter("Filters"))

        val rated = api.carouselRequest(session, HomeCarouselSource.TOP_RATED_UNWATCHED).url
        assertEquals("CommunityRating,SortName", rated.queryParameter("SortBy"))
        assertEquals("IsUnplayed", rated.queryParameter("Filters"))
        assertEquals("7", rated.queryParameter("MinCommunityRating"))

        val updated = api.carouselRequest(session, HomeCarouselSource.RECENT_SERIES).url
        assertEquals("DateLastContentAdded,SortName", updated.queryParameter("SortBy"))
        assertEquals("Series", updated.queryParameter("IncludeItemTypes"))
        assertNull(updated.queryParameter("Filters"))
    }

    @Test
    fun orderedSourcesKeepServerOrderAndApplyTheirOwnEligibility() {
        val played = movie("played").copy(userData = UserItemData(played = true), communityRating = 9.0)
        val low = movie("recent").copy(communityRating = 6.9)
        val series = movie("series").copy(
            type = "Series", backdropImageTags = listOf("backdrop"), communityRating = 8.5,
        )
        val items = listOf(played, low, series)

        assertEquals(items, selectHomeRecommendations(items, HomeCarouselSource.LATEST))
        assertEquals(listOf(series), selectHomeRecommendations(items, HomeCarouselSource.TOP_RATED_UNWATCHED))
        assertEquals(listOf(series), selectHomeRecommendations(items, HomeCarouselSource.RECENT_SERIES))
    }

    @Test
    fun oldMediaPreferencesDefaultToRandomAndSelectedSourceSurvivesSaving() {
        val old = Json.decodeFromString<MediaPreferences>("""{"showHomeArtwork":false}""")
        assertEquals(HomeCarouselSource.RANDOM_UNWATCHED, old.homeCarouselSource)
        val updated = old.copy(homeCarouselSource = HomeCarouselSource.LATEST)
        val saved = Json.encodeToString(MediaPreferences.serializer(), updated)
        assertEquals(updated, Json.decodeFromString<MediaPreferences>(saved))
    }

    private fun movie(id: String) = EmbyItem(id = id, type = "Movie", imageTags = mapOf("Primary" to "poster"))
}
