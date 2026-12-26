package com.yellowgm.emby.ui.settings

import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.net.toUri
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.yellowgm.emby.data.ChapterVisibility
import com.yellowgm.emby.data.DecoderPreference
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.GitHubReleaseChecker
import com.yellowgm.emby.data.EpisodeArtwork
import com.yellowgm.emby.data.EpisodeDestination
import com.yellowgm.emby.data.ImageQuality
import com.yellowgm.emby.data.HomeCarouselSource
import com.yellowgm.emby.data.MediaPreferences
import com.yellowgm.emby.data.PlayerControlPreferences
import com.yellowgm.emby.data.PlaybackOrientation
import com.yellowgm.emby.data.PlaybackPrefs
import com.yellowgm.emby.data.StartupPage
import com.yellowgm.emby.data.VersionPreference
import com.yellowgm.emby.data.preferredLanguageTrack
import com.yellowgm.emby.data.seekStepOptions
import com.yellowgm.emby.data.isVersionNewer
import com.yellowgm.emby.ui.common.*
import com.yellowgm.emby.ui.player.ExportPlaybackDiagnostics
import com.yellowgm.emby.ui.player.PlaybackDiagnostics
import com.yellowgm.emby.ui.player.PlaybackStreamCache
import com.yellowgm.emby.ui.theme.Appearance
import com.yellowgm.emby.ui.theme.BackgroundStyle
import com.yellowgm.emby.ui.theme.LocalAppearance
import com.yellowgm.emby.ui.theme.PageTransition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal enum class SettingsPage(val route: String, val title: String) {
    THEME("settings/theme", "主题"),
    LIBRARIES("settings/libraries", "媒体库"),
    INTERACTION("settings/interaction", "交互"),
    PLAYER("settings/player", "播放器"),
    EXO_PLAYER("settings/exo-player", "Exo 播放器设置"),
    QUALITY("settings/quality", "流媒体与画质"),
}

private sealed interface UpdateNotice {
    data class Available(val version: String) : UpdateNotice
    data class Current(val version: String) : UpdateNotice
    data class Failed(val message: String) : UpdateNotice
}

@Composable
internal fun SettingsScreen(
    repository: EmbyRepository,
    page: SettingsPage? = null,
    onBack: () -> Unit,
    onOpen: (SettingsPage) -> Unit = {},
    onOpenDownloads: () -> Unit = {},
) {
    Scaffold(
        topBar = { HillsTopBar(page?.title ?: "设置", onBack.takeIf { page != null }) },
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, bottom = if (page == null) 96.dp else 24.dp),
        ) {
            when (page) {
                null -> SettingsIndex(repository, onOpen, onOpenDownloads)
                SettingsPage.THEME -> ThemeOptions()
                SettingsPage.LIBRARIES -> MediaOptions(repository)
                SettingsPage.INTERACTION -> InteractionOptions(repository)
                SettingsPage.PLAYER -> PlaybackOptions(repository) { onOpen(SettingsPage.EXO_PLAYER) }
                SettingsPage.EXO_PLAYER -> ExoPlayerOptions(repository)
                SettingsPage.QUALITY -> QualityOptions(repository)
            }
        }
    }
}

@Composable
private fun SettingsIndex(
    repository: EmbyRepository,
    onOpen: (SettingsPage) -> Unit,
    onOpenDownloads: () -> Unit,
) {
    val context = LocalContext.current
    val version = remember(context) {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    val scope = rememberCoroutineScope()
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateNotice by remember { mutableStateOf<UpdateNotice?>(null) }

    fun checkForUpdates() {
        if (checkingUpdate) return
        checkingUpdate = true
        scope.launch {
            try {
                val latest = repository.latestAppRelease()
                updateNotice = if (isVersionNewer(latest.tagName, version)) {
                    UpdateNotice.Available(latest.tagName)
                } else {
                    UpdateNotice.Current(version)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                updateNotice = UpdateNotice.Failed(failure.message ?: "无法连接 GitHub")
            } finally {
                checkingUpdate = false
            }
        }
    }

    Spacer(Modifier.height(10.dp))
    HillsSectionTitle("通用")
    HillsGroup {
        SettingsLink(Icons.Outlined.Palette, SettingsPage.THEME.title) { onOpen(SettingsPage.THEME) }
        HillsDivider()
        SettingsLink(Icons.Outlined.VideoLibrary, SettingsPage.LIBRARIES.title) { onOpen(SettingsPage.LIBRARIES) }
        HillsDivider()
        SettingsLink(Icons.Outlined.Download, "下载", onClick = onOpenDownloads)
    }
    HillsSectionTitle("播放器")
    HillsGroup {
        SettingsLink(Icons.Outlined.TouchApp, SettingsPage.INTERACTION.title) { onOpen(SettingsPage.INTERACTION) }
        HillsDivider()
        SettingsLink(Icons.Outlined.PlayCircleOutline, SettingsPage.PLAYER.title) { onOpen(SettingsPage.PLAYER) }
        HillsDivider()
        SettingsLink(Icons.Outlined.HighQuality, SettingsPage.QUALITY.title) { onOpen(SettingsPage.QUALITY) }
    }
    HillsSectionTitle("关于")
    HillsGroup {
        Row(
            Modifier.fillMaxWidth().clickable(enabled = !checkingUpdate, role = Role.Button) { checkForUpdates() }
                .heightIn(min = 64.dp).padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Outlined.Info, null, Modifier.size(20.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Emby Lite", style = MaterialTheme.typography.bodyLarge)
                Text("v$version", style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (checkingUpdate) {
                LoadingIndicator(size = 20.dp)
            } else {
                Text("检查更新", style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(8.dp))
                HillsChevron()
            }
        }
    }

    updateNotice?.let { notice ->
        val available = notice as? UpdateNotice.Available
        AlertDialog(
            onDismissRequest = { updateNotice = null },
            title = {
                Text(when (notice) {
                    is UpdateNotice.Available -> "发现新版本"
                    is UpdateNotice.Current -> "已经是最新版本"
                    is UpdateNotice.Failed -> "检查更新失败"
                })
            },
            text = {
                Text(when (notice) {
                    is UpdateNotice.Available -> "当前版本 v$version，最新版本 ${notice.version}。"
                    is UpdateNotice.Current -> "当前版本 v${notice.version} 已经是最新版本。"
                    is UpdateNotice.Failed -> notice.message
                })
            },
            confirmButton = {
                TextButton(onClick = {
                    if (available == null) {
                        updateNotice = null
                    } else {
                        try {
                            context.startActivity(Intent(
                                Intent.ACTION_VIEW,
                                GitHubReleaseChecker.RELEASES_PAGE.toUri(),
                            ))
                            updateNotice = null
                        } catch (_: ActivityNotFoundException) {
                            updateNotice = UpdateNotice.Failed("没有可用的应用打开 GitHub 下载页面")
                        }
                    }
                }) { Text(if (available != null) "前往 GitHub 下载" else "知道了") }
            },
            dismissButton = {
                if (available != null) TextButton(onClick = { updateNotice = null }) { Text("稍后") }
            },
        )
    }
}

@Composable
private fun ThemeOptions() {
    val appearance = LocalAppearance.current
    Spacer(Modifier.height(10.dp))
    HillsGroup {
        HillsChoiceRow("主题模式", appearance.mode.title, Appearance.entries.map { it.title },
            leading = { AppearanceGlyph() }) { appearance.select(Appearance.entries[it]) }
        HillsDivider()
        HillsChoiceRow("背景样式", appearance.background.title, BackgroundStyle.entries.map { it.title }) {
            appearance.selectBackground(BackgroundStyle.entries[it])
        }
        HillsDivider()
        HillsChoiceRow("页面转场", appearance.transition.title, PageTransition.entries.map { it.title }) {
            appearance.selectTransition(PageTransition.entries[it])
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
            if (subtitle != null) Text(
                subtitle,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        HillsChevron()
    }
}

@Composable
private fun HomeOptions(repository: EmbyRepository) {
    val session by repository.session.collectAsStateWithLifecycle()
    val accountId = repository.currentAccountId()
    val layout = remember(repository, accountId) { repository.homeLayoutState(accountId) }
    val current by layout.collectAsStateWithLifecycle()
    // long：固定设置行始终显示本地值，首次迁移旧版服务器偏好只在后台进行，避免进入页面时闪动或改变高度。
    LaunchedEffect(repository, accountId, session?.serverUrl) { repository.homeLayout() }
    HillsSectionTitle("首页显示")
    HillsGroup {
        HillsToggleRow("继续观看", current.showResume) { enabled ->
            repository.updateHomeLayout { it.copy(showResume = enabled) }
        }
        HillsDivider()
        HillsToggleRow("接下来看", current.showNextUp) { enabled ->
            repository.updateHomeLayout { it.copy(showNextUp = enabled) }
        }
        HillsDivider()
        HillsToggleRow("我的媒体库", current.showLibraries) { enabled ->
            repository.updateHomeLayout { it.copy(showLibraries = enabled) }
        }
        HillsDivider()
        HillsToggleRow("分库预览", current.showLatest) { enabled ->
            repository.updateHomeLayout { it.copy(showLatest = enabled) }
        }
        if (session != null) {
            var showLibraries by remember(session) { mutableStateOf(false) }
            HillsDivider()
            SettingsLink(Icons.Outlined.VideoLibrary, "首页媒体库", "调整快捷入口和分库预览的顺序与显隐") { showLibraries = true }
            if (showLibraries) {
                val active = session ?: return@HillsGroup
                val activeAccountId = accountId ?: return@HillsGroup
                HomeLibraryDialog(repository, active, activeAccountId) { showLibraries = false }
            }
        }
    }
}

@Composable
private fun MediaOptions(repository: EmbyRepository) {
    val prefs by repository.mediaPreferences.collectAsStateWithLifecycle()
    val session by repository.session.collectAsStateWithLifecycle()
    val accountId = remember(session) { repository.currentAccountId() }
    fun update(transform: (MediaPreferences) -> MediaPreferences) = repository.updateMediaPreferences(transform)

    HillsSectionTitle("首页与启动")
    HillsGroup {
        HillsChoiceRow("App 启动时打开", prefs.startupPage.title, StartupPage.entries.map { it.title }) { index ->
            update { it.copy(startupPage = StartupPage.entries[index]) }
        }
        HillsDivider()
        HillsToggleRow("记忆媒体库浏览状态", prefs.rememberLibraryView, "恢复各媒体库上次使用的排序和筛选") { enabled ->
            update { it.copy(rememberLibraryView = enabled) }
        }
        HillsDivider()
        HillsToggleRow("显示首页头图", prefs.showHomeArtwork) { enabled -> update { it.copy(showHomeArtwork = enabled) } }
        if (prefs.showHomeArtwork) {
            HillsDivider()
            HillsChoiceRow("轮播内容来源", prefs.homeCarouselSource.title, HomeCarouselSource.entries.map { it.title }) { index ->
                update { it.copy(homeCarouselSource = HomeCarouselSource.entries[index]) }
            }
        }
        HillsDivider()
        HillsChoiceRow("竖屏首页头图", if (prefs.homeLandscapeArtInPortrait) "背景图" else "海报", listOf("海报", "背景图")) { index ->
            update { it.copy(homeLandscapeArtInPortrait = index == 1) }
        }
    }
    HomeOptions(repository)
    HillsSectionTitle("海报与详情")
    val scales = (7..15).map { it / 10f }
    HillsGroup {
        HillsToggleRow("显示评分", prefs.showPosterRating) { enabled -> update { it.copy(showPosterRating = enabled) } }
        HillsDivider()
        HillsToggleRow("隐藏未观看集数", prefs.hideUnplayedCount) { enabled -> update { it.copy(hideUnplayedCount = enabled) } }
        HillsDivider()
        HillsChoiceRow("海报缩放倍率", "${prefs.posterSizeMultiplier}x", scales.map { "${it}x" }) { index ->
            update { it.copy(posterScale = scales[index]) }
        }
        HillsDivider()
        HillsChoiceRow("剧集海报点击去向", prefs.episodeDestination.title, EpisodeDestination.entries.map { it.title }) { index ->
            update { it.copy(episodeDestination = EpisodeDestination.entries[index]) }
        }
        HillsDivider()
        HillsChoiceRow("单集详情头图来源", prefs.episodeArtwork.title, EpisodeArtwork.entries.map { it.title }) { index ->
            update { it.copy(episodeArtwork = EpisodeArtwork.entries[index]) }
        }
        HillsDivider()
        HillsChoiceRow("详情页标题样式", if (prefs.preferTitleLogo) "优先显示 Logo" else "仅文字标题",
            listOf("优先显示 Logo", "仅文字标题")) { index -> update { it.copy(preferTitleLogo = index == 0) } }
        HillsDivider()
        HillsChoiceRow("详情页图片类型", if (prefs.detailUsePoster) "海报" else "背景图", listOf("背景图", "海报")) { index ->
            update { it.copy(detailUsePoster = index == 1) }
        }
        HillsDivider()
        HillsToggleRow("显示当前版本与轨道", prefs.showCurrentVersionAndTracks,
            "开启后详情页将列出当前版本、音频和字幕") { enabled ->
            update { it.copy(showCurrentVersionAndTracks = enabled) }
        }
        HillsDivider()
        HillsToggleRow("隐藏详情页相册", prefs.hideDetailGallery) { enabled -> update { it.copy(hideDetailGallery = enabled) } }
        HillsDivider()
        HillsChoiceRow("图片质量", prefs.imageQuality.title, ImageQuality.entries.map { it.title }) { index ->
            update { it.copy(imageQuality = ImageQuality.entries[index]) }
        }
    }
    HillsSectionTitle("搜索")
    HillsGroup {
        HillsToggleRow("显示画质标签", prefs.showSearchQuality, "显示服务器提供的分辨率、HDR 和码率") { enabled ->
            update { it.copy(showSearchQuality = enabled) }
        }
        HillsDivider()
        HillsToggleRow("开启搜索历史记录", prefs.searchHistoryEnabled) { enabled -> update { it.copy(searchHistoryEnabled = enabled) } }
        if (accountId != null) {
            HillsDivider()
            SettingsLink(Icons.Outlined.Delete, "清空搜索历史") { repository.clearSearchHistory(accountId) }
        }
    }
    HillsSectionTitle("缓存")
    MediaCacheOptions(repository, prefs)
}

@Composable
private fun InteractionOptions(repository: EmbyRepository) {
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val controls = prefs.controls
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val supportsPip = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_PICTURE_IN_PICTURE)
    }
    fun update(transform: (PlayerControlPreferences) -> PlayerControlPreferences) {
        scope.launch { repository.updatePlaybackPrefs { it.copy(controls = transform(it.controls)) } }
    }
    HillsSectionTitle("播放控制")
    HillsGroup {
        HillsToggleRow("双击中央暂停／继续", controls.doubleTapPlayPause) { enabled -> update { it.copy(doubleTapPlayPause = enabled) } }
        HillsDivider()
        HillsToggleRow("双击两侧快退／快进", controls.doubleTapSeek) { enabled -> update { it.copy(doubleTapSeek = enabled) } }
        HillsDivider()
        val steps = seekStepOptions.map { "$it 秒" }
        HillsChoiceRow("快退时间", "${controls.rewindSeconds} 秒", steps) { index ->
            update { it.copy(rewindSeconds = seekStepOptions[index]) }
        }
        HillsDivider()
        HillsChoiceRow("快进时间", "${controls.forwardSeconds} 秒", steps) { index ->
            update { it.copy(forwardSeconds = seekStepOptions[index]) }
        }
        HillsDivider()
        HillsToggleRow("显示中央播放／暂停按钮", controls.showCenterButton) { enabled -> update { it.copy(showCenterButton = enabled) } }
        HillsDivider()
        HillsToggleRow("显示两侧快退／快进按钮", controls.showSideButtons) { enabled -> update { it.copy(showSideButtons = enabled) } }
        HillsDivider()
        val leaveActions = listOf("暂停播放", "后台继续播放") + if (supportsPip) listOf("进入画中画") else emptyList()
        val currentAction = when {
            controls.backgroundAudioOnly -> "后台仅音频播放"
            controls.backgroundPlayback -> "后台继续播放"
            supportsPip && controls.autoPictureInPicture -> "进入画中画"
            else -> "暂停播放"
        }
        val availableLeaveActions = leaveActions + "后台仅音频播放"
        HillsChoiceRow("返回桌面时", currentAction, availableLeaveActions) { index ->
            val action = availableLeaveActions[index]
            update {
                it.copy(
                    backgroundPlayback = action == "后台继续播放",
                    backgroundAudioOnly = action == "后台仅音频播放",
                    autoPictureInPicture = action == "进入画中画",
                )
            }
        }
        HillsDivider()
        HillsToggleRow("启用 MediaSession", controls.mediaSessionEnabled,
            "允许锁屏媒体控件和蓝牙耳机按键控制播放") { enabled ->
            update { it.copy(mediaSessionEnabled = enabled) }
        }
        HillsDivider()
        HillsToggleRow("后台仅音频播放", controls.backgroundAudioOnly,
            "离开应用后请求低码率 HLS 音频流；服务器不支持时自动兼容播放") { enabled ->
            // long：独立开关只覆盖运行时后台行为，关闭时保留用户原先的返回桌面偏好。
            update { it.copy(backgroundAudioOnly = enabled) }
        }
        HillsDivider()
        val audioBitrates = listOf(64, 96, 128, 192)
        HillsChoiceRow("后台音频码率", "${controls.backgroundAudioBitrateKbps} kbps",
            audioBitrates.map { "$it kbps" }) { index ->
            update { it.copy(backgroundAudioBitrateKbps = audioBitrates[index]) }
        }
        HillsDivider()
        HillsToggleRow("锁屏后台继续播放", controls.continueOnLockScreen,
            "熄灭屏幕后保持播放，锁屏媒体卡片仍可控制") { enabled ->
            update { it.copy(continueOnLockScreen = enabled) }
        }
        HillsDivider()
        SettingsLink(Icons.Outlined.BatteryChargingFull, "省电策略",
            "打开系统电池优化设置，为本应用选择不受限制") {
            val power = context.getSystemService(PowerManager::class.java)
            val intent = if (power?.isIgnoringBatteryOptimizations(context.packageName) == true) {
                Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
            } else {
                Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS).setData(
                    "package:${context.packageName}".toUri(),
                )
            }
            runCatching { context.startActivity(intent) }
                .onFailure { Toast.makeText(context, "系统不允许打开省电策略设置", Toast.LENGTH_SHORT).show() }
        }
        HillsDivider()
        SettingsLink(Icons.Outlined.NotificationsActive, "通知设置", "管理播放通知和锁屏媒体卡片") {
            val intent = Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            runCatching { context.startActivity(intent) }
                .onFailure { Toast.makeText(context, "系统不允许打开通知设置", Toast.LENGTH_SHORT).show() }
        }
    }
    HillsSectionTitle("长按倍速")
    HillsGroup {
        HillsToggleRow("开启长按倍速播放", controls.longPressEnabled) { enabled -> update { it.copy(longPressEnabled = enabled) } }
        HillsDivider()
        val speeds = listOf(1.5f, 2f, 3f)
        HillsChoiceRow("长按倍速", "${prefs.longPressSpeed}x", speeds.map { "${it}x" }) { index ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(longPressSpeed = speeds[index]) } }
        }
        HillsDivider()
        HillsToggleRow("长按时横滑调速", controls.adjustHoldSpeed, "向右加速，向左减速，松手恢复原速") { enabled ->
            update { it.copy(adjustHoldSpeed = enabled) }
        }
    }
    HillsSectionTitle("滑动手势")
    HillsGroup {
        HillsToggleRow("横滑调节进度", controls.seekGesture) { enabled -> update { it.copy(seekGesture = enabled) } }
        HillsDivider()
        HillsToggleRow("左侧竖滑调节亮度", controls.brightnessGesture) { enabled -> update { it.copy(brightnessGesture = enabled) } }
        HillsDivider()
        HillsToggleRow("右侧竖滑调节音量", controls.volumeGesture) { enabled -> update { it.copy(volumeGesture = enabled) } }
    }
    HillsSectionTitle("横屏状态栏")
    HillsGroup {
        HillsToggleRow("显示系统时间", controls.showStatusTime) { enabled -> update { it.copy(showStatusTime = enabled) } }
        HillsDivider()
        HillsToggleRow("显示缓冲速度", controls.showStatusSpeed) { enabled -> update { it.copy(showStatusSpeed = enabled) } }
        HillsDivider()
        HillsToggleRow("显示设备电量", controls.showStatusBattery) { enabled -> update { it.copy(showStatusBattery = enabled) } }
    }
}

@Composable
private fun PlaybackOptions(repository: EmbyRepository, onOpenExoSettings: () -> Unit) {
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    fun update(transform: (PlaybackPrefs) -> PlaybackPrefs) {
        scope.launch { repository.updatePlaybackPrefs(transform) }
    }
    val audio = listOf("" to "默认", "zh" to "中文", "en" to "英文", "ja" to "日文", "ko" to "韩文")
    val subtitle = listOf("" to "默认", "zh-Hans" to "简体中文", "zh-Hant" to "繁体中文") + audio.drop(2)
    HillsSectionTitle("语言")
    HillsGroup {
        LanguageChoice("首选音频语言", prefs.audioLanguage, audio) { value -> update { it.copy(audioLanguage = value) } }
        HillsDivider()
        LanguageChoice("首选字幕语言", prefs.subtitleLanguage, subtitle) { value -> update { it.copy(subtitleLanguage = value) } }
    }
    HillsSectionTitle("画面")
    HillsGroup {
        HillsChoiceRow("屏幕方向", PlaybackOrientation.fromId(prefs.orientationMode).title,
            PlaybackOrientation.entries.map { it.title }) { index ->
            update { it.copy(orientationMode = PlaybackOrientation.entries[index].id) }
        }
        HillsDivider()
        HillsChoiceRow("首选播放版本", prefs.options.versionPreference.title, VersionPreference.entries.map { it.title }) { index ->
            update { it.copy(options = it.options.copy(versionPreference = VersionPreference.entries[index])) }
        }
        HillsDivider()
        HillsChoiceRow("章节列表", prefs.options.chapterVisibility.title, ChapterVisibility.entries.map { it.title }) { index ->
            update { it.copy(options = it.options.copy(chapterVisibility = ChapterVisibility.entries[index])) }
        }
    }
    HillsSectionTitle("播放偏好")
    HillsGroup {
        HillsToggleRow("显示跳过片头按钮", prefs.skipIntro) { enabled -> update { it.copy(skipIntro = enabled) } }
        HillsDivider()
        HillsToggleRow("显示跳过片尾按钮", prefs.skipCredits, "需要服务器提供有效的片尾时间段") { enabled ->
            update { it.copy(skipCredits = enabled) }
        }
        HillsDivider()
        HillsToggleRow("自动跳过片头", prefs.options.autoSkipIntro, "需要服务器提供有效的片头时间段") { enabled ->
            update { it.copy(options = it.options.copy(autoSkipIntro = enabled)) }
        }
        HillsDivider()
        HillsToggleRow("自动跳过片尾", prefs.options.autoSkipCredits, "需要服务器提供有效的片尾时间段") { enabled ->
            update { it.copy(options = it.options.copy(autoSkipCredits = enabled)) }
        }
        HillsDivider()
        HillsToggleRow("预加载下一集", prefs.options.preloadNextEpisode, "临近片尾时预读下一集直连视频片段") { enabled ->
            update { it.copy(options = it.options.copy(preloadNextEpisode = enabled)) }
        }
        if (prefs.options.preloadNextEpisode) {
            ExoIntegerSlider(
                title = "预加载大小",
                detail = "只对同源直连资源生效，较大值会增加网络流量与本机缓存占用",
                selected = prefs.options.nextEpisodePreloadMb.coerceIn(2, 64),
                values = listOf(2, 4, 8, 16, 32, 64),
                displayValue = { "$it MB" },
            ) { size -> update { it.copy(options = it.options.copy(nextEpisodePreloadMb = size)) } }
        }
        HillsDivider()
        HillsToggleRow("进度缩略图", prefs.controls.showProgressThumbnails, "需要服务器提供视频预览图") { enabled ->
            update { it.copy(controls = it.controls.copy(showProgressThumbnails = enabled)) }
        }
        HillsDivider()
        HillsToggleRow("记忆亮度", prefs.controls.rememberBrightness) { enabled ->
            update { it.copy(controls = it.controls.copy(rememberBrightness = enabled)) }
        }
        HillsDivider()
        HillsToggleRow("记忆缩放模式", prefs.controls.rememberScaling) { enabled ->
            update { it.copy(controls = it.controls.copy(rememberScaling = enabled)) }
        }
        HillsDivider()
        HillsToggleRow("记住上次倍速", prefs.rememberSpeed, "上次播放 · ${prefs.lastSpeed}x") { enabled ->
            scope.launch { repository.updatePlaybackPrefs { it.copy(rememberSpeed = enabled) } }
        }
    }
    HillsSectionTitle("文字字幕")
    SubtitleAppearanceOptions(repository, prefs.options.subtitles)
    HillsSectionTitle("播放诊断")
    val diagnostics by PlaybackDiagnostics.latest.collectAsStateWithLifecycle()
    HillsGroup {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp)) {
            if (diagnostics == null) {
                Text("开始播放后可导出本次运行的最近一段诊断", Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            ExportPlaybackDiagnostics(diagnostics)
        }
    }
    HillsSectionTitle("Exo 播放器")
    HillsGroup {
        SettingsLink(Icons.Outlined.VideoSettings, "Exo 播放器设置", "解码模式、缓存时长和磁盘缓存") {
            onOpenExoSettings()
        }
    }
}

@Composable
private fun ExoPlayerOptions(repository: EmbyRepository) {
    val prefs by repository.playbackPrefs.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cachedBytes by remember(context) { mutableLongStateOf(0L) }
    var confirmClear by remember { mutableStateOf(false) }
    var clearing by remember { mutableStateOf(false) }

    fun updateOptions(transform: (com.yellowgm.emby.data.PlayerOptions) -> com.yellowgm.emby.data.PlayerOptions) {
        scope.launch { repository.updatePlaybackPrefs { it.copy(options = transform(it.options)) } }
    }

    LaunchedEffect(context) {
        cachedBytes = withContext(Dispatchers.IO) { PlaybackStreamCache.cachedBytes(context) }
    }

    Spacer(Modifier.height(10.dp))
    HillsSectionTitle("解码")
    HillsGroup {
        HillsChoiceRow(
            "视频解码模式",
            prefs.options.videoDecoderPreference.title,
            DecoderPreference.entries.map { it.title },
        ) { index -> updateOptions { it.copy(videoDecoderPreference = DecoderPreference.entries[index]) } }
        HillsDivider()
        HillsChoiceRow(
            "音频解码模式",
            prefs.options.audioDecoderPreference.title,
            DecoderPreference.entries.map { it.title },
        ) { index -> updateOptions { it.copy(audioDecoderPreference = DecoderPreference.entries[index]) } }
        Text(
            "硬解或软解不可用时，播放器仍会尝试设备支持的其他解码器。",
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }

    HillsSectionTitle("缓冲与缓存")
    HillsGroup {
        ExoIntegerSlider(
            title = "最大缓存大小（MB）",
            detail = if (prefs.options.bufferSizeMb > 400) {
                "超过 400 MB 属于实验设置，部分设备可能不稳定。低内存设备会自动限制实际值。"
            } else {
                "达到内存预算或时长上限后停止预读。低内存设备会自动限制实际值。"
            },
            selected = prefs.options.bufferSizeMb,
            values = listOf(50, 100, 150, 200, 250, 300, 350, 400, 500, 750, 1_024),
            displayValue = { "$it MB" },
        ) { size -> updateOptions { it.copy(bufferSizeMb = size) } }
        HillsDivider()
        ExoIntegerSlider(
            title = "最大缓存时长（秒）",
            detail = "达到缓存时长或内存预算后停止预读。低内存设备上限为 120 秒。",
            selected = prefs.options.bufferDurationSeconds,
            values = listOf(30, 60, 90, 120, 180, 240, 300, 420, 600),
            displayValue = { "$it 秒" },
        ) { duration -> updateOptions { it.copy(bufferDurationSeconds = duration) } }
        HillsDivider()
        ExoIntegerSlider(
            title = "最大磁盘缓存（GB）",
            detail = "0 表示关闭。仅缓存在线播放媒体，不影响已下载文件。容量变更在下一次播放时生效。",
            selected = prefs.options.diskCacheSizeGb,
            values = listOf(0, 1, 2, 4, 8, 16),
            displayValue = { if (it == 0) "关闭" else "$it GB" },
        ) { size -> updateOptions { it.copy(diskCacheSizeGb = size) } }
        HillsDivider()
        HillsToggleRow(
            "播放结束后自动清理磁盘缓存",
            prefs.options.clearDiskCacheOnPlaybackEnd,
            "退出本次播放页后清理。自动连播切集时会继续保留缓存。",
        ) { enabled -> updateOptions { it.copy(clearDiskCacheOnPlaybackEnd = enabled) } }
    }

    HillsSectionTitle("缓存管理")
    HillsGroup {
        SettingsLink(
            Icons.Outlined.Delete,
            if (clearing) "正在清空缓存…" else "清空播放器缓存",
            "当前占用 ${formatCacheSize(cachedBytes)}。不会删除离线下载。",
        ) {
            if (!clearing) confirmClear = true
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { if (!clearing) confirmClear = false },
            title = { Text("清空播放器缓存") },
            text = { Text("这会删除在线播放缓存，不会影响离线下载。正在播放时会等到播放结束后清理。") },
            confirmButton = {
                TextButton(enabled = !clearing, onClick = {
                    clearing = true
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { PlaybackStreamCache.clear(context) }
                            cachedBytes = withContext(Dispatchers.IO) { PlaybackStreamCache.cachedBytes(context) }
                            Toast.makeText(
                                context,
                                if (result == com.yellowgm.emby.ui.player.PlaybackCacheClearResult.AFTER_PLAYBACK) {
                                    "将在本次播放结束后清理缓存"
                                } else {
                                    "播放器缓存已清空"
                                },
                                Toast.LENGTH_SHORT,
                            ).show()
                            confirmClear = false
                        } catch (_: Exception) {
                            Toast.makeText(context, "清空播放器缓存失败", Toast.LENGTH_SHORT).show()
                        } finally {
                            clearing = false
                        }
                    }
                }) { Text(if (clearing) "正在清理" else "清空") }
            },
            dismissButton = {
                TextButton(enabled = !clearing, onClick = { confirmClear = false }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun ExoIntegerSlider(
    title: String,
    detail: String,
    selected: Int,
    values: List<Int>,
    displayValue: (Int) -> String,
    onSelected: (Int) -> Unit,
) {
    val selectedIndex = values.indexOf(selected).takeIf { it >= 0 } ?: 0
    var draftIndex by remember(values, selectedIndex) { mutableIntStateOf(selectedIndex) }
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            Text(displayValue(values[draftIndex]), style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Slider(
            value = draftIndex.toFloat(),
            onValueChange = { draftIndex = it.roundToInt().coerceIn(values.indices) },
            onValueChangeFinished = { onSelected(values[draftIndex]) },
            valueRange = 0f..values.lastIndex.toFloat(),
            steps = (values.size - 2).coerceAtLeast(0),
        )
        Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun formatCacheSize(bytes: Long): String = when {
    bytes >= 1024L * 1024 * 1024 -> "${bytes / (1024L * 1024 * 1024)} GB"
    bytes >= 1024L * 1024 -> "${bytes / (1024L * 1024)} MB"
    bytes >= 1024L -> "${bytes / 1024} KB"
    else -> "$bytes B"
}

@Composable
private fun LanguageChoice(title: String, current: String, values: List<Pair<String, String>>, select: (String) -> Unit) {
    val selected = values.firstOrNull { it.first == current }
        ?: preferredLanguageTrack(values, current) { it.first }
    HillsChoiceRow(title, selected?.second ?: current, values.map { it.second }) { index ->
        select(values[index].first)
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
