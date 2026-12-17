package com.yellowgm.emby.ui.detail

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.EpisodeArtwork
import com.yellowgm.emby.data.MediaPreferences
import kotlinx.coroutines.CancellationException

internal class EpisodeArtworkState {
    var url by mutableStateOf<String?>(null)
    var failed by mutableStateOf(emptySet<String>())
        private set
    val items = mutableMapOf<String, EmbyItem?>()

    fun unavailable(url: String) {
        if (url == this.url) failed += url
    }
}

@Composable
internal fun rememberEpisodeArtwork(
    episode: EmbyItem,
    repository: EmbyRepository,
    media: MediaPreferences,
): EpisodeArtworkState {
    val session by repository.session.collectAsStateWithLifecycle()
    val state = remember(episode.id, session, media.episodeArtwork, media.detailUsePoster, media.imageQuality) {
        EpisodeArtworkState()
    }
    LaunchedEffect(state, state.failed) {
        val ids = when (media.episodeArtwork) {
            EpisodeArtwork.SERIES -> listOf(episode.seriesId, episode.seasonId, episode.id)
            EpisodeArtwork.SEASON -> listOf(episode.seasonId, episode.seriesId, episode.id)
            EpisodeArtwork.EPISODE -> listOf(episode.id, episode.seasonId, episode.seriesId)
        }
        // long：按作品本身的标签找图，避免季或单集自动继承的整剧图抢在其他候选之前。
        state.url = ids.filterNotNull().filter(String::isNotBlank).distinct().firstNotNullOfOrNull { id ->
            val item = if (id == episode.id) episode else if (state.items.containsKey(id)) state.items[id] else {
                val detail = try {
                    repository.item(id)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    null
                }
                state.items[id] = detail
                detail
            }
            item?.let { repository.ownDetailArtwork(it, media.detailUsePoster) }?.takeUnless { it in state.failed }
        }
    }
    return state
}
