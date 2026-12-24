package com.sawaransh.lilacnotes.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.lock.LockScreen
import com.sawaransh.lilacnotes.presentation.screens.edit.EditNoteView
import com.sawaransh.lilacnotes.presentation.screens.home.HomeView
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.screens.terms.TermsScreen

@Composable
fun AppNavHost(settingsModel: SettingsViewModel,navController: NavHostController = rememberNavController(), noteId: Int, defaultRoute: String, consumed: () -> Unit) {

    val app = LocalContext.current.applicationContext as com.sawaransh.lilacnotes.App
    val entry by navController.currentBackStackEntryAsState()
    val startRoute = remember { defaultRoute }
    LaunchedEffect(noteId, entry) {
        val route = entry?.destination?.route
        if (noteId < 0 || route == null || route == NavRoutes.LockScreen.route) return@LaunchedEffect
        val available = noteId == 0 || app.notes.noteDao().widgetNote(noteId) != null
        consumed()
        if (available) {
            navController.navigate(NavRoutes.Edit.createRoute(noteId, false)) {
                popUpTo(NavRoutes.Home.route)
            }
        }
    }

    NavHost(navController, startDestination = startRoute) {
        animatedComposable(NavRoutes.Home.route) {
            com.sawaransh.lilacnotes.sync.AutoSync()
            HomeView(
                onSettingsClicked = { navController.navigate(NavRoutes.Settings.route) },
                onNoteClicked = { id, encrypted ->
                    navController.navigate(
                        NavRoutes.Edit.createRoute(
                            id,
                            encrypted
                        )
                    )
                },
                settingsModel = settingsModel
            )
        }

        animatedComposable(NavRoutes.Terms.route) {
            TermsScreen(
                settingsModel
            )
        }

        animatedComposable(NavRoutes.LockScreen.route) { backStackEntry ->
            val actionString = backStackEntry.arguments?.getString("type") ?: null
            val action = if (actionString == "null" || actionString == null) {
                null
            } else {
                ActionType.valueOf(actionString)
            }
            LockScreen(
                settingsViewModel = settingsModel,
                navController = navController,
                action = action,
            )
        }

        animatedComposable(NavRoutes.Edit.route) { backStackEntry ->
            val id = backStackEntry.arguments?.getString("id")?.toIntOrNull() ?: 0
            val encrypted = backStackEntry.arguments?.getString("encrypted").toBoolean()
            androidx.compose.runtime.DisposableEffect(Unit) {
                com.sawaransh.lilacnotes.sync.BackgroundSync.editing = true
                onDispose {
                    com.sawaransh.lilacnotes.sync.BackgroundSync.editing = false
                    app.sync.requestSoon(300L)
                }
            }
            EditNoteView(
                settingsViewModel = settingsModel,
                id = id,
                encrypted = encrypted
            ) { navController.navigateUp() }
        }

        settingScreens.forEach { (route, screen) ->
            if (route == NavRoutes.Settings.route) {
                slideInComposable(route) {
                    screen(settingsModel, navController)
                }
            } else {
                animatedComposable(route) {
                    screen(settingsModel, navController)
                }
            }
        }
    }
}
