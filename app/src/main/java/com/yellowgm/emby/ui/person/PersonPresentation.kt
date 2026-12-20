package com.yellowgm.emby.ui.person

import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.ExternalUrlInfo
import com.yellowgm.emby.data.UserItemData
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.net.URLEncoder
import java.util.Locale

internal data class PersonWorkSection(val title: String, val items: List<EmbyItem>)

internal data class PersonExternalLink(val name: String, val url: String)

internal fun personWorkSections(items: List<EmbyItem>): List<PersonWorkSection> {
    val movies = items.filter { it.type == "Movie" }.distinctBy { it.id }
    val series = linkedMapOf<String, EmbyItem>()
    items.filter { it.type == "Series" }.forEach { item ->
        if (item.id !in series) series[item.id] = item
    }

    // long：人物出演信息常只挂在单集上，详情页按整剧归并，避免同一剧集在横排里重复出现。
    val episodeGroups = items.filter { it.type == "Episode" }.groupBy { episode ->
        episode.seriesId?.takeIf(String::isNotBlank) ?: "episode:${episode.id}"
    }
    episodeGroups.forEach { (_, episodes) ->
        val first = episodes.first()
        val parentId = first.seriesId?.takeIf(String::isNotBlank)
        val id = parentId ?: first.id
        val title = first.seriesName?.takeIf(String::isNotBlank) ?: first.name
        if (id.isNotBlank() && title.isNotBlank()) {
            val unplayedCount = episodes.sumOf { it.userData?.unplayedItemCount ?: 0 }
            val posterTag = first.seriesPrimaryImageTag ?: first.primaryImageTag
            if (id !in series) {
                series[id] = EmbyItem(
                    id = id,
                    name = title,
                    type = if (parentId == null) "Episode" else "Series",
                    imageTags = posterTag?.let { mapOf("Primary" to it) }.orEmpty(),
                    userData = UserItemData(unplayedItemCount = unplayedCount),
                    premiereDate = episodes.maxOfOrNull { it.premiereDate.orEmpty() },
                )
            }
        }
    }

    return buildList {
        if (series.isNotEmpty()) {
            add(PersonWorkSection("剧", series.values.sortedByDescending { it.premiereDate.orEmpty() }))
        }
        if (movies.isNotEmpty()) {
            add(PersonWorkSection("电影", movies))
        }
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
