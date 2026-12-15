package com.yellowgm.emby.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.common.*
import com.yellowgm.emby.ui.theme.Appearance
import com.yellowgm.emby.ui.theme.LocalAppearance
import kotlinx.coroutines.launch

internal enum class SettingsPage(val route: String, val title: String) {
    LIBRARIES("settings/libraries", "媒体库"),
    PLAYER("settings/player", "播放器"),
    QUALITY("settings/quality", "流媒体与画质"),
}

@Composable
internal fun SettingsScreen(
    repository: EmbyRepository,
    page: SettingsPage? = null,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit = {},
    onServers: () -> Unit = {},
) {
    Scaffold(
        topBar = { HillsTopBar(page?.title ?: "设置", onBack.takeIf { page != null }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = if (page == null) 96.dp else 24.dp),
        ) {
            when (page) {
                null -> SettingsIndex(repository, onOpen, onServers)
                SettingsPage.LIBRARIES -> HomeOptions(repository)
                SettingsPage.PLAYER -> PlaybackOptions(repository)
                SettingsPage.QUALITY -> QualityOptions(repository)
            }
        }
    }
}

@Composable
private fun SettingsIndex(repository: EmbyRepository, onOpen: (SettingsPage) -> Unit, onServers: () -> Unit) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accounts by repository.accounts.collectAsStateWithLifecycle()
    val account = accounts.firstOrNull { it.isActiveFor(session) }
    val appearance = LocalAppearance.current
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    Spacer(Modifier.height(10.dp))
    HillsGroup {
        SettingsLink(Icons.Outlined.AccountCircle, "账号",
            listOfNotNull(account?.displayName ?: session?.userName, session?.serverName).joinToString(" · "), onServers)
    }
    HillsSectionTitle("通用")
    HillsGroup {
        HillsChoiceRow("主题模式", appearance.mode.title, Appearance.entries.map { it.title },
            leading = { AppearanceGlyph() }) { appearance.select(Appearance.entries[it]) }
        HillsDivider()
        SettingsLink(Icons.Outlined.List, SettingsPage.LIBRARIES.title) { onOpen(SettingsPage.LIBRARIES) }
    }
    HillsSectionTitle("播放")
    HillsGroup {
        SettingsLink(Icons.Outlined.PlayArrow, SettingsPage.PLAYER.title) { onOpen(SettingsPage.PLAYER) }
        HillsDivider()
        SettingsLink(Icons.Outlined.Settings, SettingsPage.QUALITY.title) { onOpen(SettingsPage.QUALITY) }
    }
    HillsSectionTitle("关于")
    HillsGroup {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Info, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Text("Emby Lite", Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text("v$version", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun SettingsLink(icon: ImageVector, title: String, subtitle: String? = null, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = if (subtitle == null) 56.dp else 68.dp).padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, null, Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, maxLines = 2,
                overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        HillsChevron()
    }
}

@Composable
private fun HomeOptions(repository: EmbyRepository) {
    val session by repository.session.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var layout by remember(session?.userId, session?.serverUrl) { mutableStateOf<EmbyRepository.HomeLayout?>(null) }
    LaunchedEffect(session?.serverUrl, session?.userId) { layout = repository.homeLayout() }
    HillsSectionTitle("首页显示")
    val current = layout
    if (current == null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        return
    }
    fun update(next: EmbyRepository.HomeLayout) {
        layout = next
        scope.launch { repository.saveHomeLayout(next) }
    }
    HillsGroup {
        HillsToggleRow("继续观看", current.showResume) { update(current.copy(showResume = it)) }
        HillsDivider()
        HillsToggleRow("接下来看", current.showNextUp) { update(current.copy(showNextUp = it)) }
        HillsDivider()
        HillsToggleRow("我的媒体库", current.showLibraries) { update(current.copy(showLibraries = it)) }
        HillsDivider()
        HillsToggleRow("分库预览", current.showLatest) { update(current.copy(showLatest = it)) }
    }
}

@Composable
private fun PlaybackOptions(repository: EmbyRepository) {
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val orientations = listOf("跟随视频", "始终横屏", "始终竖屏")
    val speeds = listOf(1.5f, 2f, 3f)
    HillsSectionTitle("画面")
    HillsGroup {
        HillsChoiceRow("屏幕方向", orientations[prefs.orientationMode.coerceIn(orientations.indices)], orientations) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(orientationMode = index) } }
        }
    }
    HillsSectionTitle("倍速与手势")
    HillsGroup {
        HillsChoiceRow("长按倍速", "${prefs.longPressSpeed}x", speeds.map { "${it}x" }) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(longPressSpeed = speeds[index]) } }
        }
        HillsDivider()
        HillsToggleRow("记住上次倍速", prefs.rememberSpeed, "上次播放 · ${prefs.lastSpeed}x") { enabled ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(rememberSpeed = enabled) } }
        }
    }
}

@Composable
private fun QualityOptions(repository: EmbyRepository) {
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val autoTranscode by repository.autoTranscode.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val modes = listOf("自动", "优先直连", "始终转码")
    val bitrates = listOf(0, 8, 20, 50, 120, 200)
    val heights = listOf(0, 1080, 720)
    fun bitrate(mbps: Int) = if (mbps == 0) "不限制" else "$mbps Mbps"
    fun quality(height: Int) = if (height == 0) "原画" else "${height}p"
    HillsSectionTitle("播放方式")
    HillsGroup {
        HillsChoiceRow("播放策略", modes[prefs.transcodeMode.coerceIn(modes.indices)], modes) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(transcodeMode = index) } }
        }
        // long：只有自动策略读取原有转码开关。强制直连或转码时隐藏它，保留用户切回自动时的偏好。
        if (prefs.transcodeMode == 0) {
            HillsDivider()
            HillsToggleRow("始终转码播放", autoTranscode) { scope.launch { repository.setAutoTranscode(it) } }
        }
    }
    HillsSectionTitle("转码画质")
    HillsGroup {
        HillsChoiceRow("最大码率", bitrate(prefs.maxBitrateMbps), bitrates.map(::bitrate)) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(maxBitrateMbps = bitrates[index]) } }
        }
        HillsDivider()
        HillsChoiceRow("画质上限", quality(prefs.preferredHeight), heights.map(::quality)) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(preferredHeight = heights[index]) } }
        }
    }
}
