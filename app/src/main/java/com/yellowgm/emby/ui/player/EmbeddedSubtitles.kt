package com.yellowgm.emby.ui.player

import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.TrackGroup
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.isEmbeddedPgs
import com.yellowgm.emby.data.isPgs
import com.yellowgm.emby.data.languageMatch

@androidx.annotation.OptIn(UnstableApi::class)
internal data class PlayerTextTrack(val group: TrackGroup, val index: Int) {
    val format: Format get() = group.getFormat(index)
    // long：Media3 通常先解出位图 cues，再把原始 PGS MIME 放进 codecs 字段。
    val isPgs: Boolean get() = format.sampleMimeType == MimeTypes.APPLICATION_PGS || format.codecs == MimeTypes.APPLICATION_PGS
    val isAttached: Boolean get() = format.id?.contains("emby-") == true
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun Tracks.supportedTextTracks(): List<PlayerTextTrack> = groups
    .filter { it.type == C.TRACK_TYPE_TEXT }
    .flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map { PlayerTextTrack(group.mediaTrackGroup, it) }
    }

@androidx.annotation.OptIn(UnstableApi::class)
internal fun embeddedPgsTracks(plan: PlaybackPlan, playerTracks: List<PlayerTextTrack>): Map<Int, PlayerTextTrack> {
    val expected = plan.subtitleTracks.filter { it.isEmbeddedPgs(plan.container, plan.transcode, plan.isHls) }
        .sortedBy(TrackOption::index).toMutableList()
    val actual = playerTracks.filter(PlayerTextTrack::isPgs).toMutableList()
    val result = mutableMapOf<Int, PlayerTextTrack>()

    fun pairUnique(matches: (TrackOption, PlayerTextTrack) -> Boolean) {
        for (track in expected.toList()) {
            val candidate = actual.singleOrNull { matches(track, it) } ?: continue
            if (expected.count { matches(it, candidate) } != 1) continue
            result[track.index] = candidate
            expected.remove(track)
            actual.remove(candidate)
        }
    }
    pairUnique { track, candidate ->
        !track.title.isNullOrBlank() && track.title.trim().equals(candidate.format.label?.trim(), ignoreCase = true)
    }
    pairUnique { track, candidate -> languageMatch(track.language.orEmpty(), candidate.format.language) > 0 }

    // long：Emby Index 与 Matroska TrackNumber 无法直接比较。只在同编码剩余数量一致、语言无冲突时补按顺序配对。
    if (expected.size == actual.size) {
        val ordered = actual.sortedBy { it.format.id?.toIntOrNull() ?: Int.MAX_VALUE }
        val pairs = expected.zip(ordered)
        if (pairs.all { (track, candidate) ->
            val actualLanguage = candidate.format.language
            track.language.isNullOrBlank() || track.language.equals("und", true) ||
                actualLanguage.isNullOrBlank() || actualLanguage.equals("und", true) ||
                languageMatch(track.language, actualLanguage) > 0
        }) {
            pairs.forEach { (track, candidate) -> result[track.index] = candidate }
        }
    }
    return result
}

@androidx.annotation.OptIn(UnstableApi::class)
internal fun embeddedTextTrack(plan: PlaybackPlan, tracks: List<PlayerTextTrack>, subtitleIndex: Int): PlayerTextTrack? {
    if (plan.transcode || plan.isHls) return null
    val metadata = plan.subtitleTracks.filter { !it.isExternal &&
        (it.index in plan.subtitleUrls || plan.isOffline && it.isText && !it.isPgs)
    }
    val position = metadata.indexOfFirst { it.index == subtitleIndex }
    val selected = metadata.getOrNull(position) ?: return null
    // long：图形轨和外挂文件可能夹在文本中间，不能拿混合列表的索引做文本选轨。
    val embedded = tracks.filterNot { it.isAttached || it.isPgs || it.format.codecs == MimeTypes.APPLICATION_VOBSUB ||
        it.format.sampleMimeType == MimeTypes.APPLICATION_VOBSUB }
    val atPosition = embedded.getOrNull(position)
    val matching = embedded.filter { languageMatch(selected.language.orEmpty(), it.format.language) > 0 }
    return atPosition?.takeIf { it in matching } ?: matching.singleOrNull()
        ?: atPosition?.takeIf { metadata.size == embedded.size }
}
