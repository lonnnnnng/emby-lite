package com.yellowgm.emby.ui.player

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.yellowgm.emby.data.PlaybackPlan

/** long：轨道面板只负责把播放器状态桥接到音轨、字幕和倍速菜单，业务状态仍由 PlayerStage 持有。 */
@Composable
internal fun PlayerTrackPanelHost(
    modifier: Modifier,
    panel: TrackPanel,
    plan: PlaybackPlan,
    selectedAudio: Int?,
    selectedSubtitle: Int?,
    availableEmbeddedSubtitles: Set<Int>,
    localSubtitleSelected: Boolean,
    audioDelayMs: Int,
    onAudioDelay: (Int) -> Unit,
    speedTenths: Int,
    onAudio: (Int?) -> Unit,
    onSubtitle: (Int?) -> Unit,
    onAddSubtitleFile: () -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onSpeed: (Int) -> Unit,
    onClose: () -> Unit,
) {
    TrackPanelContent(
        modifier = modifier,
        panel = panel,
        plan = plan,
        selectedAudio = selectedAudio,
        selectedSubtitle = selectedSubtitle,
        availableEmbeddedSubtitles = availableEmbeddedSubtitles,
        localSubtitleSelected = localSubtitleSelected,
        audioDelayMs = audioDelayMs,
        onAudioDelay = onAudioDelay,
        speedTenths = speedTenths,
        onAudio = onAudio,
        onSubtitle = onSubtitle,
        onAddSubtitleFile = onAddSubtitleFile,
        onOpenSubtitleSettings = onOpenSubtitleSettings,
        onSpeed = onSpeed,
        onClose = onClose,
    )
}
