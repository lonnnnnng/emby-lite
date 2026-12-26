package com.yellowgm.emby.ui.player

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.yellowgm.emby.data.PlaybackPlan
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.SubtitleAppearance
import com.yellowgm.emby.data.SubtitleStyle
import com.yellowgm.emby.ui.theme.AppTextStyles
import kotlin.math.roundToInt

@Composable
private fun DrawerChoice(label: String, current: String, choices: List<String>, onChoose: (Int) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = AppTextStyles.supporting, color = PlayerHudColors.primary, modifier = Modifier.weight(.42f))
        Box(Modifier.weight(.58f)) {
            val shape = RoundedCornerShape(16.dp)
            Row(Modifier.fillMaxWidth().clip(shape).background(Color.White.copy(.05f))
                .border(1.dp, Color.White.copy(.10f), shape)
                .clickable(role = Role.Button) { expanded = true }.padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(current, Modifier.weight(1f), style = AppTextStyles.playerSecondary, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis)
                ChevronGlyph(Modifier.size(14.dp).rotate(90f), PlayerHudColors.secondary)
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false },
                containerColor = PlayerHudColors.panel, modifier = Modifier.width(194.dp).heightIn(max = 280.dp)) {
                choices.forEachIndexed { index, name ->
                    MenuChoice(name, current == name) {
                        expanded = false
                        onChoose(index)
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DrawerSlider(label: String, value: Int, range: IntRange, onCommit: (Int) -> Unit) {
    // long：拖动时只更新预览数值，松手后再写入偏好，避免频繁落盘和重排字幕。
    var draft by remember(value) { mutableIntStateOf(value.coerceIn(range)) }
    Row(Modifier.padding(top = 6.dp)) {
        Text(label, Modifier.weight(1f), style = AppTextStyles.supporting, color = Color.White)
        Text("$draft%", style = AppTextStyles.supporting, color = PlayerHudColors.secondary)
    }
    Slider(value = draft.toFloat(), valueRange = range.first.toFloat()..range.last.toFloat(),
        onValueChange = { draft = it.roundToInt() }, onValueChangeFinished = { onCommit(draft) },
        modifier = Modifier.semantics { contentDescription = label },
        // long：滑杆保留标准触控和无障碍行为，视觉轨道缩细，避免遮挡上下两项的数值。
        thumb = { Box(Modifier.size(16.dp).background(Color.White, CircleShape)) },
        track = {
            val fraction = (draft - range.first).toFloat() / (range.last - range.first)
            Box(Modifier.fillMaxWidth().height(4.dp).background(Color.White.copy(.16f), CircleShape)) {
                Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().background(Color.White, CircleShape))
            }
        },
    )
}

@Composable
internal fun SubtitleSettingsDrawer(
    modifier: Modifier,
    plan: PlaybackPlan,
    prefs: PlaybackPrefs,
    font: SubtitleFontPicker,
    delayMs: Int,
    onDelay: (Int) -> Unit,
    onPrefs: ((PlaybackPrefs) -> PlaybackPrefs) -> Unit,
    onClose: () -> Unit,
) {
    val style = prefs.options.subtitles
    fun appearance(transform: (SubtitleAppearance) -> SubtitleAppearance) {
        onPrefs { it.copy(options = it.options.copy(subtitles = transform(it.options.subtitles))) }
    }
    PlayerDrawer("字幕设置", modifier, onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("字幕同步", Modifier.weight(1f), color = Color.White, style = AppTextStyles.supporting)
                Box(Modifier.widthIn(max = 174.dp).weight(1.8f)) { SyncControls("字幕同步", delayMs, onDelay) }
                IconButton(onClick = { onDelay(0) }, enabled = delayMs != 0) {
                    Icon(Icons.Filled.Refresh, "重置字幕同步", Modifier.size(20.dp),
                        tint = Color.White.copy(if (delayMs != 0) .85f else .32f))
                }
            }
            DrawerChoice("字幕字体", if (font.loading) "正在读取…" else style.fontName ?: "系统默认",
                if (style.fontUri == null) listOf("选择字体文件") else listOf("选择字体文件", "恢复系统字体")) {
                if (!font.loading) { if (it == 0) font.choose() else font.reset() }
            }
            DrawerSlider("字幕大小", style.scalePercent, 60..200) { value -> appearance { it.copy(scalePercent = value) } }
            DrawerSlider("字幕底部间距", style.bottomPaddingPercent, 0..50) { value ->
                appearance { it.copy(bottomPaddingPercent = value) }
            }
            DrawerChoice("字幕样式", style.style.title, SubtitleStyle.entries.map { it.title }) { index ->
                appearance { it.copy(style = SubtitleStyle.entries[index]) }
            }
            val languages = (listOf(prefs.subtitleLanguage) + plan.subtitleTracks.mapNotNull { it.language })
                .filter { it.isNotBlank() }.distinctBy { it.lowercase() }
            DrawerChoice("首选语言", prefs.subtitleLanguage.ifBlank { "自动" }, listOf("自动") + languages) { index ->
                onPrefs { it.copy(subtitleLanguage = languages.getOrNull(index - 1).orEmpty()) }
            }
        }
    }
}

@Composable
private fun SkipSwitch(title: String, checked: Boolean, onCheck: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(checked, role = Role.Switch, onValueChange = onCheck),
        verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = AppTextStyles.supporting, color = Color.White, modifier = Modifier.weight(1f))
        Box(Modifier.size(42.dp, 24.dp).clip(CircleShape).background(Color.White.copy(if (checked) .95f else .12f))
            .padding(4.dp), contentAlignment = if (checked) Alignment.CenterEnd else Alignment.CenterStart) {
            Box(Modifier.size(16.dp).background(if (checked) PlayerHudColors.panel else Color.White, CircleShape))
        }
    }
}

@Composable
internal fun SkipSettingsDrawer(
    modifier: Modifier,
    prefs: PlaybackPrefs,
    onPrefs: ((PlaybackPrefs) -> PlaybackPrefs) -> Unit,
    onClose: () -> Unit,
) {
    PlayerDrawer("跳过片头/片尾", modifier, onClose) {
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 8.dp)) {
            val auto = prefs.options.autoSkipIntro
            val enabled = prefs.skipIntro || auto
            SkipSwitch("跳过片头", enabled) { checked ->
                onPrefs { it.copy(skipIntro = checked, options = it.options.copy(autoSkipIntro = false)) }
            }
            SkipSwitch("自动跳过片尾", prefs.options.autoSkipCredits) { checked ->
                onPrefs { it.copy(options = it.options.copy(autoSkipCredits = checked)) }
            }
            DrawerChoice("片头跳过模式", if (auto) "自动跳过" else "显示按钮", listOf("显示按钮", "自动跳过")) { index ->
                onPrefs { it.copy(skipIntro = index == 0, options = it.options.copy(autoSkipIntro = index == 1)) }
            }
            Text("自动跳过仅在服务器提供有效时间标记时生效。", color = PlayerHudColors.secondary,
                style = AppTextStyles.playerSecondary, modifier = Modifier.padding(vertical = 8.dp))
        }
    }
}
