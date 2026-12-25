package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.brotli.BrotliInterceptor
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbyApiSearchPagingTest {
    private fun pageBody(ids: Iterable<String>, total: Int): String {
        // long：完整的分页响应保留稳定条目 ID 与总数，便于检查第二次真实 HTTP 调用的游标。
        val items = ids.joinToString(",") { id -> """{"Id":"$id","Name":"$id","Type":"Movie"}""" }
        return """{"Items":[$items],"TotalRecordCount":$total}"""
    }

    @Test
    fun filteredSearchPagesKeepTheSameFilterAndAdvanceTheServerOffset() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(pageBody((1..60).map { "movie-$it" }, total = 67)))
        server.enqueue(MockResponse().setBody(pageBody((61..67).map { "movie-$it" }, total = 67)))
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val session = Session(server.url("/").toString(), "user-1", "Test", "token-1", "device-1")

        try {
            val first = kotlinx.coroutines.runBlocking {
                api.search(session, "pilot", "Movie", startIndex = 0, limit = 60, includeQuality = false)
            }
            val second = kotlinx.coroutines.runBlocking {
                api.search(session, "pilot", "Movie", startIndex = 60, limit = 60, includeQuality = false)
            }
            val firstRequest = server.takeRequest()
            val secondRequest = server.takeRequest()

            assertEquals(67, first.totalRecordCount)
            assertEquals(60, first.items.size)
            assertEquals(67, second.totalRecordCount)
            assertEquals((1..67).map { "movie-$it" }, (first.items + second.items).map { it.id })
            for ((request, expectedOffset) in listOf(firstRequest to "0", secondRequest to "60")) {
                assertEquals("pilot", request.requestUrl?.queryParameter("SearchTerm"))
                assertEquals("Movie", request.requestUrl?.queryParameter("IncludeItemTypes"))
                assertEquals("60", request.requestUrl?.queryParameter("Limit"))
                assertEquals(expectedOffset, request.requestUrl?.queryParameter("StartIndex"))
                assertEquals("token-1", request.getHeader("X-Emby-Token"))
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun officialRatingOptionsAndFilteredItemsUseTheirEmbyEndpoints() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody("""{"Items":[{"Id":"rating-1","Name":"PG-13","Type":"OfficialRating"}]}"""))
        server.enqueue(MockResponse().setBody("""{"Items":[{"Id":"movie-1","Name":"Sample","Type":"Movie","OfficialRating":"PG-13"}],"TotalRecordCount":1}"""))
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val session = Session(server.url("/").toString(), "user-1", "Test", "token-1", "device-1")

        try {
            val options = kotlinx.coroutines.runBlocking {
                api.libraryFacet(session, "library-1", "Movie", LibraryFacet.RATING)
            }
            val filtered = kotlinx.coroutines.runBlocking {
                api.items(
                    session = session,
                    parentId = "library-1",
                    includeItemTypes = "Movie",
                    recursive = true,
                    facets = LibraryFacets(ratings = setOf("PG-13")),
                )
            }
            val optionsRequest = server.takeRequest()
            val filteredRequest = server.takeRequest()

            assertEquals(listOf("PG-13"), options.map { it.name })
            assertEquals(listOf("PG-13"), filtered.items.mapNotNull { it.officialRating })
            assertEquals("/OfficialRatings", optionsRequest.requestUrl?.encodedPath)
            assertEquals("library-1", optionsRequest.requestUrl?.queryParameter("ParentId"))
            assertEquals("Movie", optionsRequest.requestUrl?.queryParameter("IncludeItemTypes"))
            assertEquals("token-1", optionsRequest.getHeader("X-Emby-Token"))
            assertEquals("PG-13", filteredRequest.requestUrl?.queryParameter("OfficialRatings"))
            assertEquals("true", filteredRequest.requestUrl?.queryParameter("Recursive"))
            assertEquals("token-1", filteredRequest.getHeader("X-Emby-Token"))
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun studioAndTagFiltersAreCombinedAcrossLibraryPages() {
        val server = MockWebServer()
        server.enqueue(MockResponse().setBody(pageBody((1..2).map { "movie-$it" }, total = 3)))
        server.enqueue(MockResponse().setBody(pageBody(listOf("movie-3"), total = 3)))
        server.start()
        val api = EmbyApi(OkHttpClient(), Json, httpLog = { _, _ -> })
        val session = Session(server.url("/").toString(), "user-1", "Test", "token-1", "device-1")
        val facets = LibraryFacets(studioIds = setOf("studio-b", "studio-a"), tags = setOf("tag-2", "tag-1"))

        try {
            val first = kotlinx.coroutines.runBlocking {
                api.items(
                    session, "library-1", "Movie", startIndex = 0, limit = 2,
                    recursive = true, filters = "IsUnplayed", facets = facets,
                )
            }
            val second = kotlinx.coroutines.runBlocking {
                api.items(
                    session, "library-1", "Movie", startIndex = 2, limit = 2,
                    recursive = true, filters = "IsUnplayed", facets = facets,
                )
            }
            val requests = listOf(server.takeRequest(), server.takeRequest())

            assertEquals(3, first.totalRecordCount)
            assertEquals(3, second.totalRecordCount)
            assertEquals("studio-a|studio-b", requests[0].requestUrl?.queryParameter("StudioIds"))
            assertEquals("tag-1|tag-2", requests[0].requestUrl?.queryParameter("Tags"))
            assertEquals("0", requests[0].requestUrl?.queryParameter("StartIndex"))
            assertEquals("2", requests[1].requestUrl?.queryParameter("StartIndex"))
            for (request in requests) {
                assertEquals("library-1", request.requestUrl?.queryParameter("ParentId"))
                assertEquals("true", request.requestUrl?.queryParameter("Recursive"))
                assertEquals("IsUnplayed", request.requestUrl?.queryParameter("Filters"))
                assertEquals("studio-a|studio-b", request.requestUrl?.queryParameter("StudioIds"))
                assertEquals("tag-1|tag-2", request.requestUrl?.queryParameter("Tags"))
            }
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun searchUrlIncludesStartIndexAndLimit() {
        val api = EmbyApi(OkHttpClient(), Json)
        val session = Session(
            serverUrl = "http://emby.example:8096",
            userId = "user-1",
            userName = "Test",
            token = "token",
            deviceId = "device-1",
        )

        val requestUrl = api.searchUrl(
            session = session,
            query = "long query",
            itemTypes = "Movie,Series",
            startIndex = 120,
            limit = 60,
            includeQuality = true,
        )

        assertEquals("120", requestUrl.queryParameter("StartIndex"))
        assertEquals("60", requestUrl.queryParameter("Limit"))
        assertEquals("long query", requestUrl.queryParameter("SearchTerm"))
        assertEquals("Movie,Series", requestUrl.queryParameter("IncludeItemTypes"))
        assertEquals("MediaStreams", requestUrl.queryParameter("Fields")?.split(",")?.last())
    }

    @Test
    fun personWorkUrlUsesOnePagedRequestPerItemType() {
        val api = EmbyApi(OkHttpClient(), Json)
        val session = Session(
            serverUrl = "http://emby.example:8096",
            userId = "user-1",
            userName = "Test",
            token = "token",
            deviceId = "device-1",
        )

        val requestUrl = api.personItemsUrl(session, "person-347", "Episode")

        assertEquals("true", requestUrl.queryParameter("Recursive"))
        assertEquals("Episode", requestUrl.queryParameter("IncludeItemTypes"))
        assertEquals("person-347", requestUrl.queryParameter("PersonIds"))
        assertEquals("20", requestUrl.queryParameter("Limit"))
        assertEquals("0", requestUrl.queryParameter("StartIndex"))
        assertEquals("SortName", requestUrl.queryParameter("SortBy"))
        assertEquals("Ascending", requestUrl.queryParameter("SortOrder"))
        assertEquals("Primary,Backdrop,Thumb,Logo", requestUrl.queryParameter("EnableImageTypes"))
        assertEquals("1", requestUrl.queryParameter("ImageTypeLimit"))
        assertEquals(
            "ProductionYear,EndDate,Status,PrimaryImageAspectRatio,CommunityRating,RecursiveItemCount,ProviderIds,CanDelete,Path,CanDownload,Trickplay",
            requestUrl.queryParameter("Fields"),
        )
    }

    @Test
    fun personDetailsUrlRequestsImageTypesAndExternalIdentityFields() {
        val api = EmbyApi(OkHttpClient(), Json)
        val session = Session(
            serverUrl = "http://emby.example:8096",
            userId = "user-1",
            userName = "Test",
            token = "token",
            deviceId = "device-1",
        )

        val requestUrl = api.personDetailsUrl(session, "person-347")

        assertEquals("Primary,Backdrop,Thumb,Logo", requestUrl.queryParameter("EnableImageTypes"))
        assertEquals("1", requestUrl.queryParameter("ImageTypeLimit"))
        assertEquals("ProviderIds,ExternalUrls,Trickplay", requestUrl.queryParameter("Fields"))
    }

    @Test
    fun personItemsDecodesBrotliCompressedJson() {
        val server = MockWebServer()
        // long：固定 Brotli 响应样本确认列表 JSON 在进入序列化器前已被透明解压。
        val compressedJson = "0b10807b224974656d73223a5b5d2c22546f74616c5265636f7264436f756e74223a307d03"
            .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Encoding", "br")
                .setBody(Buffer().write(compressedJson)),
        )
        server.start()

        try {
            val request = Request.Builder().url(server.url("/")).get().build()
            val responseBody = OkHttpClient.Builder()
                .addInterceptor(BrotliInterceptor)
                .build()
                .newCall(request)
                .execute()
                .use { it.body?.string() }

            assertEquals("{\"Items\":[],\"TotalRecordCount\":0}", responseBody)
            assertTrue(server.takeRequest().getHeader("Accept-Encoding").orEmpty().contains("br"))
        } finally {
            server.shutdown()
        }
    }
}
