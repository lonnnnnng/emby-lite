package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.ColorInfo
import com.yellowgm.emby.data.ChapterMarker
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.ui.common.formatClock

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

/** Bottom sheet style menu for player extras: sleep timer, scaling, long-press speed, skip intro. */
@Composable
fun PlayerMorePanel(
    prefs: PlaybackPrefs,
    timerMinutes: Int,
    timerRemainingMinutes: Int,
    statsVisible: Boolean,
    chapterCount: Int,
    scaling: Int,
    modifier: Modifier = Modifier,
    onTimerSelected: (Int) -> Unit,
    onScalingSelected: (Int) -> Unit,
    onLongPressSpeedSelected: (Float) -> Unit,
    onToggleSkipIntro: (Boolean) -> Unit,
    onToggleStats: () -> Unit,
    onOpenChapters: () -> Unit,
    onOrientationMode: (Int) -> Unit,
    onToggleRememberSpeed: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF15171F).copy(alpha = 0.96f))
            .heightIn(max = 420.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        SectionTitle("定时关闭" + if (timerMinutes > 0) " · 剩余约 ${timerRemainingMinutes.coerceAtLeast(1)} 分钟" else "")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
            listOf(0, 15, 30, 45, 60, 90).forEach { minutes ->
                Pill(
                    text = if (minutes == 0) "关闭" else "${minutes}分",
                    selected = timerMinutes == minutes,
                    onClick = { onTimerSelected(minutes) },
                )
            }
        }

        SectionTitle("画面比例")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
            listOf("适应", "裁剪", "拉伸").forEachIndexed { index, label ->
                Pill(text = label, selected = scaling == index, onClick = { onScalingSelected(index) })
            }
        }

        SectionTitle("长按倍速")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
            listOf(1.5f, 2f, 3f).forEach { factor ->
                Pill(
                    text = "${factor}x",
                    selected = prefs.longPressSpeed == factor,
                    onClick = { onLongPressSpeedSelected(factor) },
                )
            }
        }
        OptionRow(
            label = "记住上次倍速（${prefs.lastSpeed}x）",
            selected = prefs.rememberSpeed,
            onClick = { onToggleRememberSpeed(!prefs.rememberSpeed) },
        )

        SectionTitle("播放")
        OptionRow(
            label = "跳过片头（前 ${prefs.introSeconds} 秒）",
            selected = prefs.skipIntro,
            onClick = { onToggleSkipIntro(!prefs.skipIntro) },
        )
        OptionRow(
            label = if (statsVisible) "隐藏播放统计" else "显示播放统计",
            selected = statsVisible,
            onClick = onToggleStats,
        )
        SectionTitle("屏幕方向")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.padding(horizontal = 12.dp)) {
            listOf("跟随视频", "始终横屏", "始终竖屏").forEachIndexed { index, label ->
                Pill(
                    text = label,
                    selected = prefs.orientationMode == index,
                    onClick = { onOrientationMode(index) },
                )
            }
        }
        OptionRow(
            label = if (chapterCount > 0) "章节（$chapterCount）" else "章节（无）",
            selected = false,
            enabled = chapterCount > 0,
            onClick = onOpenChapters,
        )
        androidx.compose.material3.TextButton(
            onClick = onClose,
            modifier = Modifier.padding(start = 8.dp),
        ) {
            Text("收起", style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
fun ChapterList(
    chapters: List<ChapterMarker>,
    positionMs: Long,
    modifier: Modifier = Modifier,
    onSeek: (Long) -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(0xFF15171F).copy(alpha = 0.96f))
            .heightIn(max = 360.dp)
            .verticalScroll(rememberScrollState())
            .padding(vertical = 8.dp),
    ) {
        SectionTitle("章节")
        chapters.forEach { chapter ->
            val active = positionMs >= chapter.startMs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSeek(chapter.startMs) }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = formatClock(chapter.startMs),
                    color = if (active) MaterialTheme.colorScheme.secondary else Color.White.copy(alpha = 0.55f),
                    fontSize = 12.sp,
                    modifier = Modifier.width(64.dp),
                )
                Text(
                    text = chapter.name.ifBlank { "未命名章节" },
                    color = if (active) MaterialTheme.colorScheme.secondary else Color.White,
                    style = MaterialTheme.typography.bodyMedium,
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
