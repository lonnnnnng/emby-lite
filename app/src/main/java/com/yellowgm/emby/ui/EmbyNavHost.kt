package com.yellowgm.emby.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import com.yellowgm.emby.ui.settings.SettingsScreen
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

    NavHost(
        navController = navController,
        startDestination = if (session == null) Routes.LOGIN else Routes.BROWSE,
    ) {
        composable(Routes.LOGIN) {
            LoginScreen(repository)
        }
        composable(Routes.BROWSE) {
            RootTabFrame(navController, Routes.BROWSE, activeRoute) {
                BrowseScreen(
                    repository = repository,
                    onOpenLibrary = { id, title, type ->
                        navController.navigate(Routes.library(id, title, type))
                    },
                    onOpenDetail = { item -> navController.navigate(Routes.detail(item)) },
                    onOpenServers = { navController.navigate(Routes.SERVERS) { launchSingleTop = true } },
                    onOpenSearch = { navController.navigate(Routes.SEARCH) },
                    onOpenFavorites = { navController.navigate(Routes.FAVORITES) },
                )
            }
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
                )
            }
        }
        composable(Routes.SERVERS) {
            RootTabFrame(navController, Routes.SERVERS, activeRoute) {
                SettingsScreen(repository = repository, onBack = {}, onAddAccount = { navController.navigate(Routes.ADD_ACCOUNT) }, showServerManagement = true)
            }
        }
        composable(Routes.SETTINGS) {
            RootTabFrame(navController, Routes.SETTINGS, activeRoute) {
                SettingsScreen(repository = repository, onBack = {}, showServerManagement = false)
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
            RootTabFrame(navController, Routes.AGGREGATE, activeRoute) {
                AggregateScreen(
                    repository = repository,
                    onBack = { navController.popBackStack() },
                    onOpenItem = { accountId, item ->
                        repository.scopeSwitchForOpen(accountId) {
                            navController.navigate(Routes.detail(item))
                        }
                    },
                )
            }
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

@Composable
private fun RootTabFrame(
    navController: androidx.navigation.NavHostController,
    selectedRoute: String,
    activeRoute: String?,
    content: @Composable () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        content()
        if (activeRoute in setOf(Routes.BROWSE, Routes.AGGREGATE, Routes.SERVERS, Routes.SETTINGS)) {
            val items = listOf(
                Triple(Routes.BROWSE, "首页", Icons.Filled.Home),
                Triple(Routes.AGGREGATE, "聚合", null),
                Triple(Routes.SERVERS, "服务器", null),
                Triple(Routes.SETTINGS, "设置", Icons.Filled.Settings),
            )
            Surface(
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 8.dp)
                    .clip(RoundedCornerShape(28.dp)),
                color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
                tonalElevation = 0.dp,
                shadowElevation = 0.dp,
                shape = RoundedCornerShape(28.dp),
            ) {
                Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    items.forEach { (route, label, icon) ->
                        val selected = selectedRoute == route
                        Column(
                            Modifier.widthIn(min = 70.dp).height(48.dp).clip(RoundedCornerShape(24.dp))
                                .background(if (selected) MaterialTheme.colorScheme.secondaryContainer else androidx.compose.ui.graphics.Color.Transparent)
                                .clickable {
                                    navController.navigate(route) {
                                        popUpTo(Routes.BROWSE) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                                .semantics { contentDescription = label }
                                .padding(horizontal = 12.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            val tint = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                            when (route) {
                                Routes.AGGREGATE -> Text("∞", fontSize = 22.sp, lineHeight = 22.sp, color = tint)
                                Routes.SERVERS -> ServerTabGlyph(tint)
                                else -> Icon(icon!!, contentDescription = null, modifier = Modifier.size(18.dp), tint = tint)
                            }
                            Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ServerTabGlyph(tint: androidx.compose.ui.graphics.Color) {
    Canvas(Modifier.size(18.dp)) {
        val stroke = 1.6.dp.toPx()
        val left = size.width * 0.22f
        val right = size.width * 0.78f
        val centerY = size.height * 0.5f
        drawLine(tint, Offset(left, centerY), Offset(right, centerY), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(left, centerY), Offset(size.width * 0.5f, size.height * 0.22f), stroke, cap = StrokeCap.Round)
        drawLine(tint, Offset(left, centerY), Offset(size.width * 0.5f, size.height * 0.78f), stroke, cap = StrokeCap.Round)
        drawCircle(tint, size.minDimension * 0.14f, Offset(left, centerY))
        drawCircle(tint, size.minDimension * 0.14f, Offset(right, centerY))
        drawCircle(tint, size.minDimension * 0.14f, Offset(size.width * 0.5f, size.height * 0.22f))
        drawCircle(tint, size.minDimension * 0.14f, Offset(size.width * 0.5f, size.height * 0.78f))
    }
}
