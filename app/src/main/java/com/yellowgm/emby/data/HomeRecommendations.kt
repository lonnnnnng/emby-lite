package com.yellowgm.emby.data

import java.time.LocalDate
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val CAROUSEL_MIN_RATING = 7

internal fun selectHomeRecommendations(items: List<EmbyItem>, source: HomeCarouselSource): List<EmbyItem> {
    val random = source == HomeCarouselSource.RANDOM_UNWATCHED
    val topRated = source == HomeCarouselSource.TOP_RATED_UNWATCHED
    val candidates = items.filter { item ->
        val supportedType = item.type == "Series" || (item.type == "Movie" && source != HomeCarouselSource.RECENT_SERIES)
        item.id.isNotBlank() && supportedType &&
            (!(random || topRated) || item.userData?.played != true) &&
            (!topRated || (item.communityRating ?: 0.0) >= CAROUSEL_MIN_RATING)
    }.mapNotNull { item ->
        val hasBackdrop = !item.backdropImageTags.firstOrNull().isNullOrBlank() ||
            (!item.parentBackdropItemId.isNullOrBlank() && !item.parentBackdropImageTags.firstOrNull().isNullOrBlank())
        val hasPoster = !item.primaryImageTag.isNullOrBlank()
        if (!hasBackdrop && !hasPoster) return@mapNotNull null
        item to (hasBackdrop || !item.imageTags["Logo"].isNullOrBlank())
    }
    // long：随机模式图像优先，入库时间、剧集更新或评分来源按服务器返回的排序显示。
    val ordered = if (random) candidates.sortedByDescending { it.second } else candidates
    return ordered.map { it.first }.distinctBy { it.id }.take(5)
}

internal class DailyRecommendationCache {
    private data class Source(val url: String, val userId: String)
    private data class Entry(val date: LocalDate, val items: List<EmbyItem>)

    private val mutex = Mutex()
    private val entries = mutableMapOf<Source, Entry>()

    suspend fun load(
        session: Session,
        date: LocalDate = LocalDate.now(),
        fetch: suspend () -> List<EmbyItem>,
    ): List<EmbyItem> {
        val source = Source(session.serverUrl, session.userId)
        mutex.withLock {
            entries.values.removeAll { it.date.isBefore(date) }
            entries[source]?.takeIf { it.date == date }?.let { return it.items }
        }
        val selected = selectHomeRecommendations(fetch(), HomeCarouselSource.RANDOM_UNWATCHED)
        // long：缓存成功的空池和非空池，日内刷新保持顺序，请求失败仍可立即重试。
        return mutex.withLock {
            val cached = entries[source]
            if (cached?.date == date) return@withLock cached.items
            if (cached == null || cached.date.isBefore(date)) entries[source] = Entry(date, selected)
            selected
        }
    }

    suspend fun invalidatePlayed(session: Session, itemId: String) {
        mutex.withLock {
            val source = Source(session.serverUrl, session.userId)
            if (entries[source]?.items?.any { it.id == itemId } == true) entries.remove(source)
        }
    }

    suspend fun clear() {
        mutex.withLock { entries.clear() }
    }
}
