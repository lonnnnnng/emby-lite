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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ColorInfo
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.data.ChapterMarker
import com.yellowgm.emby.data.MediaStream
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.ui.theme.AppTextStyles
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.Locale

internal val PlayerHudButtonHeight = 42.dp
internal val PlayerHudHorizontalMargin = 10.dp

internal object PlayerHudColors {
    val buttonSurface = Color(0x9E171F28)
    val panel = Color(0xFF1E2228)
    val selected = Color(0xFF35393E)
    val primary = Color(0xFFF5F7FA)
    val secondary = Color(0xFFBCC1C8)
}

/** long：媒体源元数据和播放器实际选中格式分开保存，防止转码时把两者当成同一组参数。 */
data class PlaybackStats(
    val sourceSizeBytes: Long? = null,
    val sourceBitrate: Long? = null,
    val sourceContainer: String? = null,
    val sourceWidth: Int? = null,
    val sourceHeight: Int? = null,
    val sourceCodec: String? = null,
    val sourceFrameRate: Float? = null,
    val sourceDynamicRange: String? = null,
    val sourceDolbyVisionProfile: String? = null,
    val sourceBitDepth: Int? = null,
    val sourceColorPrimaries: String? = null,
    val sourceColorSpace: String? = null,
    val sourceColorTransfer: String? = null,
    val width: Int? = null,
    val height: Int? = null,
    val videoCodec: String? = null,
    val frameRate: Float? = null,
    val videoBitrate: Int? = null,
    val audioCodec: String? = null,
    val audioChannels: Int? = null,
    val audioBitrate: Int? = null,
    val audioSampleRate: Int? = null,
    val colorSpace: String? = null,
    val hdr: String? = null,
    val dynamicRange: String? = null,
)

fun buildStats(plan: PlaybackPlan, video: Format?, audio: Format?): PlaybackStats {
    val sourceVideo = plan.sourceVideo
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
        sourceSizeBytes = plan.sourceSizeBytes?.takeIf { it > 0 },
        sourceBitrate = plan.sourceBitrate?.takeIf { it > 0 },
        sourceContainer = plan.sourceContainer?.takeIf(String::isNotBlank)?.uppercase(),
        sourceWidth = sourceVideo?.width?.takeIf { it > 0 },
        sourceHeight = sourceVideo?.height?.takeIf { it > 0 },
        sourceCodec = sourceVideo?.codec?.takeIf(String::isNotBlank)?.uppercase(),
        sourceFrameRate = sourceVideo?.averageFrameRate?.takeIf { it > 0f },
        sourceDynamicRange = sourceVideo?.videoRange?.takeIf(String::isNotBlank)
            ?: sourceVideo?.videoRangeType?.takeIf(String::isNotBlank)
            ?: sourceVideo?.extendedVideoType?.takeIf(String::isNotBlank),
        sourceDolbyVisionProfile = sourceVideo?.extendedVideoSubTypeDescription
            ?.takeIf { it.isNotBlank() && !it.equals("None", ignoreCase = true) },
        sourceBitDepth = sourceVideo?.bitDepth?.takeIf { it > 0 },
        sourceColorPrimaries = sourceVideo?.colorPrimaries?.takeIf(String::isNotBlank),
        sourceColorSpace = sourceVideo?.colorSpace?.takeIf(String::isNotBlank),
        sourceColorTransfer = sourceVideo?.colorTransfer?.takeIf(String::isNotBlank),
        width = video?.width?.takeIf { it > 0 },
        height = video?.height?.takeIf { it > 0 },
        videoCodec = video?.codecs?.uppercase() ?: video?.sampleMimeType,
        frameRate = video?.frameRate?.takeIf { it > 0f },
        videoBitrate = video?.bitrate?.takeIf { it > 0 },
        audioCodec = audio?.codecs?.uppercase() ?: audio?.sampleMimeType,
        audioChannels = audio?.channelCount?.takeIf { it > 0 },
        audioBitrate = audio?.bitrate?.takeIf { it > 0 },
        audioSampleRate = audio?.sampleRate?.takeIf { it > 0 },
        colorSpace = colorSpace,
        hdr = hdr,
        dynamicRange = video?.colorInfo?.takeIf { ColorInfo.isTransferHdr(it) }?.let { "HDR" },
    )
}

internal fun formatStatsSize(bytes: Long?): String? = formatStatsQuantity(bytes, listOf("B", "KB", "MB", "GB", "TB"))

internal fun formatStatsBitrate(bitsPerSecond: Long?): String? =
    formatStatsQuantity(bitsPerSecond, listOf("bps", "Kbps", "Mbps", "Gbps", "Tbps"))

private fun formatStatsQuantity(value: Long?, units: List<String>): String? {
    if (value == null || value <= 0) return null
    var amount = value.toDouble()
    var unitIndex = 0
    while (amount >= 1024 && unitIndex < units.lastIndex) {
        amount /= 1024
        unitIndex++
    }
    // long：统计值用二进制单位并最多保留一位小数，和 Hills 的文件大小、码率呈现习惯一致。
    val number = DecimalFormat("#,##0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(amount)
    return "$number ${units[unitIndex]}"
}

@Composable
fun StatsOverlay(
    stats: PlaybackStats,
    decodeMode: String,
    maxWidth: Dp = 360.dp,
    maxHeight: Dp = 360.dp,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .widthIn(max = maxWidth)
            .heightIn(max = maxHeight)
            .clip(RoundedCornerShape(12.dp))
            .background(Color.Black.copy(alpha = 0.72f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("播放统计", color = Color.White, style = AppTextStyles.diagnostic.copy(fontWeight = FontWeight.Bold))
                Spacer(Modifier.width(8.dp))
                Text(decodeMode, color = MaterialTheme.colorScheme.secondary, style = AppTextStyles.diagnostic)
            }
            val hasSource = stats.sourceSizeBytes != null || stats.sourceBitrate != null || stats.sourceContainer != null
            if (hasSource) {
                StatsSectionTitle("媒体源")
                StatsRow("文件大小", formatStatsSize(stats.sourceSizeBytes))
                StatsRow("源码率", formatStatsBitrate(stats.sourceBitrate))
                StatsRow("容器", stats.sourceContainer)
            }
            val hasSourceVideo = stats.sourceWidth != null || stats.sourceHeight != null || stats.sourceCodec != null ||
                stats.sourceFrameRate != null || stats.sourceDynamicRange != null || stats.sourceDolbyVisionProfile != null ||
                stats.sourceBitDepth != null || stats.sourceColorPrimaries != null || stats.sourceColorSpace != null ||
                stats.sourceColorTransfer != null
            if (hasSourceVideo) {
                StatsSectionTitle("源视频")
                StatsRow("分辨率", formatResolution(stats.sourceWidth, stats.sourceHeight))
                StatsRow("视频编码", stats.sourceCodec)
                StatsRow("帧率", stats.sourceFrameRate?.let { "$it fps" })
                StatsRow("动态范围", stats.sourceDynamicRange)
                StatsRow("杜比视界档案", stats.sourceDolbyVisionProfile)
                StatsRow("位深", stats.sourceBitDepth?.let { "$it bit" })
                StatsRow("色彩原色", stats.sourceColorPrimaries)
                StatsRow("色彩空间", stats.sourceColorSpace)
                StatsRow("色彩传递", stats.sourceColorTransfer)
            }
            val currentDynamicRange = listOfNotNull(stats.hdr, stats.dynamicRange).distinct().joinToString(" / ").ifBlank { null }
            val hasCurrentPlayback = stats.width != null || stats.height != null || stats.videoCodec != null ||
                stats.frameRate != null || stats.videoBitrate != null || currentDynamicRange != null || stats.colorSpace != null ||
                stats.audioCodec != null || stats.audioChannels != null || stats.audioBitrate != null || stats.audioSampleRate != null
            if (hasCurrentPlayback) {
                StatsSectionTitle("当前播放流")
                StatsRow("播放分辨率", formatResolution(stats.width, stats.height))
                StatsRow("视频编码", stats.videoCodec)
                StatsRow("播放帧率", stats.frameRate?.let { "$it fps" })
                StatsRow("视频码率", formatStatsBitrate(stats.videoBitrate?.toLong()))
                StatsRow("动态范围", currentDynamicRange)
                StatsRow("色彩空间", stats.colorSpace)
                StatsRow("音频编码", stats.audioCodec)
                StatsRow("声道", stats.audioChannels?.let { "$it ch" })
                StatsRow("音频码率", formatStatsBitrate(stats.audioBitrate?.toLong()))
                StatsRow("采样率", stats.audioSampleRate?.let(::formatStatsSampleRate))
            }
        }
    }
}

@Composable
private fun StatsSectionTitle(title: String) {
    Spacer(Modifier.height(3.dp))
    Text(title, color = PlayerHudColors.secondary, style = AppTextStyles.diagnostic.copy(fontWeight = FontWeight.SemiBold))
}

private fun formatResolution(width: Int?, height: Int?): String? =
    if (width != null && height != null) "${width}x$height" else null

private fun formatStatsSampleRate(samplesPerSecond: Int): String {
    val khz = samplesPerSecond / 1000.0
    return "${DecimalFormat("0.#", DecimalFormatSymbols.getInstance(Locale.ROOT)).format(khz)} kHz"
}

@Composable
private fun StatsRow(label: String, value: String?) {
    if (value.isNullOrBlank()) return
    Row(modifier = Modifier.fillMaxWidth()) {
        Text(label, color = Color.White.copy(alpha = 0.6f), style = AppTextStyles.diagnostic, modifier = Modifier.width(86.dp))
        Text(value, color = Color.White.copy(alpha = 0.92f), style = AppTextStyles.diagnostic, maxLines = 2)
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
    // long：倍速文案遵循系统字号缩放，按钮宽高同步扩展，避免在播放器 HUD 中截断数字或符号。
    val speedControlScale = LocalDensity.current.fontScale.coerceAtLeast(1f)
    val speedControlWidth = 42.dp * speedControlScale
    val speedButtonHeight = 34.dp * speedControlScale
    Column(
        modifier = modifier
            .width(speedControlWidth)
            .clip(CircleShape)
            .background(PlayerHudColors.buttonSurface)
            .padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        SpeedControlAction("提高播放速度", "+", enabled = canIncrease, onClick = onIncrease)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(speedButtonHeight)
                .clickable(role = Role.Button, onClick = onSelect)
                .semantics {
                    contentDescription = "播放速度 $speedLabel，打开速度选项"
                    role = Role.Button
                },
            contentAlignment = Alignment.Center,
        ) {
            Text(speedLabel, color = PlayerHudColors.primary, style = AppTextStyles.playerTime, maxLines = 1)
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
    height: androidx.compose.ui.unit.Dp = PlayerHudButtonHeight,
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
            .size(width = width, height = height)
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
    val actionSize = 34.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Box(
        modifier = Modifier
            .size(actionSize)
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
            style = AppTextStyles.gestureFeedback,
        )
    }
}

@Composable
fun ChapterList(
    chapters: List<ChapterMarker>,
    positionMs: Long,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
) {
    val chapterTimeWidth = 64.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    val chapterListBaseWidth = if (chapters.any { it.imageUrl != null }) 252.dp else 178.dp
    // long：时间列随字体放大时同步扩展弹层宽度，给章节名留出可读空间。
    val chapterListWidth = chapterListBaseWidth + (chapterTimeWidth - 64.dp)
    Column(
        modifier = modifier
            .width(chapterListWidth)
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
                    style = AppTextStyles.playerTime,
                    modifier = Modifier.width(chapterTimeWidth),
                )
                Text(
                    text = chapter.name.ifBlank { "未命名章节" },
                    color = PlayerHudColors.primary,
                    style = AppTextStyles.playerSecondary,
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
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
        Text(text, color = Color.White, style = AppTextStyles.controlLabel)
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
