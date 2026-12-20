package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.defaultSubtitleTrackIndex
import com.yellowgm.emby.data.video
import com.yellowgm.emby.ui.player.AudioTrackGlyph
import com.yellowgm.emby.ui.player.SubtitleGlyph
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.ui.player.menuLabels
import java.util.Locale

internal fun detailDefaultSubtitleIndex(tracks: List<TrackOption>, language: String, serverDefault: Int?): Int? =
    // long：详情页与播放协商使用相同优先级，避免界面显示关闭而开播后启用服务器默认字幕。
    defaultSubtitleTrackIndex(tracks, language, serverDefault)

@Composable
internal fun VersionChoiceButton(
    sources: List<MediaSource>,
    selectedSource: MediaSource,
    onSelect: (MediaSource) -> Unit,
) {
    val choices = remember(sources) { sources.filter { !it.id.isNullOrBlank() } }
    if (choices.size < 2) return
    val currentIndex = choices.indexOfFirst { it.id == selectedSource.id }.coerceAtLeast(0)
    var expanded by remember(selectedSource.id) { mutableStateOf(false) }
    // long：版本项同时展示片源规格，让用户在启动播放前能区分同一集的不同编码文件。
    ChoiceIconAnchor(
        description = "播放版本，当前 ${selectedSource.versionLabel(currentIndex)}",
        expanded = expanded,
        onExpandedChange = { expanded = it },
        icon = { VersionGlyph(it) },
    ) {
        choices.forEachIndexed { index, source ->
            val selected = source.id == selectedSource.id
            DropdownMenuItem(
                text = {
                    Column {
                        Text(source.versionLabel(index), fontSize = 14.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        versionDetails(source)?.let { details ->
                            Text(details, fontSize = 11.sp, lineHeight = 15.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                modifier = choiceItemModifier(selected),
                onClick = { expanded = false; onSelect(source) },
            )
        }
    }
}

@Composable
internal fun AudioChoiceButton(
    tracks: List<TrackOption>,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit,
) {
    if (tracks.isEmpty()) return
    val labels = remember(tracks) { tracks.menuLabels() }
    val selectedLabel = labels[selectedIndex] ?: "关闭"
    var expanded by remember(tracks.map { it.index }, selectedIndex) { mutableStateOf(false) }
    ChoiceIconAnchor(
        description = "音轨，当前 $selectedLabel",
        expanded = expanded,
        onExpandedChange = { expanded = it },
        icon = { AudioTrackGlyph(Modifier.size(19.dp), it) },
    ) {
        TrackChoiceItem("关闭", selectedIndex == null) { expanded = false; onSelect(null) }
        tracks.forEach { track ->
            TrackChoiceItem(labels[track.index] ?: track.label, track.index == selectedIndex) {
                expanded = false
                onSelect(track.index)
            }
        }
    }
}

@Composable
internal fun SubtitleChoiceButton(
    tracks: List<TrackOption>,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit,
) {
    if (tracks.isEmpty()) return
    val labels = remember(tracks) { tracks.menuLabels() }
    val selectedLabel = labels[selectedIndex] ?: "关闭"
    var expanded by remember(tracks.map { it.index }, selectedIndex) { mutableStateOf(false) }
    ChoiceIconAnchor(
        description = "字幕，当前 $selectedLabel",
        expanded = expanded,
        onExpandedChange = { expanded = it },
        icon = { SubtitleGlyph(Modifier.size(20.dp), it) },
    ) {
        TrackChoiceItem("关闭", selectedIndex == null) { expanded = false; onSelect(null) }
        tracks.forEach { track ->
            TrackChoiceItem(labels[track.index] ?: track.label, track.index == selectedIndex) {
                expanded = false
                onSelect(track.index)
            }
        }
    }
}

@Composable
private fun ChoiceIconAnchor(
    description: String,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    icon: @Composable (Color) -> Unit,
    menu: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box {
        IconButton(
            onClick = { onExpandedChange(!expanded) },
            modifier = Modifier.size(44.dp).semantics { contentDescription = description },
        ) {
            icon(colors.onSurface)
        }
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = { onExpandedChange(false) },
            modifier = Modifier.widthIn(min = 164.dp, max = 220.dp).heightIn(max = 360.dp),
            containerColor = colors.surfaceContainer,
            tonalElevation = 0.dp,
            shadowElevation = 4.dp,
            shape = RoundedCornerShape(12.dp),
            content = menu,
        )
    }
}

@Composable
private fun TrackChoiceItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = { Text(label, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) },
        modifier = choiceItemModifier(selected),
        onClick = onClick,
    )
}

@Composable
private fun choiceItemModifier(selected: Boolean): Modifier = Modifier
    .padding(horizontal = 5.dp)
    .clip(RoundedCornerShape(8.dp))
    .background(if (selected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.62f) else Color.Transparent)

@Composable
private fun VersionGlyph(tint: Color) {
    androidx.compose.foundation.Canvas(Modifier.size(20.dp)) {
        val stroke = 1.6.dp.toPx()
        val body = androidx.compose.ui.geometry.Offset(size.width * .12f, size.height * .34f)
        val bodySize = androidx.compose.ui.geometry.Size(size.width * .76f, size.height * .52f)
        drawRoundRect(tint, body, bodySize, androidx.compose.ui.geometry.CornerRadius(stroke * 1.4f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(stroke))
        val top = size.height * .17f
        val left = size.width * .12f
        val right = size.width * .88f
        drawLine(tint, androidx.compose.ui.geometry.Offset(left, top),
            androidx.compose.ui.geometry.Offset(right, top), stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        repeat(3) { index ->
            val x = size.width * (.24f + index * .22f)
            drawLine(tint, androidx.compose.ui.geometry.Offset(x, top + stroke),
                androidx.compose.ui.geometry.Offset(x + size.width * .08f, top + size.height * .16f),
                stroke, cap = androidx.compose.ui.graphics.StrokeCap.Round)
        }
    }
}

private fun versionDetails(source: MediaSource): String? {
    val video = source.video
    val videoDescription = listOfNotNull(
        mediaResolutionLabel(video?.width, video?.height),
        video?.codec?.uppercase(Locale.ROOT),
    ).joinToString(" ").ifBlank { null }
    return listOfNotNull(
        videoDescription,
        source.size?.takeIf { it > 0 }?.let(::mediaFileSizeLabel),
        source.bitrate?.takeIf { it > 0 }?.let(::mediaBitrateLabel),
    ).joinToString(" · ").ifBlank { null }
}
