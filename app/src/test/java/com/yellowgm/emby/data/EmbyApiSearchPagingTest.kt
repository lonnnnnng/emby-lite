package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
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
}
