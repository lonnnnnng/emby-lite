package com.yellowgm.emby.ui.detail

import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.TrackOption
import com.yellowgm.emby.data.defaultSubtitleTrackIndex
import com.yellowgm.emby.data.mediaResolutionLabel
import com.yellowgm.emby.data.video
import com.yellowgm.emby.ui.player.AudioTrackGlyph
import com.yellowgm.emby.ui.player.SubtitleGlyph
import com.yellowgm.emby.data.versionLabel
import com.yellowgm.emby.ui.player.menuLabels
import com.yellowgm.emby.ui.theme.AppTextStyles
import java.util.Locale

internal fun detailDefaultSubtitleIndex(tracks: List<TrackOption>, language: String, serverDefault: Int?): Int? =
    // long：详情页与播放协商使用相同优先级，避免界面显示关闭而开播后启用服务器默认字幕。
    defaultSubtitleTrackIndex(tracks, language, serverDefault)

private enum class DetailInlineChoice { VERSION, AUDIO, SUBTITLE }

@Composable
internal fun VersionChoiceButton(
    sources: List<MediaSource>,
    selectedSource: MediaSource,
    onSelect: (MediaSource) -> Unit,
    inline: Boolean = false,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
) {
    val choices = remember(sources) { sources.filter { !it.id.isNullOrBlank() } }
    if (choices.size < 2) return
    val currentIndex = choices.indexOfFirst { it.id == selectedSource.id }.coerceAtLeast(0)
    var localExpanded by remember(choices.map { it.id }, selectedSource.id) { mutableStateOf(false) }
    val isExpanded = enabled && (expanded ?: localExpanded)
    val setExpanded: (Boolean) -> Unit = { value ->
        if (enabled) {
            if (onExpandedChange == null) localExpanded = value else onExpandedChange(value)
        }
    }
    // long：版本项同时展示片源规格，让用户在启动播放前能区分同一集的不同编码文件。
    ChoiceIconAnchor(
        description = "播放版本，当前 ${selectedSource.versionLabel(currentIndex)}",
        rowValue = selectedSource.versionLabel(currentIndex).takeIf { inline },
        inline = inline,
        expanded = isExpanded,
        onExpandedChange = setExpanded,
        enabled = enabled,
        icon = { VersionGlyph(it) },
    ) {
        choices.forEachIndexed { index, source ->
            val selected = source.id == selectedSource.id
            DropdownMenuItem(
                text = {
                    Column {
                        Text(source.versionLabel(index), style = AppTextStyles.cardTitle,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        versionDetails(source)?.let { details ->
                            Text(details, style = AppTextStyles.metadata,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                    }
                },
                modifier = choiceItemModifier(selected),
                onClick = { setExpanded(false); onSelect(source) },
            )
        }
    }
}

@Composable
internal fun AudioChoiceButton(
    tracks: List<TrackOption>,
    selectedIndex: Int?,
    onSelect: (Int?) -> Unit,
    inline: Boolean = false,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
) {
    if (tracks.isEmpty()) return
    val labels = remember(tracks) { tracks.menuLabels() }
    val selectedLabel = labels[selectedIndex] ?: "关闭"
    var localExpanded by remember(tracks.map { it.index }, selectedIndex) { mutableStateOf(false) }
    val isExpanded = enabled && (expanded ?: localExpanded)
    val setExpanded: (Boolean) -> Unit = { value ->
        if (enabled) {
            if (onExpandedChange == null) localExpanded = value else onExpandedChange(value)
        }
    }
    ChoiceIconAnchor(
        description = "音轨，当前 $selectedLabel",
        rowValue = selectedLabel.takeIf { inline },
        inline = inline,
        expanded = isExpanded,
        onExpandedChange = setExpanded,
        enabled = enabled,
        icon = { AudioTrackGlyph(Modifier.size(19.dp), it) },
    ) {
        TrackChoiceItem("关闭", selectedIndex == null) { setExpanded(false); onSelect(null) }
        tracks.forEach { track ->
            TrackChoiceItem(labels[track.index] ?: track.label, track.index == selectedIndex) {
                setExpanded(false)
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
    inline: Boolean = false,
    expanded: Boolean? = null,
    onExpandedChange: ((Boolean) -> Unit)? = null,
    enabled: Boolean = true,
) {
    if (tracks.isEmpty()) return
    val labels = remember(tracks) { tracks.menuLabels() }
    val selectedLabel = labels[selectedIndex] ?: "关闭"
    var localExpanded by remember(tracks.map { it.index }, selectedIndex) { mutableStateOf(false) }
    val isExpanded = enabled && (expanded ?: localExpanded)
    val setExpanded: (Boolean) -> Unit = { value ->
        if (enabled) {
            if (onExpandedChange == null) localExpanded = value else onExpandedChange(value)
        }
    }
    ChoiceIconAnchor(
        description = "字幕，当前 $selectedLabel",
        rowValue = selectedLabel.takeIf { inline },
        inline = inline,
        expanded = isExpanded,
        onExpandedChange = setExpanded,
        enabled = enabled,
        icon = { SubtitleGlyph(Modifier.size(20.dp), it) },
    ) {
        TrackChoiceItem("关闭", selectedIndex == null) { setExpanded(false); onSelect(null) }
        tracks.forEach { track ->
            TrackChoiceItem(labels[track.index] ?: track.label, track.index == selectedIndex) {
                setExpanded(false)
                onSelect(track.index)
            }
        }
    }
}

@Composable
internal fun DetailPlaybackChoiceGroup(
    selectionKey: String,
    episodeTitle: String?,
    mediaTitle: String?,
    selectionEnabled: Boolean,
    sources: List<MediaSource>,
    selectedSource: MediaSource?,
    onSelectSource: (MediaSource) -> Unit,
    audioTracks: List<TrackOption>,
    selectedAudioIndex: Int?,
    onSelectAudio: (Int?) -> Unit,
    subtitleTracks: List<TrackOption>,
    selectedSubtitleIndex: Int?,
    onSelectSubtitle: (Int?) -> Unit,
) {
    val choices = remember(sources) { sources.filter { !it.id.isNullOrBlank() } }
    val currentSource = selectedSource?.takeIf { !it.id.isNullOrBlank() }
    val hasVersions = currentSource != null && choices.size > 1
    // long：单版本电影没有可切换选项，但仍需把当前片源标题放在音轨上方，和 Hills 的信息层级保持一致。
    val showCurrentSource = hasVersions || episodeTitle.isNullOrBlank() && currentSource != null
    val hasAudio = audioTracks.isNotEmpty()
    val hasSubtitles = subtitleTracks.isNotEmpty()
    if (episodeTitle.isNullOrBlank() && !showCurrentSource && !hasAudio && !hasSubtitles) return

    var expandedChoice by remember(
        selectionKey,
        selectedSource?.id,
        audioTracks.map { it.index },
        subtitleTracks.map { it.index },
    ) { mutableStateOf<DetailInlineChoice?>(null) }
    val colors = MaterialTheme.colorScheme
    val choiceShape = RoundedCornerShape(12.dp)
    Column(
        Modifier.fillMaxWidth()
            .padding(top = 4.dp)
            .background(colors.onSurface.copy(alpha = 0.055f), choiceShape)
            .clip(choiceShape)
            // long：低透明度前景色叠在海报底色上，暖色页面仍透出，同时保留柔和圆角边界。
            .border(1.dp, colors.onSurface.copy(alpha = 0.12f), choiceShape),
    ) {
        episodeTitle?.takeIf(String::isNotBlank)?.let {
            PlaybackChoiceLabel(it)
            if (showCurrentSource || hasAudio || hasSubtitles) ChoiceRowDivider()
        }
        if (hasVersions) {
            VersionChoiceButton(
                sources = choices,
                selectedSource = requireNotNull(selectedSource),
                onSelect = onSelectSource,
                enabled = selectionEnabled,
                inline = true,
                expanded = expandedChoice == DetailInlineChoice.VERSION,
                onExpandedChange = { expandedChoice = if (it) DetailInlineChoice.VERSION else null },
            )
        } else if (showCurrentSource) {
            val sourceTitle = currentSource.name?.takeIf(String::isNotBlank)
                ?: mediaTitle?.takeIf(String::isNotBlank)
                ?: currentSource.versionLabel(0)
            PlaybackChoiceLabel(sourceTitle)
        }
        if (hasAudio) {
            if (showCurrentSource) ChoiceRowDivider()
            AudioChoiceButton(
                tracks = audioTracks,
                selectedIndex = selectedAudioIndex,
                onSelect = onSelectAudio,
                enabled = selectionEnabled,
                inline = true,
                expanded = expandedChoice == DetailInlineChoice.AUDIO,
                onExpandedChange = { expandedChoice = if (it) DetailInlineChoice.AUDIO else null },
            )
        }
        if (hasSubtitles) {
            if (showCurrentSource || hasAudio) ChoiceRowDivider()
            SubtitleChoiceButton(
                tracks = subtitleTracks,
                selectedIndex = selectedSubtitleIndex,
                onSelect = onSelectSubtitle,
                enabled = selectionEnabled,
                inline = true,
                expanded = expandedChoice == DetailInlineChoice.SUBTITLE,
                onExpandedChange = { expandedChoice = if (it) DetailInlineChoice.SUBTITLE else null },
            )
        }
    }
}

@Composable
internal fun PlaybackChoiceLabel(title: String) {
    val colors = MaterialTheme.colorScheme
    val rowHeight = 40.dp * LocalDensity.current.fontScale.coerceIn(1f, 1.4f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = rowHeight).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        VersionGlyph(colors.onSurfaceVariant)
        Spacer(Modifier.width(8.dp))
        Text(
            title,
            Modifier.weight(1f),
            style = AppTextStyles.playerTitle,
            color = colors.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ChoiceRowDivider() {
    HorizontalDivider(
        Modifier.padding(horizontal = 12.dp),
        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.11f),
    )
}

@Composable
private fun ChoiceIconAnchor(
    description: String,
    rowValue: String?,
    inline: Boolean,
    expanded: Boolean,
    onExpandedChange: (Boolean) -> Unit,
    enabled: Boolean,
    icon: @Composable (Color) -> Unit,
    menu: @Composable ColumnScope.() -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    var inlineAnchorWidthPx by remember { mutableIntStateOf(0) }
    val density = LocalDensity.current
    val inlineAnchorWidth = with(density) { inlineAnchorWidthPx.toDp() }
    val inlineRowHeight = 40.dp * density.fontScale.coerceIn(1f, 1.4f)
    Box(
        if (inline) Modifier.fillMaxWidth() else Modifier,
    ) {
        if (inline) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = inlineRowHeight).onSizeChanged { inlineAnchorWidthPx = it.width },
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .heightIn(min = inlineRowHeight)
                        .clickable(enabled = enabled, role = Role.Button) { onExpandedChange(!expanded) }
                        .semantics { contentDescription = description }
                        .padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    icon(colors.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        rowValue.orEmpty(),
                        Modifier.weight(1f),
                        style = AppTextStyles.playerTitle,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ChoiceChevron(expanded, colors.onSurfaceVariant)
                }
                // long：详情页是可滚动的懒列表，菜单必须由独立 Popup 绘制，避免被简介或后续卡片裁切。
                DropdownMenu(
                    expanded = expanded && enabled,
                    onDismissRequest = { onExpandedChange(false) },
                    // long：弹层与整行版本选择器同宽，长名称在选项内截断，避免 Popup 自行扩展到屏幕宽度。
                    modifier = if (inlineAnchorWidthPx > 0) {
                        Modifier.width(inlineAnchorWidth).heightIn(max = 320.dp)
                    } else Modifier.fillMaxWidth().heightIn(max = 320.dp),
                    containerColor = colors.surfaceContainerHigh,
                    tonalElevation = 0.dp,
                    shadowElevation = 4.dp,
                    shape = RoundedCornerShape(9.dp),
                    content = menu,
                )
            }
        } else {
            IconButton(
                onClick = { onExpandedChange(!expanded) },
                modifier = Modifier.size(44.dp).semantics { contentDescription = description },
                enabled = enabled,
            ) {
                icon(colors.onSurface)
            }
            DropdownMenu(
                expanded = expanded && enabled,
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
}

@Composable
private fun ChoiceChevron(expanded: Boolean, tint: Color) {
    Canvas(Modifier.size(16.dp)) {
        val offset = 2.dp.toPx()
        val edgeY = if (expanded) center.y + offset else center.y - offset
        val tipY = if (expanded) center.y - offset else center.y + offset
        val halfWidth = 3.dp.toPx()
        val stroke = 1.4.dp.toPx()
        drawLine(tint, Offset(center.x - halfWidth, edgeY), Offset(center.x, tipY), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(center.x, tipY), Offset(center.x + halfWidth, edgeY), stroke, cap = StrokeCap.Round)
    }
}

@Composable
private fun TrackChoiceItem(label: String, selected: Boolean, onClick: () -> Unit) {
    DropdownMenuItem(
        text = {
            Text(label, style = AppTextStyles.controlLabel, color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        },
        modifier = choiceItemModifier(selected),
        onClick = onClick,
    )
}

@Composable
private fun choiceItemModifier(selected: Boolean): Modifier = Modifier
    .fillMaxWidth()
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
    ).joinToString(" / ").ifBlank { null }
}
