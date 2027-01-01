package com.yellowgm.emby.ui.player

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yellowgm.emby.data.DecoderPreference
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.isPgs
import com.yellowgm.emby.ui.theme.AppTextStyles

private enum class MoreSubmenu(val title: String) {
    DECODER("解码模式"), BITRATE("码率"), TIMER("定时关闭"), SCALING("画面比例"), EXTERNAL_PLAYER("外部播放器")
}

private val scales = listOf("适应", "裁剪", "拉伸")
private val bitrates = listOf(0, 120, 80, 60, 40, 20, 15, 10, 8, 6, 4, 3, 2, 1)
private fun bitrateLabel(value: Int) = if (value == 0) "原画" else "$value Mbps"

@Composable
internal fun PlayerMorePanel(
    modifier: Modifier,
    decoder: DecoderPreference,
    bitrate: Int?,
    audioOnly: Boolean,
    hasAudio: Boolean,
    timerMinutes: Int,
    timerRemainingMinutes: Int,
    statsVisible: Boolean,
    chapterCount: Int,
    showChapters: Boolean,
    scaling: Int,
    externalPlayers: List<ExternalPlayer.Candidate>,
    onDecoder: (DecoderPreference) -> Unit,
    onBitrate: (Int) -> Unit,
    onRotate: () -> Unit,
    onAudioOnly: () -> Unit,
    onTimerSelected: (Int) -> Unit,
    onScalingSelected: (Int) -> Unit,
    onSkipSettings: () -> Unit,
    onToggleStats: () -> Unit,
    onOpenChapters: () -> Unit,
    onOpenExternalPlayer: (ExternalPlayer.Candidate) -> Unit,
    onOpenSubtitleSettings: () -> Unit,
) {
    var submenu by remember { mutableStateOf<MoreSubmenu?>(null) }
    BackHandler(submenu != null) { submenu = null }
    PlayerMenu(modifier, submenu) {
        submenu?.let { MenuBack(it.title) { submenu = null } }
        when (submenu) {
            null -> {
                MenuAction("解码模式", { MenuGlyph(MenuIcon.DECODER, it) }, decoder.title, next = true) {
                    submenu = MoreSubmenu.DECODER
                }
                if (bitrate != null) MenuAction("码率", { MenuGlyph(MenuIcon.BITRATE, it) }, bitrateLabel(bitrate), next = true) {
                    submenu = MoreSubmenu.BITRATE
                }
                MenuAction("旋转屏幕", { MenuGlyph(MenuIcon.ROTATE, it) }, onClick = onRotate)
                MenuAction("画面比例", { AspectGlyph(Modifier.size(18.dp), it) }, scales.getOrElse(scaling) { scales.first() },
                    next = true) { submenu = MoreSubmenu.SCALING }
                MenuAction("跳过片头/片尾", { SkipGlyph(Modifier.size(18.dp), it) }, onClick = onSkipSettings)
                MenuAction(if (audioOnly) "恢复视频播放" else "仅音频播放", { MenuGlyph(MenuIcon.AUDIO, it) },
                    enabled = hasAudio || audioOnly, onClick = onAudioOnly)
                MenuAction("定时关闭", { TimerGlyph(Modifier.size(20.dp), it) },
                    if (timerMinutes > 0) "剩余约 ${timerRemainingMinutes.coerceAtLeast(1)} 分钟" else null,
                    next = true) { submenu = MoreSubmenu.TIMER }
                MenuAction("统计信息", { StatsGlyph(Modifier.size(17.dp), it) }, active = statsVisible, onClick = onToggleStats)
                MenuDivider()
                if (showChapters) MenuAction("章节列表", { ChapterGlyph(Modifier.size(18.dp), it) },
                    subtitle = if (chapterCount > 0) "$chapterCount 个章节" else "暂无章节",
                    enabled = chapterCount > 0, onClick = onOpenChapters)
                MenuAction("字幕设置", { SubtitleGlyph(Modifier.size(18.dp), it) }, onClick = onOpenSubtitleSettings)
                if (externalPlayers.isNotEmpty()) MenuAction("外部播放器", { ExternalPlayerGlyph(Modifier.size(18.dp), it) },
                    next = externalPlayers.size > 1) {
                    if (externalPlayers.size == 1) onOpenExternalPlayer(externalPlayers.first())
                    else submenu = MoreSubmenu.EXTERNAL_PLAYER
                }
            }
            MoreSubmenu.DECODER -> DecoderPreference.entries.forEach {
                MenuChoice(it.title, decoder == it) { onDecoder(it) }
            }
            MoreSubmenu.BITRATE -> (bitrates + listOfNotNull(bitrate)).distinct().forEach {
                MenuChoice(bitrateLabel(it), bitrate == it) { onBitrate(it) }
            }
            MoreSubmenu.TIMER -> listOf(0, 10, 15, 20, 30, 45, 60, 90, 120, 180).forEach { minutes ->
                MenuChoice(if (minutes == 0) "关闭" else "$minutes 分钟", timerMinutes == minutes) {
                    onTimerSelected(minutes)
                }
            }
            MoreSubmenu.SCALING -> scales.forEachIndexed { index, label ->
                MenuChoice(label, scaling == index) { onScalingSelected(index) }
            }
            MoreSubmenu.EXTERNAL_PLAYER -> externalPlayers.forEach { candidate ->
                MenuChoice(candidate.label, false) { onOpenExternalPlayer(candidate) }
            }
        }
    }
}

internal enum class TrackPanel(val drawer: Boolean = false) {
    NONE, AUDIO, SUBTITLE, SPEED, DANMU, PLAYLIST(true), SUBTITLE_SETTINGS(true), SKIP_SETTINGS(true)
}

internal fun TrackOption.menuLabel(): String {
    val default = isDefault && !label.contains("默认") && !label.contains("default", ignoreCase = true)
    return if (default) "$label (默认)" else label
}

internal fun List<TrackOption>.menuLabels(): Map<Int, String> {
    // long：常见单轨无需暴露 Emby 内部索引，只有同名轨道才追加索引，便于用户区分重复音轨或字幕。
    val labels = associate { track ->
        track.index to track.label.replace(Regex(""" \[\d+]$"""), "")
    }
    val duplicateCounts = labels.values.groupingBy { it }.eachCount()
    return associate { track ->
        val base = labels.getValue(track.index)
        val label = track.copy(label = base).menuLabel()
        track.index to if ((duplicateCounts[base] ?: 0) > 1) "$label [${track.index}]" else label
    }
}

@Composable
internal fun TrackPanelContent(
    modifier: Modifier,
    panel: TrackPanel,
    plan: PlaybackPlan,
    selectedAudio: Int?,
    selectedSubtitle: Int?,
    availableEmbeddedSubtitles: Set<Int>,
    localSubtitleSelected: Boolean,
    audioDelayMs: Int,
    speedTenths: Int,
    onAudio: (Int?) -> Unit,
    onAudioDelay: (Int) -> Unit,
    onSubtitle: (Int?) -> Unit,
    onAddSubtitleFile: () -> Unit,
    onOpenSubtitleSettings: () -> Unit,
    onSpeed: (Int) -> Unit,
    onClose: () -> Unit,
) {
    var secondary by remember(panel) { mutableStateOf(false) }
    val audioLabels = remember(plan.audioTracks) { plan.audioTracks.menuLabels() }
    val subtitleLabels = remember(plan.subtitleTracks) { plan.subtitleTracks.menuLabels() }
    BackHandler(secondary) { secondary = false }
    PlayerMenu(modifier, panel to secondary, width = if (panel == TrackPanel.AUDIO) 210.dp else 192.dp) {
        when (panel) {
            TrackPanel.AUDIO -> if (secondary) {
                MenuBack("音画同步") { secondary = false }
                SyncControls("音画同步", audioDelayMs, onAudioDelay)
                MenuDivider()
                Text("重置", modifier = Modifier.fillMaxWidth()
                    .clickable(enabled = audioDelayMs != 0, role = Role.Button) { onAudioDelay(0) }
                    .padding(vertical = 10.dp), color = if (audioDelayMs == 0) Color.White.copy(.38f) else Color.White,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = AppTextStyles.controlLabel)
            } else {
                TrackMenuChoice("关闭", selectedAudio == null) { onAudio(null) }
                plan.audioTracks.forEach { track ->
                    TrackMenuChoice(audioLabels[track.index] ?: track.menuLabel(), selectedAudio == track.index) { onAudio(track.index) }
                }
                MenuDivider()
                MenuAction("音画同步", { MenuGlyph(MenuIcon.CLOCK, it) }, next = true) { secondary = true }
            }
            TrackPanel.SUBTITLE -> if (secondary) {
                MenuBack("添加字幕") { secondary = false }
                MenuAction("本地导入", { MenuGlyph(MenuIcon.FILE, it) }, onClick = onAddSubtitleFile)
            } else {
                TrackMenuChoice("关闭", selectedSubtitle == null && !localSubtitleSelected) { onSubtitle(null) }
                if (localSubtitleSelected) TrackMenuChoice("本地字幕文件", true, onClick = onClose)
                plan.subtitleTracks.forEach { track ->
                    val supported = track.index in plan.subtitleUrls || track.index in availableEmbeddedSubtitles
                    val label = when {
                        supported -> subtitleLabels[track.index] ?: track.menuLabel()
                        track.isPgs -> "${track.label}（需 MKV 直连且可解码）"
                        else -> "${track.label}（暂不支持）"
                    }
                    TrackMenuChoice(label, track.index == selectedSubtitle, supported) { onSubtitle(track.index) }
                }
                MenuDivider()
                MenuAction("添加字幕", { Icon(Icons.Filled.Add, null, Modifier.size(18.dp), tint = it) }, next = true) {
                    secondary = true
                }
                MenuAction("字幕设置", { Icon(Icons.Outlined.Settings, null, Modifier.size(18.dp), tint = it) },
                    onClick = onOpenSubtitleSettings)
            }
            TrackPanel.DANMU -> Text("当前播放器暂不支持弹幕播放", Modifier.padding(12.dp),
                color = PlayerHudColors.secondary, style = AppTextStyles.controlLabel)
            TrackPanel.SPEED -> {
                MenuBack("播放速度", onClose)
                listOf(5, 8, 10, 13, 15, 20).forEach { tenths ->
                    MenuChoice(formatSpeed(tenths), speedTenths == tenths) { onSpeed(tenths) }
                }
            }
            else -> Unit
        }
    }
}

@Composable
internal fun SyncControls(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(Modifier.padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        @Composable fun step(delta: Int) {
            val next = value + delta
            val enabled = next in -3000..3000
            Box(Modifier.size(40.dp).clip(CircleShape)
                .clickable(enabled = enabled, role = Role.Button) { onChange(next) }
                .semantics { contentDescription = label + if (delta > 0) "增加 100 毫秒" else "减少 100 毫秒" },
                contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp).background(Color.White.copy(.07f), CircleShape), contentAlignment = Alignment.Center) {
                    Text(if (delta < 0) "−" else "+", color = Color.White.copy(if (enabled) .85f else .3f), fontSize = 20.sp)
                }
            }
        }
        step(-100)
        Text((if (value > 0) "+" else "") + "$value ms", Modifier.weight(1f),
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, color = Color.White, style = AppTextStyles.controlLabel)
        step(100)
    }
}
