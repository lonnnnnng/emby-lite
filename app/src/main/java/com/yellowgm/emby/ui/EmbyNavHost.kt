package com.yellowgm.emby.ui

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.NavBackStackEntry
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yellowgm.emby.data.EpisodeDestination
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.data.MediaSource
import com.yellowgm.emby.data.StartupPage
import com.yellowgm.emby.data.isCrossServerSource
import com.yellowgm.emby.data.offline.OfflineDownloads
import com.yellowgm.emby.ui.offline.DownloadsScreen
import com.yellowgm.emby.ui.offline.SeasonDownloadDialog
import com.yellowgm.emby.ui.offline.StartDownloadDialog
import com.yellowgm.emby.ui.aggregate.AggregateScreen
import com.yellowgm.emby.ui.browse.BrowseScreen
import com.yellowgm.emby.ui.browse.LibraryScreen
import com.yellowgm.emby.ui.detail.DetailScreen
import com.yellowgm.emby.ui.favorites.FavoritesScreen
import com.yellowgm.emby.ui.search.SearchScreen
import com.yellowgm.emby.ui.login.LoginScreen
import com.yellowgm.emby.ui.player.PlayerScreen
import com.yellowgm.emby.ui.theme.PlayerTheme
import com.yellowgm.emby.ui.theme.LocalAppearance
import com.yellowgm.emby.ui.theme.PageTransition
import com.yellowgm.emby.ui.theme.SystemBarAppearance
import com.yellowgm.emby.ui.settings.SettingsScreen
import com.yellowgm.emby.ui.settings.SettingsPage
import com.yellowgm.emby.ui.settings.ServersScreen
import com.yellowgm.emby.ui.settings.ServerHistoryScreen
import com.yellowgm.emby.ui.common.LoadingState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.net.URLEncoder

object Routes {
    const val LOGIN = "login"
    const val BROWSE = "browse"
    const val LIBRARY = "library/{libraryId}?title={title}&type={type}"
    const val DETAIL = "detail/{itemId}?episodeId={episodeId}&accountId={accountId}&returnAccountId={returnAccountId}"
    const val PLAYER = "player/{itemId}?title={title}&sourceId={sourceId}&restart={restart}" +
        "&audioIndex={audioIndex}&subtitleIndex={subtitleIndex}&audioDisabled={audioDisabled}" +
        "&subtitleDisabled={subtitleDisabled}"
    const val DOWNLOADS = "offline?taskId={taskId}"
    const val OFFLINE_PLAYER = "offline/player/{taskId}"
    const val SETTINGS = "settings"
    const val SERVERS = "servers"
    const val SERVER_HISTORY = "servers/{accountId}/history"
    const val SEARCH = "search?aggregate={aggregate}"

    fun search(aggregate: Boolean = false) = "search?aggregate=$aggregate"
    fun downloads(taskId: String? = null) = taskId?.let { "offline?taskId=${encodeArgument(it)}" } ?: "offline"
    fun offlinePlayer(taskId: String) = "offline/player/${encodeArgument(taskId)}"
    fun serverHistory(accountId: String) = "servers/${encodeArgument(accountId)}/history"
    const val AGGREGATE = "aggregate"
    const val FAVORITES = "favorites"
    const val PERSON = "person/{personId}?name={name}&imageTag={imageTag}"

    fun library(libraryId: String, title: String, type: String): String {
        val encodedTitle = encodeArgument(title)
        val encodedType = encodeArgument(type)
        return "library/$libraryId?title=$encodedTitle&type=$encodedType"
    }

    fun detail(
        item: EmbyItem,
        destination: EpisodeDestination = EpisodeDestination.SERIES,
        accountId: String? = null,
        returnAccountId: String? = null,
    ): String {
        // long：打开整剧时保留目标集，详情页可以恢复到该季和该集。
        val seriesId = item.seriesId?.takeIf { it.isNotBlank() && item.type == "Episode" }
        val openSeries = seriesId != null && destination == EpisodeDestination.SERIES
        val targetId = if (openSeries) requireNotNull(seriesId) else item.id
        val args = listOfNotNull(
            if (openSeries) "episodeId=${encodeArgument(item.id)}" else null,
            accountId?.let { "accountId=${encodeArgument(it)}" },
            returnAccountId?.let { "returnAccountId=${encodeArgument(it)}" },
        )
        val query = args.joinToString("&", prefix = "?").takeIf { args.isNotEmpty() }.orEmpty()
        return "detail/${encodeArgument(targetId)}$query"
    }

    fun person(personId: String, name: String, imageTag: String? = null): String {
        val encodedName = encodeArgument(name)
        // long：人物卡片已有头像版本标记，随导航传入后可在详情请求返回前并发加载头像。
        val encodedImageTag = imageTag?.let(::encodeArgument).orEmpty()
        return "person/$personId?name=$encodedName&imageTag=$encodedImageTag"
    }

    fun player(
        itemId: String,
        title: String,
        sourceId: String? = null,
        restart: Boolean = false,
        audioIndex: Int? = null,
        subtitleIndex: Int? = null,
        audioDisabled: Boolean = false,
        subtitleDisabled: Boolean = false,
    ): String {
        val encodedTitle = encodeArgument(title)
        return "player/$itemId?title=$encodedTitle&restart=$restart" +
            sourceId?.let { "&sourceId=${encodeArgument(it)}" }.orEmpty() +
            audioIndex?.let { "&audioIndex=$it" }.orEmpty() +
            subtitleIndex?.let { "&subtitleIndex=$it" }.orEmpty() +
            (if (audioDisabled) "&audioDisabled=true" else "") +
            (if (subtitleDisabled) "&subtitleDisabled=true" else "")
    }

    // long：Navigation 使用 URI 解码，空格必须编码为 %20，片名中的原始加号才会正确保留。
    private fun encodeArgument(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
}

private data class SeasonDownloadTarget(
    val seriesTitle: String,
    val seasonTitle: String,
    val episodes: List<EmbyItem>,
)

@Composable
internal fun EmbyNavHost(
    repository: EmbyRepository,
    downloads: OfflineDownloads,
    openDownloads: Boolean,
    onDownloadsOpened: () -> Unit,
) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val activeRoute = backStack?.destination?.route
    val session by repository.session.collectAsStateWithLifecycle()
    val media by repository.mediaPreferences.collectAsStateWithLifecycle()
    val sessionIdentity = session?.let { "${it.serverId}\u001f${it.serverUrl}\u001f${it.userId}" }
    var observedSessionIdentity by remember { mutableStateOf(sessionIdentity) }
    var sessionGeneration by remember { mutableIntStateOf(0) }
    LaunchedEffect(sessionIdentity) {
        if (observedSessionIdentity != sessionIdentity) {
            // long：账号切换可能发生在首页离开组合期间，代数变化让旧账号首页恢复时重新校准数据。
            observedSessionIdentity = sessionIdentity
            sessionGeneration++
        }
    }
    val startRoute = rememberSaveable { if (session == null) Routes.LOGIN else media.startupPage.route() }
    var tabRoot by rememberSaveable { mutableStateOf(startRoute) }
    val selectTab: (String) -> Unit = remember(navController) { { navController.selectTab(it, tabRoot) } }
    // long：竖屏播放器沿用系统状态栏，图标要按视频画布着色，离开后恢复应用主题的颜色。
    SystemBarAppearance(dark = activeRoute.isPlayerRoute() || MaterialTheme.colorScheme.background.luminance() < 0.5f)

    LaunchedEffect(openDownloads, activeRoute, session) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (currentRoute == null) return@LaunchedEffect
        if (openDownloads) {
            if (currentRoute != Routes.DOWNLOADS) {
                navController.navigate(Routes.downloads()) { launchSingleTop = true }
            }
            onDownloadsOpened()
            return@LaunchedEffect
        }
        // long：服务器掉线或启动选线尚未完成时，下载中心和本地播放继续可用。
        if (currentRoute == Routes.DOWNLOADS || currentRoute == Routes.OFFLINE_PLAYER) return@LaunchedEffect
        if (session == null) {
            if (currentRoute != Routes.LOGIN) {
                navController.navigate(Routes.LOGIN) {
                    popUpTo(navController.graph.id) { inclusive = true }
                }
            }
        } else if (currentRoute == Routes.LOGIN) {
            // long：只有从登录页建立会话才应用启动页，聚合页切换来源账号仍停留在原导航链。
            tabRoot = media.startupPage.route()
            navController.navigate(tabRoot) {
                popUpTo(navController.graph.id) { inclusive = true }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AppDestinations(navController, repository, downloads, startRoute, selectTab, sessionGeneration)
        RootTabBar(activeRoute, selectTab)
    }
}

@Composable
private fun AppDestinations(
    navController: androidx.navigation.NavHostController,
    repository: EmbyRepository,
    downloads: OfflineDownloads,
    startRoute: String,
    selectTab: (String) -> Unit,
    sessionGeneration: Int,
) {
    val transition = LocalAppearance.current.transition
    val openDetail: (EmbyItem) -> Unit = { item ->
        navController.navigate(Routes.detail(item, repository.mediaPreferences.value.episodeDestination, repository.currentAccountId()))
    }
    NavHost(
        navController = navController,
        startDestination = startRoute,
        enterTransition = {
            if (involvesPlayer()) return@NavHost EnterTransition.None
            if (transition == PageTransition.PARALLAX) slideInHorizontally(tween(260)) { it } else
                scaleIn(tween(240), initialScale = 1.06f) + fadeIn(tween(220))
        },
        exitTransition = {
            if (involvesPlayer()) return@NavHost ExitTransition.None
            if (transition == PageTransition.PARALLAX) slideOutHorizontally(tween(260)) { -it / 4 } else
                scaleOut(tween(240), targetScale = .94f) + fadeOut(tween(220))
        },
        popEnterTransition = {
            if (involvesPlayer()) return@NavHost EnterTransition.None
            if (transition == PageTransition.PARALLAX) slideInHorizontally(tween(260)) { -it / 4 } else
                scaleIn(tween(240), initialScale = .94f) + fadeIn(tween(220))
        },
        popExitTransition = {
            if (involvesPlayer()) return@NavHost ExitTransition.None
            if (transition == PageTransition.PARALLAX) slideOutHorizontally(tween(260)) { it } else
                scaleOut(tween(240), targetScale = 1.06f) + fadeOut(tween(220))
        },
    ) {
        composable(Routes.LOGIN) {
            val ready by repository.ready.collectAsStateWithLifecycle()
            if (ready) LoginScreen(repository)
            else Column(
                Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text("正在连接服务器…")
                TextButton(onClick = { navController.navigate(Routes.downloads()) }) { Text("下载") }
            }
        }
        composable(Routes.BROWSE) {
            BrowseScreen(
                repository = repository,
                sessionGeneration = sessionGeneration,
                onOpenLibrary = { id, title, type ->
                    navController.navigate(Routes.library(id, title, type))
                },
                onOpenDetail = openDetail,
                onOpenServers = { selectTab(Routes.SERVERS) },
                onOpenSearch = { navController.navigate(Routes.search()) },
                onOpenFavorites = { navController.navigate(Routes.FAVORITES) },
            )
        }
        composable(
            route = Routes.LIBRARY,
            arguments = listOf(
                navArgument("libraryId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "" },
                navArgument("type") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val libraryId = entry.arguments?.getString("libraryId").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty()
            val type = entry.arguments?.getString("type").orEmpty()
            LibraryScreen(
                repository = repository,
                libraryId = libraryId,
                title = title,
                collectionType = type,
                onBack = { navController.popBackStack() },
                onOpenDetail = openDetail,
                onPlay = { itemId, itemTitle -> navController.navigate(Routes.player(itemId, itemTitle)) },
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("itemId") { type = NavType.StringType },
                navArgument("episodeId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("accountId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("returnAccountId") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            val accountId = entry.arguments?.getString("accountId")
            val returnAccountId = entry.arguments?.getString("returnAccountId")
            val activeSession by repository.session.collectAsStateWithLifecycle()
            val activeId = activeSession?.let { repository.currentAccountId() }
            val currentEntry by navController.currentBackStackEntryAsState()
            val context = LocalContext.current
            val scope = rememberCoroutineScope()
            var returning by remember { mutableStateOf(false) }
            var download by remember(activeId, itemId) { mutableStateOf<Pair<EmbyItem, MediaSource?>?>(null) }
            var seasonDownload by remember(activeId, itemId) { mutableStateOf<SeasonDownloadTarget?>(null) }
            val goBack: () -> Unit = {
                if (!returning && currentEntry?.id == entry.id) {
                    if (returnAccountId == null) navController.popBackStack()
                    else {
                        returning = true
                        scope.launch {
                            try {
                                if (repository.restoreDetailAccount(returnAccountId)) navController.popBackStack()
                                else Toast.makeText(context, "原账号不可用", Toast.LENGTH_SHORT).show()
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                Toast.makeText(context, "无法返回原账号，请重试", Toast.LENGTH_SHORT).show()
                            } finally {
                                returning = false
                            }
                        }
                    }
                }
            }
            // long：同一个媒体 ID 在不同服可指向不同影片。转场时仅在对应账号激活后才让详情发起请求。
            if (returning || currentEntry?.id != entry.id && accountId != null && accountId != activeId) {
                if (returning) {
                    BackHandler { }
                    LoadingState(Modifier.fillMaxSize())
                }
            } else if (accountId != null && accountId != activeId) {
                BackHandler { goBack() }
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("这个详情属于另一个账号")
                    TextButton(onClick = goBack) { Text("返回") }
                }
            } else DetailScreen(
                repository = repository,
                itemId = itemId,
                preferredEpisodeId = entry.arguments?.getString("episodeId"),
                onBack = goBack,
                onOpenDetail = openDetail,
                onPlay = { id, title, sourceId, restart, audioIndex, subtitleIndex, audioDisabled, subtitleDisabled ->
                    navController.navigate(Routes.player(id, title, sourceId, restart, audioIndex, subtitleIndex,
                        audioDisabled, subtitleDisabled))
                },
                onOpenPerson = { id, name, imageTag -> navController.navigate(Routes.person(id, name, imageTag)) },
                onDownload = activeId?.let { { target, source -> download = target to source } },
                onDownloadSeason = activeId?.let { { series, season, episodes ->
                    seasonDownload = SeasonDownloadTarget(series, season, episodes)
                } },
                onOpenCrossServer = open@{ targetId, item ->
                    val origin = repository.currentAccountId() ?: return@open false
                    val accounts = repository.accounts.value
                    val sourceAccount = accounts.firstOrNull { it.id == origin } ?: return@open false
                    if (accounts.none { it.id == targetId && it.isCrossServerSource(sourceAccount) }) return@open false
                    if (!repository.activateForOpen(targetId)) return@open false
                    navController.navigate(Routes.detail(item, EpisodeDestination.EPISODE, targetId, origin))
                    true
                },
            )
            val owner = activeId
            download?.let { (target, source) ->
                if (owner != null && currentEntry?.id == entry.id && !returning) {
                    StartDownloadDialog(downloads, owner, target, source, onDismiss = { download = null }) { taskId ->
                        download = null
                        navController.navigate(Routes.downloads(taskId))
                    }
                }
            }
            seasonDownload?.let { request ->
                val owner = activeId
                if (owner != null && currentEntry?.id == entry.id && !returning) {
                    SeasonDownloadDialog(
                        repository = repository,
                        downloads = downloads,
                        accountId = owner,
                        seriesTitle = request.seriesTitle,
                        seasonTitle = request.seasonTitle,
                        episodes = request.episodes,
                        onDismiss = { seasonDownload = null },
                        onOpenDownloads = { taskId ->
                            seasonDownload = null
                            navController.navigate(Routes.downloads(taskId))
                        },
                    )
                }
            }
        }
        composable(
            route = Routes.PERSON,
            arguments = listOf(
                navArgument("personId") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
                navArgument("imageTag") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            val personId = entry.arguments?.getString("personId").orEmpty()
            val name = entry.arguments?.getString("name").orEmpty()
            val imageTag = entry.arguments?.getString("imageTag")
            com.yellowgm.emby.ui.person.PersonScreen(
                repository = repository,
                personId = personId,
                personName = name,
                primaryImageTag = imageTag,
                onBack = { navController.popBackStack() },
                onOpenDetail = openDetail,
            )
        }
        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("itemId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "" },
                navArgument("sourceId") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("restart") { type = NavType.BoolType; defaultValue = false },
                navArgument("audioIndex") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("subtitleIndex") { type = NavType.StringType; nullable = true; defaultValue = null },
                navArgument("audioDisabled") { type = NavType.BoolType; defaultValue = false },
                navArgument("subtitleDisabled") { type = NavType.BoolType; defaultValue = false },
            ),
        ) { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty()
            PlayerTheme {
                PlayerScreen(
                    repository = repository,
                    itemId = itemId,
                    title = title,
                    sourceId = entry.arguments?.getString("sourceId"),
                    restart = entry.arguments?.getBoolean("restart") == true,
                    audioIndex = entry.arguments?.getString("audioIndex")?.toIntOrNull(),
                    subtitleIndex = entry.arguments?.getString("subtitleIndex")?.toIntOrNull(),
                    audioDisabled = entry.arguments?.getBoolean("audioDisabled") == true,
                    subtitleDisabled = entry.arguments?.getBoolean("subtitleDisabled") == true,
                    onBack = { navController.popBackStack() },
                )
            }
        }
        composable(Routes.SERVERS) {
            ServersScreen(
                repository,
                onOpenDetail = openDetail,
                onOpenHistory = { accountId -> navController.navigate(Routes.serverHistory(accountId)) },
            )
        }
        composable(
            route = Routes.SERVER_HISTORY,
            arguments = listOf(navArgument("accountId") { type = NavType.StringType }),
        ) { entry ->
            ServerHistoryScreen(
                repository = repository,
                accountId = entry.arguments?.getString("accountId").orEmpty(),
                onBack = { navController.popBackStack() },
                onOpenDetail = openDetail,
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(repository, onOpen = { navController.navigate(it.route) }, onBack = {},
                onOpenDownloads = { navController.navigate(Routes.downloads()) })
        }
        composable(Routes.DOWNLOADS, arguments = listOf(
            navArgument("taskId") { type = NavType.StringType; nullable = true; defaultValue = null },
        )) { entry ->
            DownloadsScreen(downloads, entry.arguments?.getString("taskId"),
                onBack = { navController.popBackStack() },
                onPlay = { navController.navigate(Routes.offlinePlayer(it)) })
        }
        composable(Routes.OFFLINE_PLAYER, arguments = listOf(
            navArgument("taskId") { type = NavType.StringType },
        )) { entry ->
            val taskId = entry.arguments?.getString("taskId").orEmpty()
            PlayerTheme {
                PlayerScreen(repository, taskId, "离线播放", null,
                    onBack = { navController.popBackStack() },
                    offlineDownloads = downloads)
            }
        }
        SettingsPage.entries.forEach { page ->
            composable(page.route) {
                // long：播放器设置还能打开 Exo 子页，子路由必须继续转发设置页导航回调。
                SettingsScreen(
                    repository,
                    page,
                    onBack = { navController.popBackStack() },
                    onOpen = { navController.navigate(it.route) },
                )
            }
        }
        composable(Routes.AGGREGATE) {
            AggregateScreen(
                repository = repository,
                onOpenSearch = { navController.navigate(Routes.search(aggregate = true)) },
                onOpenItem = openDetail,
                onOpenLibrary = { library ->
                    navController.navigate(Routes.library(library.id, library.name, library.collectionType.orEmpty()))
                },
            )
        }
        composable(
            Routes.SEARCH,
            arguments = listOf(navArgument("aggregate") { type = NavType.BoolType; defaultValue = false }),
        ) { entry ->
            SearchScreen(
                repository = repository,
                startsInAggregate = entry.arguments?.getBoolean("aggregate") == true,
                onBack = { navController.popBackStack() },
                onOpenDetail = openDetail,
            )
        }
        composable(Routes.FAVORITES) {
            FavoritesScreen(
                repository = repository,
                onBack = { navController.popBackStack() },
                onOpenDetail = openDetail,
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
            )
        }
    }
}

// long：播放器进退场会切换方向和系统栏，同场动画会让旧视频继续占用窗口，连播时也可能同时保留两路声音。
private fun AnimatedContentTransitionScope<NavBackStackEntry>.involvesPlayer(): Boolean =
    initialState.destination.route.isPlayerRoute() || targetState.destination.route.isPlayerRoute()

private fun String?.isPlayerRoute() = this == Routes.PLAYER || this == Routes.OFFLINE_PLAYER

private val rootTabs = listOf(
    Routes.BROWSE to "首页", Routes.AGGREGATE to "聚合视界", Routes.SERVERS to "服务器", Routes.SETTINGS to "设置",
)

private fun StartupPage.route() = when (this) {
    StartupPage.HOME -> Routes.BROWSE
    StartupPage.AGGREGATE -> Routes.AGGREGATE
    StartupPage.SERVERS -> Routes.SERVERS
}

private fun androidx.navigation.NavHostController.selectTab(route: String, tabRoot: String) {
    if (currentDestination?.route == route) return
    navigate(route) {
        popUpTo(tabRoot) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

@Composable
private fun BoxScope.RootTabBar(activeRoute: String?, onSelect: (String) -> Unit) {
    val index = rootTabs.indexOfFirst { it.first == activeRoute }
    if (index < 0) return
    val colors = MaterialTheme.colorScheme
    // long：底栏一直留在根页面之上，只移动选中底色，避免切页时两条导航交叠。底部留白取手势区和设计间距的较大值。
    BoxWithConstraints(
        Modifier.align(Alignment.BottomCenter)
            .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets(bottom = 17.dp)))
            .padding(horizontal = 8.dp).widthIn(max = 292.dp).fillMaxWidth()
            .clip(CircleShape).background(colors.surfaceContainer.copy(alpha = .94f)).padding(2.dp),
    ) {
        val tabWidth = maxWidth / rootTabs.size
        val x by animateDpAsState(tabWidth * index, tween(210), label = "tab-offset")
        Box(Modifier.matchParentSize()) {
            Box(Modifier.offset { IntOffset(x.roundToPx(), 0) }
                .width(tabWidth).fillMaxHeight().background(colors.secondaryContainer, CircleShape))
        }
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            rootTabs.forEachIndexed { i, (route, label) ->
                val selected = i == index
                val tint = if (selected) colors.onSecondaryContainer else colors.onSurfaceVariant
                Column(
                    Modifier.weight(1f).heightIn(min = 49.dp).clip(CircleShape)
                        .selectable(selected, role = Role.Tab) { onSelect(route) }.padding(vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    when (route) {
                        Routes.AGGREGATE -> FeedGlyph(tint)
                        Routes.SERVERS -> ServerTabGlyph(tint)
                        else -> Icon(
                            if (route == Routes.BROWSE) Icons.Outlined.Home else Icons.Outlined.Settings,
                            contentDescription = null, modifier = Modifier.size(20.dp), tint = tint,
                        )
                    }
                    Spacer(Modifier.height(3.dp))
                    Text(label, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.sp,
                        color = tint, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun FeedGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val w = size.width
        val h = size.height
        val symbol = Path().apply {
            moveTo(.50f * w, .50f * h)
            cubicTo(.29f * w, .15f * h, .06f * w, .25f * h, .06f * w, .50f * h)
            cubicTo(.06f * w, .75f * h, .29f * w, .85f * h, .50f * w, .50f * h)
            cubicTo(.71f * w, .15f * h, .94f * w, .25f * h, .94f * w, .50f * h)
            cubicTo(.94f * w, .75f * h, .71f * w, .85f * h, .50f * w, .50f * h)
        }
        drawPath(symbol, tint, style = Stroke(1.8.dp.toPx()))
    }
}

@Composable
private fun ServerTabGlyph(tint: Color) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 1.4.dp.toPx()
        drawRoundRect(tint, Offset(4.dp.toPx(), 2.dp.toPx()), Size(14.dp.toPx(), 14.dp.toPx()),
            CornerRadius(2.dp.toPx()), style = Stroke(stroke))
        drawLine(tint, Offset(1.dp.toPx(), 5.dp.toPx()), Offset(1.dp.toPx(), 19.dp.toPx()), stroke, StrokeCap.Round)
        drawLine(tint, Offset(1.dp.toPx(), 19.dp.toPx()), Offset(15.dp.toPx(), 19.dp.toPx()), stroke, StrokeCap.Round)
        drawPath(Path().apply {
            moveTo(9.dp.toPx(), 5.5.dp.toPx())
            lineTo(14.dp.toPx(), 9.dp.toPx())
            lineTo(9.dp.toPx(), 12.5.dp.toPx())
            close()
        }, tint)
    }
}
