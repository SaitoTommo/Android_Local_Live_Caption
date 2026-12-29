package com.localcaption.app.ui.navigation

import com.localcaption.app.R
import androidx.compose.ui.res.stringResource

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.localcaption.app.ui.history.HistoryDetailScreen
import com.localcaption.app.ui.history.HistoryListScreen
import com.localcaption.app.ui.licenses.OssLicensesScreen
import com.localcaption.app.ui.live.LiveScreen
import com.localcaption.app.ui.models.ModelManagerScreen
import com.localcaption.app.ui.settings.SettingsScreen
import com.localcaption.app.ui.translate.TranslationScreen

/** Route constants of the app. */
object AppRoutes {
    const val LIVE = "live"
    const val HISTORY = "history"
    const val TRANSLATE = "translate"
    const val MODELS = "models"
    const val SETTINGS = "settings"
    const val LICENSES = "licenses"

    /** HistoryDetail route pattern; the concrete route is built by [historyDetail]. */
    const val HISTORY_DETAIL = "history/{sessionId}"
    const val ARG_SESSION_ID = "sessionId"

    fun historyDetail(sessionId: Long): String = "history/$sessionId"
}

/** The five top level destinations shown in the bottom navigation bar. */
private enum class TopLevelDestination(
    val route: String,
    val labelRes: Int,
    val icon: ImageVector,
) {
    LIVE(AppRoutes.LIVE, R.string.nav_live, Icons.Filled.Mic),
    HISTORY(AppRoutes.HISTORY, R.string.history_history, Icons.Filled.History),
    TRANSLATE(AppRoutes.TRANSLATE, R.string.nav_translate, Icons.Filled.Translate),
    MODELS(AppRoutes.MODELS, R.string.model_models, Icons.Filled.Storage),
    SETTINGS(AppRoutes.SETTINGS, R.string.settings_settings, Icons.Filled.Settings),
}

/**
 * Root navigation graph: a five tab bottom bar plus the session detail and open-source
 * licenses screens.
 *
 * The bottom bar is hidden on [AppRoutes.HISTORY_DETAIL] so the detail screen owns the
 * full height of the window.
 *
 * @param quickOverlayRequest incremented by [com.localcaption.app.MainActivity] when the
 * launcher shortcut or Quick Settings tile asks for a live caption; the host switches to
 * the Live tab and hands the request to [LiveScreen]
 */
@Composable
fun AppNavHost(
    navController: NavHostController = rememberNavController(),
    quickOverlayRequest: Int = 0,
    onConsumeQuickOverlayRequest: () -> Unit = {},
    openTranslateRequest: Int = 0,
    onConsumeOpenTranslateRequest: () -> Unit = {},
    reprocessSessionId: Long? = null,
    onConsumeReprocessSession: () -> Unit = {},
) {
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val showBottomBar = TopLevelDestination.entries.any { it.route == currentRoute }

    LaunchedEffect(quickOverlayRequest) {
        if (quickOverlayRequest > 0 && currentRoute != AppRoutes.LIVE) {
            navController.navigate(AppRoutes.LIVE) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(openTranslateRequest) {
        if (openTranslateRequest <= 0) return@LaunchedEffect
        onConsumeOpenTranslateRequest()
        if (currentRoute != AppRoutes.TRANSLATE) {
            navController.navigate(AppRoutes.TRANSLATE) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(reprocessSessionId) {
        val id = reprocessSessionId ?: return@LaunchedEffect
        onConsumeReprocessSession()
        navController.navigate(AppRoutes.historyDetail(id)) { launchSingleTop = true }
    }

    Scaffold(
        bottomBar = {
            if (showBottomBar) {
                NavigationBar {
                    TopLevelDestination.entries.forEach { destination ->
                        NavigationBarItem(
                            selected = currentRoute == destination.route,
                            onClick = {
                                // The composed selection can lag a rapid second tap by a frame.
                                if (navController.currentDestination?.route == destination.route) return@NavigationBarItem
                                navController.navigate(destination.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(destination.icon, contentDescription = null) },
                            label = {
                                Text(
                                    stringResource(destination.labelRes),
                                    maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                    style = androidx.compose.material3.MaterialTheme.typography.labelSmall,
                                )
                            },
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppRoutes.LIVE,
            modifier = Modifier.padding(innerPadding),
            // The navigation indicator already animates tab changes. Avoid drawing
            // two scrollable screens simultaneously during the default crossfade.
            enterTransition = { EnterTransition.None },
            exitTransition = { ExitTransition.None },
            popEnterTransition = { EnterTransition.None },
            popExitTransition = { ExitTransition.None },
        ) {
            composable(AppRoutes.LIVE) {
                LiveScreen(
                    onOpenModels = {
                        navController.navigate(AppRoutes.MODELS) {
                            launchSingleTop = true
                        }
                    },
                    onOpenTranslate = {
                        navController.navigate(AppRoutes.TRANSLATE) {
                            launchSingleTop = true
                        }
                    },
                    quickOverlayRequest = quickOverlayRequest,
                    onConsumeQuickOverlayRequest = onConsumeQuickOverlayRequest,
                )
            }

            composable(AppRoutes.HISTORY) {
                HistoryListScreen(
                    onOpenSession = { sessionId ->
                        navController.navigate(AppRoutes.historyDetail(sessionId))
                    },
                )
            }

            composable(AppRoutes.TRANSLATE) {
                TranslationScreen(
                    onOpenHome = {
                        navController.navigate(AppRoutes.LIVE) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                inclusive = false
                            }
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(AppRoutes.MODELS) {
                ModelManagerScreen()
            }

            composable(AppRoutes.SETTINGS) {
                SettingsScreen(
                    onOpenModels = {
                        navController.navigate(AppRoutes.MODELS) {
                            launchSingleTop = true
                        }
                    },
                    onOpenLicenses = {
                        navController.navigate(AppRoutes.LICENSES) {
                            launchSingleTop = true
                        }
                    },
                )
            }

            composable(
                AppRoutes.LICENSES,
                enterTransition = { fadeIn(tween(120)) },
                popExitTransition = { fadeOut(tween(90)) },
            ) {
                OssLicensesScreen(
                    onBack = { navController.popBackStack() },
                )
            }

            composable(
                route = AppRoutes.HISTORY_DETAIL,
                enterTransition = { fadeIn(tween(120)) },
                popExitTransition = { fadeOut(tween(90)) },
                arguments = listOf(
                    navArgument(AppRoutes.ARG_SESSION_ID) { type = NavType.LongType },
                ),
            ) { entry ->
                HistoryDetailScreen(
                    sessionId = entry.arguments?.getLong(AppRoutes.ARG_SESSION_ID) ?: 0L,
                    onBack = { navController.popBackStack() },
                    onOpenTranslate = {
                        navController.navigate(AppRoutes.TRANSLATE) {
                            launchSingleTop = true
                        }
                    },
                )
            }
        }
    }
}
