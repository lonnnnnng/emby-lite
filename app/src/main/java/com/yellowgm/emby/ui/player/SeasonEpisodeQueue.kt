package com.yellowgm.emby.ui.player

import com.yellowgm.emby.data.EmbyException
import com.yellowgm.emby.data.EmbyItem
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal class SeasonEpisodeQueue(
    private val loadSeasons: suspend () -> List<EmbyItem>,
    private val loadEpisodes: suspend (seasonId: String?) -> List<EmbyItem>,
) {
    data class Snapshot(val episodes: List<EmbyItem>, val canGoBack: Boolean, val canGoForward: Boolean)

    private val requests = Mutex()
    private var seasons: List<EmbyItem>? = null
    private val bySeason = mutableMapOf<String, List<EmbyItem>>()
    private var fullQueue: List<EmbyItem>? = null

    suspend fun snapshot(current: EmbyItem): Snapshot = requests.withLock {
        val position = locate(current)
        Snapshot(position.episodes,
            position.index > 0 || position.seasonIndex > 0,
            position.index >= 0 && (position.index < position.episodes.lastIndex || position.seasonIndex in 0 until position.seasons.lastIndex),
        )
    }

    suspend fun adjacent(current: EmbyItem, forward: Boolean): EmbyItem? = requests.withLock {
        val position = locate(current)
        if (position.index < 0) return@withLock null
        val step = if (forward) 1 else -1
        position.episodes.getOrNull(position.index + step)?.let { return@withLock it }
        if (position.seasonIndex < 0) return@withLock null
        var index = position.seasonIndex + step
        // long：自然结束、手动切集和预加载共用缓存，只有越过当前季后才取相邻季。空季可以继续查，错误保留给调用方重试。
        while (index in position.seasons.indices) {
            val episodes = episodesFor(position.seasons[index].id)
            (if (forward) episodes.firstOrNull() else episodes.lastOrNull())?.let { return@withLock it }
            index += step
        }
        null
    }

    suspend fun loadPlaylist(): List<EmbyItem> = requests.withLock { loadFullQueue() }

    private data class Position(val episodes: List<EmbyItem>, val index: Int, val seasons: List<EmbyItem>, val seasonIndex: Int)

    private suspend fun locate(current: EmbyItem): Position {
        if (fullQueue == null) {
            val directory = seasons ?: (try {
                loadSeasons().filter { it.id.isNotBlank() }.distinctBy { it.id }
                    .sortedBy { it.indexNumber ?: Int.MAX_VALUE }
            } catch (error: EmbyException) {
                if (error.code !in setOf(400, 404, 405, 501)) throw error
                emptyList()
            }).also { seasons = it }
            val season = directory.firstOrNull { it.id == current.seasonId || it.id == current.parentId }
                ?: current.parentIndexNumber?.let { number -> directory.singleOrNull { it.indexNumber == number } }
            if (season != null) {
                val episodes = episodesFor(season.id)
                val index = episodes.indexOfFirst { it.id == current.id }
                if (index >= 0) return Position(episodes, index, directory, directory.indexOf(season))
            }
        }
        // long：旧服务或合集结构无法把当前集映射到季目录时，沿用原整剧队列，避免误跳到其他剧集。
        val episodes = loadFullQueue()
        return Position(episodes, episodes.indexOfFirst { it.id == current.id }, emptyList(), -1)
    }

    private suspend fun episodesFor(seasonId: String): List<EmbyItem> = bySeason[seasonId]
        ?: sortedEpisodes(loadEpisodes(seasonId)).also { bySeason[seasonId] = it }

    private suspend fun loadFullQueue(): List<EmbyItem> = fullQueue
        ?: sortedEpisodes(loadEpisodes(null)).also { fullQueue = it }

    private fun sortedEpisodes(items: List<EmbyItem>): List<EmbyItem> {
        val episodes = items.filter { it.type == "Episode" && it.id.isNotBlank() }
        .distinctBy { it.id }
        // long：没有季号时保留 Emby 的全剧顺序，按集号排序会把多季相同集号交错在一起。
        return if (episodes.all { it.parentIndexNumber == null }) episodes
        else episodes.sortedWith(compareBy<EmbyItem> { it.parentIndexNumber ?: Int.MAX_VALUE }
            .thenBy { it.indexNumber ?: Int.MAX_VALUE })
    }
}
