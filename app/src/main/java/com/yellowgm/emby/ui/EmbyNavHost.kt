package com.yellowgm.emby.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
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
import com.yellowgm.emby.ui.settings.SettingsScreen
import java.net.URLEncoder

object Routes {
    const val LOGIN = "login"
    const val BROWSE = "browse"
    const val LIBRARY = "library/{libraryId}?title={title}&type={type}"
    const val DETAIL = "detail/{itemId}"
    const val PLAYER = "player/{itemId}?title={title}"
    const val SETTINGS = "settings"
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
            BrowseScreen(
                repository = repository,
                onOpenLibrary = { id, title, type ->
                    navController.navigate(Routes.library(id, title, type))
                },
                onPlay = { id, title -> navController.navigate(Routes.player(id, title)) },
                onOpenSettings = { navController.navigate(Routes.SETTINGS) },
                onOpenSearch = { navController.navigate(Routes.SEARCH) },
                onOpenAggregate = { navController.navigate(Routes.AGGREGATE) },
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
                onOpenDetail = { itemId -> navController.navigate(Routes.detail(itemId)) },
                onPlay = { itemId, itemTitle -> navController.navigate(Routes.player(itemId, itemTitle)) },
            )
        }
        composable(
            route = Routes.DETAIL,
            arguments = listOf(navArgument("itemId") { type = NavType.StringType }),
        ) { entry ->
            val itemId = entry.arguments?.getString("itemId").orEmpty()
            DetailScreen(
                repository = repository,
                itemId = itemId,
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
            PlayerScreen(
                repository = repository,
                itemId = itemId,
                title = title,
                onBack = { navController.popBackStack() },
            )
        }
        composable(Routes.SETTINGS) {
            SettingsScreen(
                repository = repository,
                onBack = { navController.popBackStack() },
                onAddAccount = { navController.navigate(Routes.ADD_ACCOUNT) },
            )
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
                onBack = { navController.popBackStack() },
                onOpenItem = { accountId, itemId ->
                    repository.scopeSwitchForOpen(accountId) {
                        navController.navigate(Routes.detail(itemId))
                    }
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
