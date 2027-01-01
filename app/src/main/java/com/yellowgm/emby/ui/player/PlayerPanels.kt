package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.ui.common.LoadingIndicator
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.ui.common.LoadingArtwork
import com.yellowgm.emby.ui.common.formatClock
import com.yellowgm.emby.ui.common.progressFraction
import com.yellowgm.emby.ui.theme.AppTextStyles

private val menuColor = Color(0xE820242B)
private val highlight = Color.White.copy(alpha = .10f)
private val hairline = Color.White.copy(alpha = .13f)

@Composable
internal fun PlayerMenu(
    modifier: Modifier,
    page: Any?,
    width: Dp = 192.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    key(page) {
        // long：不同子页各自从顶部开始，标题随列表滚动，窄屏下最末选项仍能滚入视野。
        val scroll = rememberScrollState()
        Column(
            modifier.width(width).heightIn(max = 520.dp).clip(shape)
                .background(menuColor).border(1.dp, hairline, shape)
                .drawWithContent {
                    drawContent()
                    if (scroll.maxValue > 0 && scroll.maxValue != Int.MAX_VALUE) {
                        val travel = (size.height - 18.dp.toPx()).coerceAtLeast(0f)
                        val thumb = (travel * size.height / (size.height + scroll.maxValue)).coerceAtLeast(12.dp.toPx())
                        val top = 9.dp.toPx() + (travel - thumb) * scroll.value / scroll.maxValue
                        drawRoundRect(Color.White.copy(alpha = .25f), Offset(size.width - 4.dp.toPx(), top),
                            Size(2.dp.toPx(), thumb), CornerRadius(1.dp.toPx()))
                    }
                }
                .verticalScroll(scroll).padding(4.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
            content = content,
        )
    }
}

@Composable
internal fun MenuDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 2.dp).height(1.dp).background(Color.White.copy(.08f)))
}

@Composable
internal fun MenuChoice(title: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) highlight else Color.Transparent)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            if (selected) Icon(Icons.Filled.Check, null, Modifier.size(16.dp), tint = PlayerHudColors.primary)
        }
        Spacer(Modifier.width(6.dp))
        Text(title, style = AppTextStyles.controlLabel, maxLines = 3, overflow = TextOverflow.Ellipsis,
            color = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(.48f))
    }
}

@Composable
internal fun TrackMenuChoice(title: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    // long：轨道名与选中底色在同一行呈现，避免勾选图标挤窄长语言标签并增加视觉噪声。
    val color = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(.48f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = 42.dp).clip(RoundedCornerShape(8.dp))
            .background(if (selected) highlight else Color.Transparent)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f), style = AppTextStyles.playerSecondary, maxLines = 2,
            overflow = TextOverflow.Ellipsis, color = color)
    }
}

@Composable
internal fun MenuAction(
    title: String,
    icon: @Composable (Color) -> Unit,
    subtitle: String? = null,
    next: Boolean = false,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val tint = if (enabled) PlayerHudColors.primary else PlayerHudColors.secondary.copy(.48f)
    Row(
        Modifier.fillMaxWidth().heightIn(min = if (subtitle == null) 40.dp else 46.dp)
            .clip(RoundedCornerShape(8.dp)).clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(22.dp), contentAlignment = Alignment.Center) { icon(tint) }
        Spacer(Modifier.width(6.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = tint, style = AppTextStyles.controlLabel)
            if (subtitle != null) Text(subtitle, color = PlayerHudColors.secondary, style = AppTextStyles.metadata,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (next) ChevronGlyph(Modifier.size(16.dp), tint)
        else if (active) Icon(Icons.Filled.Check, "已开启", Modifier.size(16.dp), tint)
    }
}

@Composable
internal fun MenuBack(title: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 40.dp).clip(RoundedCornerShape(8.dp))
        .clickable(role = Role.Button, onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Icon(Icons.AutoMirrored.Filled.ArrowBack, "返回上一级", Modifier.size(16.dp), PlayerHudColors.primary)
        Spacer(Modifier.width(8.dp))
        Text(title, color = PlayerHudColors.primary, style = AppTextStyles.controlLabel)
    }
}

@Composable
internal fun PlayerDrawer(
    title: String,
    modifier: Modifier,
    onClose: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        // long：360dp 作为最大宽度而非固定宽度，窄屏和挖孔留白后仍能完整展示关闭按钮。
        modifier.widthIn(max = 360.dp).fillMaxWidth().fillMaxHeight().clip(shape).background(Color(0xFF191D24))
            .border(1.dp, Color.White.copy(.18f), shape)
            // long：侧栏空白处拦住触摸，只有点面板外或关闭按钮才退出。
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } }
            .padding(horizontal = 12.dp),
    ) {
        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(start = 8.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = PlayerHudColors.primary, style = AppTextStyles.pageTitle,
                modifier = Modifier.weight(1f))
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, "关闭$title", Modifier.size(20.dp), tint = PlayerHudColors.secondary)
            }
        }
        content()
    }
}

internal fun queueTitle(episode: EmbyItem): String {
    val label = episode.episodeLabel ?: episode.indexNumber?.let { "E$it" }
    return listOfNotNull(label, episode.name.takeIf { it.isNotBlank() && it != label })
        .joinToString(" · ").ifEmpty { "未命名剧集" }
}

@Composable
internal fun EpisodeQueuePanel(
    episodes: List<EmbyItem>,
    currentEpisodeId: String,
    positionMs: Long,
    durationMs: Long,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    modifier: Modifier,
    artwork: (EmbyItem) -> String?,
    onClose: () -> Unit,
    onSelect: (EmbyItem) -> Unit,
) {
    PlayerDrawer("播放列表", modifier, onClose) {
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                LoadingIndicator(color = PlayerHudColors.primary)
            }
            error != null || episodes.isEmpty() -> Column(Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Text(if (error == null) "暂无可播放剧集" else "播放列表读取失败", color = PlayerHudColors.secondary)
                TextButton(onClick = onRetry) { Text("重试", color = PlayerHudColors.primary) }
            }
            else -> key(currentEpisodeId) {
                // long：标题固定在列表外，首次布局直接定位当前集，进度刷新不打断手动翻集。
                val initial = remember(episodes) { episodes.indexOfFirst { it.id == currentEpisodeId }.coerceAtLeast(0) }
                LazyColumn(state = rememberLazyListState(initialFirstVisibleItemIndex = initial),
                    verticalArrangement = Arrangement.spacedBy(2.dp), contentPadding = PaddingValues(bottom = 8.dp)) {
                    items(episodes, key = { it.id }) { episode ->
                        val current = episode.id == currentEpisodeId
                        val duration = if (current && durationMs > 0) durationMs else (episode.runTimeTicks ?: 0L) / 10_000L
                        val progress = if (current && duration > 0) {
                            (positionMs.toFloat() / duration).coerceIn(0f, 1f)
                        } else progressFraction(episode) ?: 0f
                        val url = remember(episode) { artwork(episode) }
                        val rowShape = RoundedCornerShape(10.dp)
                        Row(
                            Modifier.fillMaxWidth().clip(rowShape)
                                // long：当前集用更实的底色和描边双重标识，长列表中不依赖细微颜色差辨认。
                                .background(if (current) Color.White.copy(alpha = .18f) else Color.Transparent)
                                .border(
                                    width = if (current) 1.dp else 0.dp,
                                    color = if (current) PlayerHudColors.primary.copy(alpha = .42f) else Color.Transparent,
                                    shape = rowShape,
                                )
                                .selectable(current, role = Role.Button) { if (current) onClose() else onSelect(episode) }
                                .semantics { if (current) stateDescription = "正在播放" }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(Modifier.size(96.dp, 54.dp).clip(RoundedCornerShape(9.dp)).background(Color.Black.copy(.32f))) {
                                if (url != null) LoadingArtwork(model = url, contentDescription = null,
                                    contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                else PlayGlyph(Modifier.align(Alignment.Center).size(16.dp), PlayerHudColors.secondary)
                                if (episode.userData?.played == true) {
                                    Icon(Icons.Filled.CheckCircle, "已看", Modifier.align(Alignment.TopEnd)
                                        .padding(4.dp).size(18.dp), tint = PlayerHudColors.primary)
                                }
                                if (progress > 0) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth()
                                    .height(3.dp).background(Color.White.copy(.28f))) {
                                    Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(Color.White))
                                }
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (current) {
                                        PlayGlyph(Modifier.size(12.dp), tint = PlayerHudColors.primary)
                                        Spacer(Modifier.width(4.dp))
                                    }
                                    Text(queueTitle(episode), modifier = Modifier.weight(1f), style = AppTextStyles.cardTitle,
                                        color = PlayerHudColors.primary, maxLines = 2, overflow = TextOverflow.Ellipsis)
                                }
                                if (current) Text("正在播放", style = AppTextStyles.metadata,
                                    color = PlayerHudColors.primary.copy(alpha = .82f), maxLines = 1)
                                if (duration > 0) Text(formatClock(duration), style = AppTextStyles.playerTime,
                                    color = PlayerHudColors.secondary)
                            }
                        }
                    }
                }
            }
        }
    }
}
