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
        assertEquals(LibraryFacets(), oldLibraryView.facets)
    }
}
