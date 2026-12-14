@file:androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])

package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.TextButton
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Switch
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.ColumnScope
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
    onToggleSkipIntro: (Boolean) -> Unit,
    onToggleStats: () -> Unit,
    onOpenChapters: () -> Unit,
    externalPlayers: List<String> = emptyList(),
    onOpenExternalPlayer: (String?) -> Unit = {},
    onClose: () -> Unit,
) {
    Column(
        modifier = modifier
            .widthIn(max = 560.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color(0xFF16181F).copy(alpha = 0.97f))
            .padding(horizontal = 18.dp, vertical = 10.dp)
            .verticalScroll(rememberScrollState()),
    ) {
        // Drag handle: hints that this is a dismissible sheet.
        Box(
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(bottom = 12.dp)
                .size(width = 36.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(Color.White.copy(alpha = 0.22f)),
        )

        if (externalPlayers.isNotEmpty()) {
            PanelSection(title = "播放方式") {
                ListRow(
                    title = "用外部播放器打开",
                    subtitle = externalPlayers.joinToString(" / ").take(40),
                    enabled = true,
                    onClick = { onOpenExternalPlayer(externalPlayers.firstOrNull()) },
                )
            }
        }

        PanelSection(
            title = "定时关闭" +
                if (timerMinutes > 0) " · 剩余约 ${timerRemainingMinutes.coerceAtLeast(1)} 分钟" else "",
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0, 15, 30, 45, 60, 90).forEach { minutes ->
                    ChoicePill(
                        text = if (minutes == 0) "关闭" else "${minutes}分",
                        selected = timerMinutes == minutes,
                        onClick = { onTimerSelected(minutes) },
                    )
                }
            }
        }

        PanelSection(title = "画面比例") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("适应", "裁剪", "拉伸").forEachIndexed { index, label ->
                    ChoicePill(
                        text = label,
                        selected = scaling == index,
                        onClick = { onScalingSelected(index) },
                    )
                }
            }
        }

        PanelSection(title = "本片设置") {
            SwitchRow(
                title = "跳过片头",
                subtitle = "前 ${prefs.introSeconds} 秒显示跳过按钮",
                checked = prefs.skipIntro,
                onCheckedChange = { onToggleSkipIntro(it) },
            )
            SwitchRow(
                title = "播放统计",
                subtitle = "显示编码、码率、色彩等信息",
                checked = statsVisible,
                onCheckedChange = { onToggleStats() },
            )
            ListRow(
                title = if (chapterCount > 0) "章节" else "章节",
                subtitle = if (chapterCount > 0) "$chapterCount 个章节" else "当前媒体没有章节",
                enabled = chapterCount > 0,
                onClick = onOpenChapters,
            )
        }

        TextButton(
            onClick = onClose,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text("收起", style = MaterialTheme.typography.labelSmall, color = Color.White.copy(alpha = 0.6f))
        }
    }
}

@Composable
private fun PanelSection(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier = Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        Text(
            text = title,
            color = Color.White.copy(alpha = 0.45f),
            fontSize = 11.sp,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        content()
    }
}

@Composable
private fun ChoicePill(text: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.9f) else Color.White.copy(alpha = 0.10f)
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(
            text = text,
            color = if (selected) Color.White else Color.White.copy(alpha = 0.85f),
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable { onCheckedChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = Color.White.copy(alpha = 0.92f), fontSize = 14.sp)
            Text(subtitle, color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                uncheckedThumbColor = Color.White.copy(alpha = 0.75f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f),
                uncheckedBorderColor = Color.Transparent,
            ),
            modifier = Modifier.padding(start = 12.dp),
        )
    }
}

@Composable
private fun ListRow(
    title: String,
    subtitle: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable(enabled = enabled, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                color = if (enabled) Color.White.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.35f),
                fontSize = 14.sp,
            )
            Text(subtitle, color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
        }
        if (enabled) {
            Text("›", color = Color.White.copy(alpha = 0.5f), fontSize = 20.sp)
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
