@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ColorInfo
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.data.ChapterMarker
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.ui.common.formatClock

internal val PlayerHudButtonHeight = 42.dp
internal val PlayerHudHorizontalMargin = 10.dp

internal object PlayerHudColors {
    val buttonSurface = Color(0x9E171F28)
    val panel = Color(0xFF1E2228)
    val selected = Color(0xFF35393E)
    val primary = Color(0xFFF5F7FA)
    val secondary = Color(0xFFBCC1C8)
}

/** Live playback statistics pulled from the decoder's active tracks. */
data class PlaybackStats(
    val width: Int? = null,
    val height: Int? = null,
    val videoCodec: String? = null,
    val frameRate: Float? = null,
    val videoBitrate: Int? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val audioBitrate: Int? = null,
    val colorSpace: String? = null,
    val hdr: String? = null,
    val container: String? = null,
    val dynamicRange: String? = null,
)

fun buildStats(planContainer: String?, video: Format?, audio: Format?): PlaybackStats {
    val color = video?.colorInfo
    val hdr = when {
        color == null -> null
        color.colorTransfer == C.COLOR_TRANSFER_ST2084 -> "HDR10"
        color.colorTransfer == C.COLOR_TRANSFER_HLG -> "HLG"
        ColorInfo.isTransferHdr(color) -> "HDR"
        else -> "SDR"
    }
    val colorSpace = color?.let { info ->
        val primaries = when (info.colorSpace) {
            C.COLOR_SPACE_BT2020 -> "BT.2020"
            C.COLOR_SPACE_BT709 -> "BT.709"
            else -> null
        }
        primaries
    }
    return PlaybackStats(
        width = video?.width?.takeIf { it > 0 },
        height = video?.height?.takeIf { it > 0 },
        videoCodec = video?.codecs?.uppercase() ?: video?.sampleMimeType,
        frameRate = video?.frameRate?.takeIf { it > 0f },
        videoBitrate = video?.bitrate?.takeIf { it > 0 },
        audioCodec = audio?.codecs?.uppercase() ?: audio?.sampleMimeType,
        audioChannels = audio?.channelCount?.takeIf { it > 0 },
        audioBitrate = audio?.bitrate?.takeIf { it > 0 },
        colorSpace = colorSpace,
        hdr = hdr,
        container = planContainer?.uppercase(),
        dynamicRange = video?.colorInfo?.takeIf { ColorInfo.isTransferHdr(it) }?.let { "HDR" },
    )
}

@Composable
fun StatsOverlay(stats: PlaybackStats, decodeMode: String, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("播放统计", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(decodeMode, color = MaterialTheme.colorScheme.secondary, fontSize = 10.sp)
        }
        StatsRow("分辨率", stats.width?.let { w -> stats.height?.let { h -> "${w}x$h" } } ?: "-")
        StatsRow("视频编码", stats.videoCodec ?: "-")
        StatsRow("帧率", stats.frameRate?.let { "%.2f".format(it) } ?: "-")
        StatsRow("视频码率", stats.videoBitrate?.let { "${it / 1000} kbps" } ?: "-")
        StatsRow("音频编码", stats.audioCodec ?: "-")
        StatsRow("声道", stats.audioChannels?.let { "$it ch" } ?: "-")
        StatsRow("音频码率", stats.audioBitrate?.let { "${it / 1000} kbps" } ?: "-")
        StatsRow("色彩", listOfNotNull(stats.hdr, stats.colorSpace).joinToString(" / ").ifBlank { "-" })
        StatsRow("容器", stats.container ?: "-")
    }
}

@Composable
private fun StatsRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, modifier = Modifier.width(64.dp))
        Text(value, color = Color.White.copy(alpha = 0.92f), fontSize = 10.sp)
    }
}

/** long：播放器扩展项靠近右上角展开，保留较窄宽度以免遮住画面主体。 */
@Composable
fun PlayerMorePanel(
    prefs: PlaybackPrefs,
    timerMinutes: Int,
    timerRemainingMinutes: Int,
    statsVisible: Boolean,
    chapterCount: Int,
    showChapters: Boolean,
    scaling: Int,
    modifier: Modifier = Modifier,
    onTimerSelected: (Int) -> Unit,
    onScalingSelected: (Int) -> Unit,
    onToggleSkipIntro: (Boolean) -> Unit,
    onToggleStats: () -> Unit,
    onOpenChapters: () -> Unit,
    externalPlayers: List<String> = emptyList(),
    subtitleSettingsAvailable: Boolean = false,
    onOpenExternalPlayer: (String?) -> Unit = {},
    onOpenSubtitleSettings: () -> Unit = {},
) {
    var submenu by remember { mutableStateOf<MoreSubmenu?>(null) }
    val scrollState = rememberScrollState()
    LaunchedEffect(submenu) { scrollState.scrollTo(0) }
    Column(
        modifier = modifier
            .width(204.dp)
            .heightIn(max = 420.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerHudColors.panel)
            .padding(horizontal = 8.dp, vertical = 8.dp)
            .verticalScroll(scrollState),
    ) {
        when (submenu) {
            null -> {
                if (externalPlayers.isNotEmpty()) {
                    PlayerPanelActionRow(
                        title = "外部播放器",
                        subtitle = externalPlayers.joinToString(" / ").take(36),
                        enabled = true,
                        icon = { ExternalPlayerGlyph(Modifier.size(18.dp), it) },
                        onClick = {
                            if (externalPlayers.size == 1) onOpenExternalPlayer(externalPlayers.first())
                            else submenu = MoreSubmenu.EXTERNAL_PLAYER
                        },
                    )
                }
                PlayerPanelActionRow(
                    title = "画面比例",
                    subtitle = listOf("适应", "裁剪", "拉伸").getOrElse(scaling) { "适应" },
                    enabled = true,
                    icon = { AspectGlyph(Modifier.size(18.dp), it) },
                    onClick = { submenu = MoreSubmenu.SCALING },
                )
                PlayerPanelActionRow(
                    title = "定时关闭",
                    subtitle = if (timerMinutes == 0) "关闭" else "剩余约 ${timerRemainingMinutes.coerceAtLeast(1)} 分钟",
                    enabled = true,
                    icon = { TimerGlyph(Modifier.size(18.dp), it) },
                    onClick = { submenu = MoreSubmenu.TIMER },
                )
                PlayerPanelToggleRow(
                    title = "跳过片头",
                    subtitle = "片头前 ${prefs.introSeconds} 秒显示跳过按钮",
                    checked = prefs.skipIntro,
                    icon = { SkipGlyph(Modifier.size(18.dp), it) },
                    onClick = { onToggleSkipIntro(!prefs.skipIntro) },
                )
                PlayerPanelToggleRow(
                    title = "统计信息",
                    subtitle = "显示编码、码率和色彩信息",
                    checked = statsVisible,
                    icon = { StatsGlyph(Modifier.size(18.dp), it) },
                    onClick = onToggleStats,
                )
                PlayerPanelActionRow(
                    title = "字幕设置",
                    subtitle = if (subtitleSettingsAvailable) "选择首选字幕语言" else "当前没有外挂字幕",
                    enabled = subtitleSettingsAvailable,
                    icon = { SubtitleGlyph(Modifier.size(18.dp), it) },
                    onClick = onOpenSubtitleSettings,
                )
                if (showChapters) PlayerPanelActionRow(
                    title = "章节列表",
                    subtitle = if (chapterCount > 0) "$chapterCount 个章节" else "当前媒体没有章节",
                    enabled = chapterCount > 0,
                    icon = { ChapterGlyph(Modifier.size(18.dp), it) },
                    onClick = onOpenChapters,
                )
            }

            MoreSubmenu.TIMER -> {
                PlayerPanelBackRow("定时关闭", onClick = { submenu = null })
                listOf(0, 15, 30, 45, 60, 90).forEach { minutes ->
                    PlayerPanelChoiceRow(
                        title = if (minutes == 0) "关闭" else "${minutes} 分钟",
                        selected = timerMinutes == minutes,
                        onClick = {
                            onTimerSelected(minutes)
                            submenu = null
                        },
                    )
                }
            }

            MoreSubmenu.SCALING -> {
                PlayerPanelBackRow("画面比例", onClick = { submenu = null })
                listOf("适应", "裁剪", "拉伸").forEachIndexed { index, label ->
                    PlayerPanelChoiceRow(
                        title = label,
                        selected = scaling == index,
                        onClick = {
                            onScalingSelected(index)
                            submenu = null
                        },
                    )
                }
            }

            MoreSubmenu.EXTERNAL_PLAYER -> {
                PlayerPanelBackRow("外部播放器", onClick = { submenu = null })
                externalPlayers.forEach { player ->
                    PlayerPanelChoiceRow(
                        title = player,
                        selected = false,
                        onClick = {
                            onOpenExternalPlayer(player)
                            submenu = null
                        },
                    )
                }
            }
        }
    }
}

@Composable
fun PlayerSpeedControl(
    speedLabel: String,
    canDecrease: Boolean,
    canIncrease: Boolean,
    modifier: Modifier = Modifier,
    onDecrease: () -> Unit,
    onSelect: () -> Unit,
    onIncrease: () -> Unit,
) {
    Column(
        modifier = modifier
            .width(42.dp)
            .clip(CircleShape)
            .background(PlayerHudColors.buttonSurface)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpeedControlAction("提高播放速度", "+", enabled = canIncrease, onClick = onIncrease)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp)
                .clickable(role = Role.Button, onClick = onSelect)
                .semantics {
                    contentDescription = "播放速度 $speedLabel，打开速度选项"
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(speedLabel, color = PlayerHudColors.primary, fontSize = 11.sp, maxLines = 1)
        }
        SpeedControlAction("降低播放速度", "−", enabled = canDecrease, onClick = onDecrease)
    }
}

@Composable
internal fun PlayerHudButton(
    description: String,
    active: Boolean = false,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    width: androidx.compose.ui.unit.Dp = PlayerHudButtonHeight,
    surface: Color = Color.Transparent,
    onClick: () -> Unit,
    icon: @Composable (Color) -> Unit,
) {
    val tint = when {
        !enabled -> PlayerHudColors.secondary.copy(alpha = 0.4f)
        active -> PlayerHudColors.primary
        else -> PlayerHudColors.primary.copy(alpha = 0.92f)
    }
    Box(
        modifier = modifier
            .size(width = width, height = PlayerHudButtonHeight)
            .clip(CircleShape)
            .background(if (active) Color.White.copy(alpha = 0.16f) else surface)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                if (active) stateDescription = "已选中"
                if (!enabled) stateDescription = "不可用"
            },
        contentAlignment = Alignment.Center,
    ) {
        icon(tint)
    }
}

@Composable
internal fun PlayerCenterControls(
    modifier: Modifier,
    safety: PlayerGestureSafety,
    controls: PlayerControlPreferences,
    pauseAction: Boolean,
    onPlay: () -> Unit,
    onSeek: (Boolean) -> Unit,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(18.dp), verticalAlignment = Alignment.CenterVertically) {
        if (controls.showSideButtons) {
            PlayerHudButton(
                "快退 ${controls.rewindSeconds} 秒", surface = PlayerHudColors.buttonSurface,
                modifier = safety.control(), onClick = { onSeek(true) },
            ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = true, seconds = controls.rewindSeconds) }
        }
        if (controls.showCenterButton) {
            PlayerHudButton(
                if (pauseAction) "暂停" else "播放", surface = PlayerHudColors.buttonSurface,
                modifier = safety.control(), onClick = onPlay,
            ) { tint ->
                if (pauseAction) PauseGlyph(Modifier.size(18.dp), tint) else PlayGlyph(Modifier.size(18.dp), tint)
            }
        } else {
            Spacer(Modifier.width(PlayerHudButtonHeight))
        }
        if (controls.showSideButtons) {
            PlayerHudButton(
                "快进 ${controls.forwardSeconds} 秒", surface = PlayerHudColors.buttonSurface,
                modifier = safety.control(), onClick = { onSeek(false) },
            ) { tint -> StepSeekGlyph(Modifier.size(20.dp), tint, backward = false, seconds = controls.forwardSeconds) }
        }
    }
}

@Composable
private fun SpeedControlAction(
    description: String,
    symbol: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = description
                role = Role.Button
                if (!enabled) disabled()
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = symbol,
            color = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(alpha = 0.4f),
            fontSize = 18.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PlayerPanelActionRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title，$subtitle"
                role = Role.Button
                if (!enabled) stateDescription = "不可用"
            }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            icon(if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(alpha = 0.4f))
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                title,
                color = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(alpha = 0.4f),
                fontSize = 14.sp,
                lineHeight = 18.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                subtitle,
                color = PlayerHudColors.secondary.copy(alpha = if (enabled) 0.82f else 0.36f),
                fontSize = 11.sp,
                lineHeight = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text("›", color = PlayerHudColors.secondary.copy(alpha = if (enabled) 0.75f else 0.3f), fontSize = 18.sp)
    }
}

@Composable
private fun PlayerPanelToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    icon: @Composable (Color) -> Unit,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Switch, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = "$title，$subtitle"
                role = Role.Switch
                this.selected = checked
                stateDescription = if (checked) "已开启" else "已关闭"
            }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            icon(PlayerHudColors.primary)
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = PlayerHudColors.primary, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1)
            Text(subtitle, color = PlayerHudColors.secondary, fontSize = 11.sp, lineHeight = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Box(
            Modifier
                .size(width = 27.dp, height = 16.dp)
                .clip(CircleShape)
                .background(if (checked) PlayerHudColors.primary else Color.White.copy(alpha = 0.20f)),
            contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart,
        ) {
            Box(
                Modifier
                    .padding(horizontal = 2.dp)
                    .size(12.dp)
                    .clip(CircleShape)
                    .background(if (checked) PlayerHudColors.panel else PlayerHudColors.secondary),
            )
        }
    }
}

@Composable
private fun PlayerPanelBackRow(title: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("‹", color = PlayerHudColors.secondary, fontSize = 22.sp)
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            color = PlayerHudColors.primary,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun PlayerPanelChoiceRow(title: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (selected) PlayerHudColors.selected else Color.Transparent)
            .clickable(role = Role.RadioButton, onClick = onClick)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                role = Role.RadioButton
                this.selected = selected
            }
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            color = PlayerHudColors.primary,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) Text("✓", color = PlayerHudColors.primary, fontSize = 14.sp)
    }
}

private enum class MoreSubmenu { TIMER, SCALING, EXTERNAL_PLAYER }

@Composable
fun ChapterList(
    chapters: List<ChapterMarker>,
    positionMs: Long,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
) {
    Column(
        modifier = modifier
            .width(if (chapters.any { it.imageUrl != null }) 252.dp else 178.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(PlayerHudColors.panel.copy(alpha = 0.97f))
            .heightIn(max = 340.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        SectionTitle("章节")
        chapters.forEach { chapter ->
            val active = chapter == chapters.lastOrNull { it.startMs <= positionMs }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(if (active) PlayerHudColors.selected else Color.Transparent)
                    .clickable { onSeek(chapter.startMs) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                chapter.imageUrl?.let { url ->
                    LoadingArtwork(
                        model = url, contentDescription = null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(58.dp, 34.dp).clip(RoundedCornerShape(4.dp)),
                    )
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = formatClock(chapter.startMs),
                    color = if (active) PlayerHudColors.primary else PlayerHudColors.secondary,
                    fontSize = 12.sp,
                    modifier = Modifier.width(64.dp),
                )
                Text(
                    text = chapter.name.ifBlank { "未命名章节" },
                    color = PlayerHudColors.primary,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
fun EpisodeQueuePanel(
    episodes: List<EmbyItem>,
    currentEpisodeId: String,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
    onSelect: (EmbyItem) -> Unit,
) {
    val listState = rememberLazyListState()
    val currentEpisodeIndex = episodes.indexOfFirst { it.id == currentEpisodeId }
    LaunchedEffect(currentEpisodeId, episodes, loading, error) {
        if (currentEpisodeIndex >= 0 && !loading && error == null) {
            // long：长剧集打开选集面板时将正在播放的一集移入视野，避免用户从头翻找当前位置。
            listState.animateScrollToItem(currentEpisodeIndex + 1)
        }
    }
    LazyColumn(
        state = listState,
        modifier = modifier
            .width(244.dp)
            .heightIn(max = 360.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerHudColors.panel.copy(alpha = 0.97f))
            .padding(horizontal = 8.dp, vertical = 8.dp),
    ) {
        item(key = "title") {
            Text(
                text = "播放列表",
                color = PlayerHudColors.primary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            )
        }
        when {
            loading -> item(key = "loading") { PlayerQueueMessage("正在加载剧集…") }
            error != null -> item(key = "error") {
                PlayerQueueMessage("播放列表读取失败")
                androidx.compose.material3.TextButton(onClick = onRetry) { Text("重试", color = PlayerHudColors.primary) }
            }
            episodes.isEmpty() -> item(key = "empty") { PlayerQueueMessage("当前剧集列表暂不可用") }
            else -> items(episodes, key = { it.id }) { episode ->
                val selected = episode.id == currentEpisodeId
                val episodeLabel = buildString {
                    episode.parentIndexNumber?.let { append("S$it:") }
                    episode.indexNumber?.let { append("E$it") }
                }.ifBlank { "剧集" }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 44.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (selected) PlayerHudColors.selected else Color.Transparent)
                        .clickable(enabled = !selected, role = Role.Button) { onSelect(episode) }
                        .semantics(mergeDescendants = true) {
                            contentDescription = "$episodeLabel，${episode.name}"
                            role = Role.Button
                            this.selected = selected
                            if (selected) stateDescription = "正在播放"
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = episodeLabel,
                        color = if (selected) PlayerHudColors.primary else PlayerHudColors.secondary,
                        fontSize = 11.sp,
                        modifier = Modifier.width(48.dp),
                        maxLines = 1,
                    )
                    Text(
                        text = episode.name,
                        color = PlayerHudColors.primary,
                        fontSize = 13.sp,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selected) Text("✓", color = PlayerHudColors.primary, fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun PlayerQueueMessage(text: String) {
    Text(
        text = text,
        color = PlayerHudColors.secondary,
        fontSize = 12.sp,
        modifier = Modifier.padding(horizontal = 10.dp, vertical = 12.dp),
    )
}

/** Floating skip button shown during the intro / outro window. */
@Composable
fun SkipChip(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.66f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(text, color = Color.White, fontSize = 13.sp)
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.6f),
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
    )
}

@Composable
private fun Pill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f)
                else Color.White.copy(alpha = 0.12f),
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
        Text(
            text = text,
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
private fun OptionRow(
    label: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = label,
            color = when {
                !enabled -> Color.White.copy(alpha = 0.35f)
                selected -> MaterialTheme.colorScheme.secondary
                else -> Color.White
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(1f),
        )
        if (selected) Text("✓", color = MaterialTheme.colorScheme.secondary, style = MaterialTheme.typography.bodyMedium)
    }
}
