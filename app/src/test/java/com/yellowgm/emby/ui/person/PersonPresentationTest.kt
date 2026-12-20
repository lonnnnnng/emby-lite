package com.yellowgm.emby.ui.person

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ExternalUrlInfo
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonPresentationTest {
    @Test
    fun episodeCreditsCollapseIntoTheirSeriesAndKeepMoviesSeparate() {
        val sections = personWorkSections(
            listOf(
                EmbyItem(id = "series-1", name = "剑来", type = "Series", premiereDate = "2024-01-01"),
                EmbyItem(id = "episode-1", name = "第1集", type = "Episode", seriesId = "series-1", seriesName = "剑来"),
                EmbyItem(id = "episode-2", name = "第2集", type = "Episode", seriesId = "series-1", seriesName = "剑来"),
                EmbyItem(
                    id = "episode-3", name = "第1集", type = "Episode", seriesId = "series-2",
                    seriesName = "光阴之外", premiereDate = "2025-01-01",
                ),
                EmbyItem(id = "movie-1", name = "电影", type = "Movie"),
            ),
        )

        assertEquals(listOf("剧", "电影"), sections.map { it.title })
        assertEquals(listOf("series-2", "series-1"), sections.first().items.map { it.id })
        assertEquals(listOf("movie-1"), sections.last().items.map { it.id })
    }

    @Test
    fun birthDetailsUsePersonFieldsAndIgnoreMissingDates() {
        assertEquals(
            "出生：1992/10/02 在 China",
            personBirthLine(EmbyItem(birthDate = "1992-10-02T00:00:00Z", birthPlace = "China")),
        )
        assertNull(personBirthLine(EmbyItem()))
    }

    @Test
    fun birthDateWithUtcOffsetDisplaysTheLocalCalendarDate() {
        assertEquals(
            "出生：1992/10/02 在 China",
            personBirthLine(
                EmbyItem(birthDate = "1992-10-01T16:00:00Z", birthPlace = "China"),
                ZoneId.of("Asia/Shanghai"),
            ),
        )
    }

    @Test
    fun externalLinksUseServerUrlsAndKnownProviderIdsWithoutDuplicates() {
        val links = personExternalLinks(
            externalUrls = listOf(ExternalUrlInfo("IMDb", "https://www.imdb.com/name/nm1")),
            providerIds = mapOf("Imdb" to "nm1", "Tmdb" to "42"),
        )

        assertEquals(listOf("IMDb", "TheMovieDb"), links.map { it.name })
        assertTrue(links.last().url.endsWith("/person/42"))
    }
}
