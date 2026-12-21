/*
 * Copyright (C) 2025-2026 Vexzure
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <https://www.gnu.org/licenses/>.
*/

package com.sawaransh.lilacnotes.presentation.theme

import android.app.Activity
import android.content.Context
import androidx.compose.material3.Typography
import android.os.Build
import android.view.WindowManager
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel


private fun getColorScheme(context: Context, isDarkTheme: Boolean, isDynamicTheme: Boolean, isAmoledTheme: Boolean, keyColor: Color, useSystemDynamic: Boolean): ColorScheme {
    if (isDynamicTheme) {
        // Dynamic Colors ON
        if (useSystemDynamic && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            // Use system Material You colors (from wallpaper)
            if (isDarkTheme) {
                if (isAmoledTheme) {
                    return getDarkDynamicColorScheme(context).copy(background = Color.Black, surface = Color.Black)
                }
                return getDarkDynamicColorScheme(context)
            } else {
                return getLightDynamicColorScheme(context)
            }
        } else {
            // Use custom accent color generation
            if (isDarkTheme) {
                val darkScheme = generatePalette(keyColor, true)
                return if (isAmoledTheme) darkScheme.copy(surfaceContainerLow = Color.Black, surface = Color.Black) else darkScheme
            } else {
                return generatePalette(keyColor, false)
            }
        }
    } else {
        // Dynamic Colors OFF → Use original static color schemes
        if (isDarkTheme) {
            if (isAmoledTheme) {
                return darkScheme.copy(surfaceContainerLow = Color.Black, surface = Color.Black)
            }
            return darkScheme
        } else {
            return lightScheme
        }
    }
}

@Composable
fun LilacNotesTheme(
    settingsModel: SettingsViewModel,
    content: @Composable () -> Unit
) {

    val context = LocalContext.current
    val activity = LocalView.current.context as Activity

    val options = settingsModel.settings.value
    val dark = if (options.automaticTheme) isSystemInDarkTheme() else options.darkTheme
    val dynamic = options.dynamicTheme
    LaunchedEffect(activity, dark, options.screenProtection) {
        if (options.screenProtection) activity.window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        WindowCompat.getInsetsController(activity.window, activity.window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
    val scheme = remember(context, dark, dynamic, options.amoledTheme, options.customColor) {
        val base = getColorScheme(context, dark, dynamic, options.amoledTheme,
            Color(options.customColor), options.customColor == -7896468)
        if (dark && options.amoledTheme) base.copy(background = Color.Black, surface = Color.Black) else base
    }
    MaterialTheme(colorScheme = scheme, typography = remember { Typography() }, content = content)
}
