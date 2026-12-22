package com.sawaransh.lilacnotes.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.navigation.NavController
import com.sawaransh.lilacnotes.presentation.screens.settings.MainSettings
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.AboutScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.CloudScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.ColorStylesScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.LanguageScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.MarkdownScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.PrivacyScreen
import com.sawaransh.lilacnotes.presentation.screens.settings.settings.TrashScreen

enum class ActionType {
    PASSCODE,
    FINGERPRINT,
    PATTERN
}

sealed class NavRoutes(val route: String) {
    data object Home : NavRoutes("home")
    data object Edit : NavRoutes("edit/{id}/{encrypted}") {
        fun createRoute(id: Int, encrypted : Boolean) = "edit/$id/$encrypted"
    }
    data object Terms : NavRoutes("terms")
    data object Settings : NavRoutes("settings")
    data object ColorStyles : NavRoutes("settings/color_styles")
    data object Language : NavRoutes("settings/language")
    data object Sync : NavRoutes("settings/sync")
    data object Cloud : NavRoutes("settings/cloud")
    data object Privacy : NavRoutes("settings/privacy")
    data object Markdown : NavRoutes("settings/markdown")
    data object Trash : NavRoutes("settings/trash")
    data object History : NavRoutes("settings/history")
    data object Widgets : NavRoutes("settings/widgets")
    data object Support : NavRoutes("settings/support")
    data object About : NavRoutes("settings/about")
    data object LockScreen : NavRoutes("settings/lock/{type}") {
        fun createRoute(action: ActionType?) = "settings/lock/$action"
    }
}

val settingScreens = mapOf<String, @Composable (settingsViewModel: SettingsViewModel, navController : NavController) -> Unit>(
    NavRoutes.Settings.route to { settings, navController -> MainSettings(settings, navController) },
    NavRoutes.Widgets.route to { settings, nav -> com.sawaransh.lilacnotes.presentation.screens.settings.WidgetSettings(settings, nav) },
    NavRoutes.ColorStyles.route to { settings, navController -> ColorStylesScreen(navController,settings) },
    NavRoutes.Language.route to { settings, navController -> LanguageScreen(navController,settings) },
    NavRoutes.Sync.route to { settings, nav -> com.sawaransh.lilacnotes.sync.SyncScreen(settings, nav) },
    NavRoutes.Cloud.route to { settings, navController -> CloudScreen(navController,settings) },
    NavRoutes.Privacy.route to { settings, navController -> PrivacyScreen(navController, settings) },
    NavRoutes.Markdown.route to { settings, navController ->  MarkdownScreen(navController,settings) },
    NavRoutes.Trash.route to { settings, navController -> TrashScreen(navController,settings) },
    NavRoutes.Support.route to { settings, nav -> com.sawaransh.lilacnotes.presentation.screens.settings.settings.SupportScreen(nav,settings) },
    NavRoutes.About.route to { settings, navController -> AboutScreen(navController,settings) },
)
