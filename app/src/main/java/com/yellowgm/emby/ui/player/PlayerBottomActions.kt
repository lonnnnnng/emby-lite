package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.PlayerControlPreferences

/** long：底栏播放和轨道入口独立组合，控件安全区随同一播放器实例注册给背景手势。 */
@Composable
internal fun PlayerBottomActions(
    isSeries: Boolean,
    hasPlaylist: Boolean,
    canPlayPreviousEpisode: Boolean,
    canPlayNextEpisode: Boolean,
    canSeek: Boolean,
    playing: Boolean,
    buffering: Boolean,
    playbackEnded: Boolean,
    playWhenReady: Boolean,
    controls: PlayerControlPreferences,
    trackPanel: TrackPanel,
    hasAudio: Boolean,
    subtitleEnabled: Boolean,
    gestureSafety: PlayerGestureSafety,
    onStepSeek: (Boolean) -> Unit,
    onMoveEpisode: (Boolean) -> Unit,
    onPlayPause: () -> Unit,
    onTogglePanel: (TrackPanel) -> Unit,
    onOpenPlaylist: () -> Unit,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        // long：窄屏缩减单个按钮宽度，播放和轨道入口共用同一高度，左右操作组仍然贴边。
        val actionCount = if (hasPlaylist) 7 else 6
        val buttonWidth = minOf(PlayerHudButtonHeight, (maxWidth - 8.dp) / actionCount)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier.background(PlayerHudColors.buttonSurface, CircleShape)
                    .then(gestureSafety.control()),
            ) {
                if (!isSeries) {
                    PlayerHudButton(
                        "后退${controls.rewindSeconds}秒", enabled = canSeek, width = buttonWidth,
                        onClick = { onStepSeek(true) },
                    ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = true, seconds = controls.rewindSeconds) }
                } else {
                    PlayerHudButton(
                        "上一集", enabled = canPlayPreviousEpisode, width = buttonWidth,
                        onClick = { onMoveEpisode(false) },
                    ) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = true) }
                }
                val pauseAction = !playbackEnded && (playing || (buffering && playWhenReady))
                PlayerHudButton(
                    description = if (pauseAction) "暂停" else "播放",
                    width = buttonWidth,
                    onClick = onPlayPause,
                ) { tint ->
                    if (pauseAction) PauseGlyph(Modifier.size(16.dp), tint)
                    else PlayGlyph(Modifier.size(16.dp), tint)
                }
                if (!isSeries) {
                    PlayerHudButton(
                        "快进${controls.forwardSeconds}秒", enabled = canSeek, width = buttonWidth,
                        onClick = { onStepSeek(false) },
                    ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = false, seconds = controls.forwardSeconds) }
                } else {
                    PlayerHudButton(
                        "下一集", enabled = canPlayNextEpisode, width = buttonWidth,
                        onClick = { onMoveEpisode(true) },
                    ) { tint -> EpisodeNavigationGlyph(Modifier.size(18.dp), tint, backward = false) }
                }
            }
            Spacer(Modifier.weight(1f))
            Row(
                Modifier.background(PlayerHudColors.buttonSurface, CircleShape)
                    .then(gestureSafety.control()),
            ) {
                PlayerHudButton(
                    "弹幕", active = trackPanel == TrackPanel.DANMU, width = buttonWidth,
                    onClick = { onTogglePanel(TrackPanel.DANMU) },
                ) { tint -> DanmuGlyph(Modifier.size(18.dp), tint) }
                PlayerHudButton(
                    "音轨", active = trackPanel == TrackPanel.AUDIO, width = buttonWidth,
                    enabled = hasAudio,
                    onClick = { onTogglePanel(TrackPanel.AUDIO) },
                ) { tint -> AudioTrackGlyph(Modifier.size(18.dp), tint) }
                PlayerHudButton(
                    description = if (subtitleEnabled) "字幕，当前开启" else "字幕，当前关闭",
                    active = trackPanel == TrackPanel.SUBTITLE,
                    width = buttonWidth,
                    onClick = { onTogglePanel(TrackPanel.SUBTITLE) },
                ) { tint -> SubtitleGlyph(Modifier.size(18.dp), tint) }
                if (hasPlaylist) {
                    PlayerHudButton(
                        "播放列表", active = trackPanel == TrackPanel.PLAYLIST,
                        width = buttonWidth, onClick = onOpenPlaylist,
                    ) { tint -> PlaylistGlyph(Modifier.size(19.dp), tint) }
                }
            }
        }
    }
}
