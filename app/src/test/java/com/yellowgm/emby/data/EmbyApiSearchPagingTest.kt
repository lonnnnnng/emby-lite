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
