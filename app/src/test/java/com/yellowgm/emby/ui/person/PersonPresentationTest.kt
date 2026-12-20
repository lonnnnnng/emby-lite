package com.yellowgm.emby.ui.person

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ExternalUrlInfo
import com.yellowgm.emby.ui.Routes
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonPresentationTest {
    @Test
    fun personNavigationCarriesImageTagForConcurrentAvatarLoading() {
        assertEquals("person/347?name=%E6%BC%94%E5%91%98&imageTag=tag%26one", Routes.person("347", "演员", "tag&one"))
    }

    @Test
    fun personWorksKeepMovieSeriesAndEpisodeSectionsSeparate() {
        val sections = personWorkSections(
            movies = listOf(EmbyItem(id = "movie-1", name = "电影", type = "Movie")),
            series = listOf(EmbyItem(id = "series-1", name = "剑来", type = "Series")),
            episodes = listOf(
                EmbyItem(id = "episode-1", name = "第1集", type = "Episode", seriesId = "series-1", seriesName = "剑来"),
                EmbyItem(id = "episode-2", name = "第2集", type = "Episode", seriesId = "series-1", seriesName = "剑来"),
            ),
        )

        assertEquals(listOf("电影", "剧", "集"), sections.map { it.title })
        assertEquals(listOf("series-1"), sections[1].items.map { it.id })
        assertEquals(listOf("episode-1", "episode-2"), sections[2].items.map { it.id })
    }

    @Test
    fun personWorksHideEmptyTypeSectionsAndDeduplicateIds() {
        val sections = personWorkSections(
            movies = emptyList(),
            series = listOf(
                EmbyItem(id = "series-1", name = "剧集", type = "Series"),
                EmbyItem(id = "series-1", name = "重复剧集", type = "Series"),
            ),
            episodes = emptyList(),
        )

        assertEquals(listOf("剧"), sections.map { it.title })
        assertEquals(listOf("series-1"), sections.single().items.map { it.id })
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
