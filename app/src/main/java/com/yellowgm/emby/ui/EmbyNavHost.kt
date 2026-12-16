package com.yellowgm.emby.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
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
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.yellowgm.emby.data.EmbyItem
import com.yellowgm.emby.data.EmbyRepository
import com.yellowgm.emby.ui.accounts.AddAccountScreen
import com.yellowgm.emby.ui.aggregate.AggregateScreen
import com.yellowgm.emby.ui.browse.BrowseScreen
import com.yellowgm.emby.ui.browse.LibraryScreen
import com.yellowgm.emby.ui.detail.DetailScreen
import com.yellowgm.emby.ui.favorites.FavoritesScreen
import com.yellowgm.emby.ui.search.SearchScreen
import com.yellowgm.emby.ui.login.LoginScreen
import com.yellowgm.emby.ui.player.PlayerScreen
import com.yellowgm.emby.ui.theme.PlayerTheme
import com.yellowgm.emby.ui.theme.SystemBarAppearance
import com.yellowgm.emby.ui.settings.SettingsScreen
import com.yellowgm.emby.ui.settings.SettingsPage
import com.yellowgm.emby.ui.settings.ServersScreen
import java.net.URLEncoder

object Routes {
    const val LOGIN = "login"
    const val BROWSE = "browse"
    const val LIBRARY = "library/{libraryId}?title={title}&type={type}"
    const val DETAIL = "detail/{itemId}?episodeId={episodeId}"
    const val PLAYER = "player/{itemId}?title={title}"
    const val SETTINGS = "settings"
    const val SERVERS = "servers"
    const val SEARCH = "search"
    const val ADD_ACCOUNT = "add-account"
    const val AGGREGATE = "aggregate"
    const val FAVORITES = "favorites"
    const val PERSON = "person/{personId}?name={name}"

    fun library(libraryId: String, title: String, type: String): String {
        val encodedTitle = URLEncoder.encode(title, "UTF-8")
        val encodedType = URLEncoder.encode(type, "UTF-8")
        return "library/$libraryId?title=$encodedTitle&type=$encodedType"
    }

    fun detail(itemId: String): String = "detail/$itemId"

    fun detail(item: EmbyItem): String {
        // long：续播卡指向分集，详情展示整剧。只传标识，实际进度仍由当前账号从服务器读取。
        val seriesId = item.seriesId?.takeIf { it.isNotBlank() && item.type == "Episode" }
        return if (seriesId == null) detail(item.id) else "${detail(seriesId)}?episodeId=${item.id}"
    }

    fun person(personId: String, name: String): String {
        val encodedName = URLEncoder.encode(name, "UTF-8")
        return "person/$personId?name=$encodedName"
    }

    fun player(itemId: String, title: String): String {
        val encodedTitle = URLEncoder.encode(title, "UTF-8")
        return "player/$itemId?title=$encodedTitle"
    }
}

@Composable
fun EmbyNavHost(repository: EmbyRepository) {
    val navController = rememberNavController()
    val backStack by navController.currentBackStackEntryAsState()
    val activeRoute = backStack?.destination?.route
    val session by repository.session.collectAsStateWithLifecycle()
    // long：竖屏播放器沿用系统状态栏，图标要按视频画布着色，离开后恢复应用主题的颜色。
    SystemBarAppearance(dark = activeRoute == Routes.PLAYER || MaterialTheme.colorScheme.background.luminance() < 0.5f)

    LaunchedEffect(session) {
        val currentRoute = navController.currentBackStackEntry?.destination?.route
        if (session == null) {
            if (currentRoute != Routes.LOGIN) {
                navController.navigate(Routes.LOGIN) {
                    popUpTo(navController.graph.id) { inclusive = true }
                }
            }
        } else if (currentRoute == Routes.LOGIN || currentRoute == null) {
            navController.navigate(Routes.BROWSE) {
                popUpTo(navController.graph.id) { inclusive = true }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        AppDestinations(navController, repository, session == null)
        RootTabBar(activeRoute, navController::selectTab)
    }
}

@Composable
private fun AppDestinations(
    navController: androidx.navigation.NavHostController,
    repository: EmbyRepository,
    signedOut: Boolean,
) {
    NavHost(
        navController = navController,
        startDestination = if (signedOut) Routes.LOGIN else Routes.BROWSE,
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(repository)
        }
        composable(Routes.BROWSE) {
            BrowseScreen(
                repository = repository,
                onOpenLibrary = { id, title, type ->
                    navController.navigate(Routes.library(id, title, type))
                },
                onOpenDetail = { item -> navController.navigate(Routes.detail(item)) },
                onOpenServers = { navController.selectTab(Routes.SERVERS) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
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
                onOpenDetail = { item -> navController.navigate(Routes.detail(item)) },
                onPlay = { itemId, itemTitle -> navController.navigate(Routes.player(itemId, itemTitle)) },
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(
                navArgument("itemId") { type = NavType.StringType },
                navArgument("episodeId") { type = NavType.StringType; nullable = true; defaultValue = null },
            ),
        ) { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            DetailScreen(
                repository = repository,
                itemId = itemId,
                preferredEpisodeId = entry.arguments?.getString("episodeId"),
                onBack = { navController.popBackStack() },
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
                onOpenPerson = { id, name -> navController.navigate(Routes.person(id, name)) },
            )
        }
        composable(
            route = Routes.PERSON,
            arguments = listOf(
                navArgument("personId") { type = NavType.StringType },
                navArgument("name") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val personId = entry.arguments?.getString("personId").orEmpty()
            val name = entry.arguments?.getString("name").orEmpty()
            com.yellowgm.emby.ui.person.PersonScreen(
                repository = repository,
                personId = personId,
                personName = name,
                onBack = { navController.popBackStack() },
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
            )
        }
        composable(
            route = Routes.PLAYER,
            arguments = listOf(
                navArgument("itemId") { type = NavType.StringType },
                navArgument("title") { type = NavType.StringType; defaultValue = "" },
            ),
        ) { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            val title = entry.arguments?.getString("title").orEmpty()
            PlayerTheme {
                PlayerScreen(
                    repository = repository,
                    itemId = itemId,
                    title = title,
                    onBack = { navController.popBackStack() },
                    onPlayEpisode = { episode ->
                        // long：片尾自动切集可能与用户选集同时到达，只有当前播放器可以切换一次。
                        if (navController.currentBackStackEntry == entry) {
                            navController.navigate(Routes.player(episode.id, episode.name)) {
                                popUpTo(Routes.PLAYER) { inclusive = true }
                            }
                        }
                    },
                )
            }
        }
        composable(Routes.SERVERS) {
            ServersScreen(repository, onAddAccount = { navController.navigate(Routes.ADD_ACCOUNT) })
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(repository, onOpen = { navController.navigate(it.route) }, onBack = {},
                onServers = { navController.selectTab(Routes.SERVERS) })
        }
        SettingsPage.entries.forEach { page ->
            composable(page.route) {
                SettingsScreen(repository, page, onBack = { navController.popBackStack() })
            }
        }
        composable(Routes.ADD_ACCOUNT) {
            AddAccountScreen(
                repository = repository,
                onBack = { navController.popBackStack() },
                onAdded = { navController.popBackStack() },
            )
        }
        composable(Routes.AGGREGATE) {
            AggregateScreen(
                repository = repository,
                onOpenItem = { item -> navController.navigate(Routes.detail(item)) },
                onOpenLibrary = { library ->
                    navController.navigate(Routes.library(library.id, library.name, library.collectionType.orEmpty()))
                },
            )
        }
        composable(Routes.SEARCH) {
            SearchScreen(
                repository = repository,
                onBack = { navController.popBackStack() },
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
            )
        }
        composable(Routes.FAVORITES) {
            FavoritesScreen(
                repository = repository,
                onBack = { navController.popBackStack() },
                onOpenDetail = { id -> navController.navigate(Routes.detail(id)) },
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
            )
        }
    }
}

private val rootTabs = listOf(
    Routes.BROWSE to "首页", Routes.AGGREGATE to "聚合视界", Routes.SERVERS to "服务器", Routes.SETTINGS to "设置",
)

private fun androidx.navigation.NavHostController.selectTab(route: String) {
    if (currentDestination?.route == route) return
    navigate(route) {
        popUpTo(Routes.BROWSE) { saveState = true }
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
