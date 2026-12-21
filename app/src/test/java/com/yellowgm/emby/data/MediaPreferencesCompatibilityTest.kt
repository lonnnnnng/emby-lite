package com.yellowgm.emby.data

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Test

class MediaPreferencesCompatibilityTest {
    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun olderSettingsUseTheDefaultCacheExpiryAndEmptyNewFacets() {
        val restored = json.decodeFromString<MediaPreferences>("{}")
        val oldLibraryView = json.decodeFromString<LibraryViewPreference>(
            """{"sortBy":null,"sortOrder":"Ascending","filter":null}""",
        )

        assertEquals(7, restored.imageCacheTtlDays)
        assertEquals(true, restored.dataCacheEnabled)
        assertEquals(7, restored.dataCacheTtlDays)
        assertEquals(LibraryFacets(), oldLibraryView.facets)
    }

    @Test
    fun mediaCacheExpiryChoicesMatchTheHillsSettingsPage() {
        assertEquals(listOf(1, 7, 30, 0), mediaCacheTtlOptions.map { it.first })
    }
}
