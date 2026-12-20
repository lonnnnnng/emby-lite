package com.yellowgm.emby.ui.person

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ExternalUrlInfo
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.net.URLEncoder
import java.util.Locale

internal data class PersonWorkSection(val title: String, val items: List<EmbyItem>)

internal data class PersonExternalLink(val name: String, val url: String)

internal fun personWorkSections(
    movies: List<EmbyItem>,
    series: List<EmbyItem>,
    episodes: List<EmbyItem>,
): List<PersonWorkSection> {
    // long：分类型接口明确区分剧集条目和单集出演记录，保留各自区块才能与服务器结果及点击目标一致。
    return buildList {
        movies.distinctBy { it.id }.takeIf { it.isNotEmpty() }
            ?.let { add(PersonWorkSection("电影", it)) }
        series.distinctBy { it.id }.takeIf { it.isNotEmpty() }
            ?.let { add(PersonWorkSection("剧", it)) }
        episodes.distinctBy { it.id }.takeIf { it.isNotEmpty() }
            ?.let { add(PersonWorkSection("集", it)) }
    }
}

internal fun personBirthLine(person: EmbyItem, zoneId: ZoneId = ZoneId.systemDefault()): String? {
    val rawDate = person.birthDate ?: person.premiereDate
    val date = rawDate?.let { value ->
        val localDate = runCatching { OffsetDateTime.parse(value).atZoneSameInstant(zoneId).toLocalDate() }
            .getOrNull() ?: runCatching { LocalDate.parse(value.take(10)) }.getOrNull()
        localDate?.format(DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.ROOT))
    }
    val place = person.birthPlace?.takeIf(String::isNotBlank)
        ?: person.productionLocations.firstOrNull()?.takeIf(String::isNotBlank)
    val detail = listOfNotNull(date, place).joinToString(" 在 ")
    return detail.takeIf(String::isNotBlank)?.let { "出生：$it" }
}

internal fun personExternalLinks(
    externalUrls: List<ExternalUrlInfo>,
    providerIds: Map<String, String>,
): List<PersonExternalLink> {
    val links = externalUrls.mapNotNull { link ->
        val name = link.name?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val url = link.url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            ?: return@mapNotNull null
        PersonExternalLink(name, url)
    }.toMutableList()
    providerIds.forEach { (provider, value) ->
        if (value.isBlank()) return@forEach
        val encoded = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
        val link = when (provider.lowercase(Locale.ROOT)) {
            "imdb" -> PersonExternalLink("IMDb", "https://www.imdb.com/name/$encoded")
            "tmdb", "themoviedb" -> PersonExternalLink("TheMovieDb", "https://www.themoviedb.org/person/$encoded")
            else -> null
        }
        if (link != null) links += link
    }
    return links.distinctBy { it.url }
}
