package com.sawaransh.lilacnotes.presentation.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Work
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.res.vectorResource
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.presentation.components.material.MaterialScaffold
import com.sawaransh.lilacnotes.presentation.components.material.MaterialBar
import com.sawaransh.lilacnotes.presentation.navigation.NavRoutes
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.SectionBlock
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.SettingSection
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import com.sawaransh.lilacnotes.core.constant.ConnectionConst

@Composable
fun SettingsScaffold(
    settingsViewModel: SettingsViewModel,
    title: String,
    onBackNavClicked: () -> Unit,
    content: @Composable () -> Unit
) {
    MaterialScaffold(
        topBar = {
            key(settingsViewModel.settings.value) {
                MaterialBar(
                    title = title,
                    onBackNavClicked = onBackNavClicked
                )
            }
        },
        content = {
            Box(Modifier.padding(16.dp, 8.dp, 16.dp)) {
                content()
            }
        }
    )
}

@Composable
fun MainSettings(settingsViewModel: SettingsViewModel, navController: NavController) {
    val links = LocalUriHandler.current
    SettingsScaffold(
        settingsViewModel = settingsViewModel,
        title = stringResource(id = R.string.screen_settings),
        onBackNavClicked = { navController.navigateUp() }
    ) {
        LazyColumn(
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    androidx.compose.foundation.Image(painterResource(R.drawable.splash_icon), null, Modifier.size(68.dp))
                    Text("Lilac Notes", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(vertical = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(modifier = Modifier.weight(1f), onClick = { links.openUri(ConnectionConst.GITHUB_SOURCE_CODE) }) {
                            Text(stringResource(R.string.source_code))
                        }
                        FilledTonalButton(modifier = Modifier.weight(1f), onClick = { links.openUri(ConnectionConst.GITHUB_FEATURE_REQUEST) }) {
                            Text("Feedback")
                        }
                    }
                }
            }
            item {
                SectionBlock(
                    listOf(
                        SettingSection(
                            title = stringResource(id = R.string.color_styles),
                            features = listOf(
                                stringResource(R.string.description_color_styles)
                            ),
                            icon = Icons.Rounded.Palette,
                            onClick = { navController.navigate(NavRoutes.ColorStyles.route) }
                        ),
                        SettingSection(
                            title = stringResource(id = R.string.Behavior),
                            features = listOf(
                                stringResource(R.string.markdown), stringResource(R.string.gallery_sync)
                            ),
                            icon = Icons.Rounded.TextFields,
                            onClick = { navController.navigate(NavRoutes.Markdown.route) }
                        ),
                        SettingSection(
                            title = stringResource(id = R.string.language),
                            features = listOf(
                                stringResource(R.string.description_language)
                            ),
                            icon = Icons.Rounded.Language,
                            onClick = { navController.navigate(NavRoutes.Language.route) }
                        )
                    )
                )
            }
            item {
                SectionBlock(
                    listOf(
                        SettingSection(
                            title = "Desktop sync",
                            features = listOf("Sync Lilac Notes across devices"),
                            icon = Icons.Rounded.Cloud,
                            onClick = { navController.navigate(NavRoutes.Sync.route) }
                        ),
                        SettingSection(
                            title = stringResource(id = R.string.backup),
                            features = listOf(
                                stringResource(R.string.restore), stringResource(R.string.encrypt_databse)
                            ),
                            icon = Icons.Rounded.Cloud,
                            onClick = { navController.navigate(NavRoutes.Cloud.route) }
                        ),
                        SettingSection(
                            title = stringResource(id = R.string.privacy),
                            features = listOf(
                                stringResource(id = R.string.screen_protection)
                            ),
                            icon = ImageVector.vectorResource(id = R.drawable.incognito_fill),
                            onClick = { navController.navigate(NavRoutes.Privacy.route) }
                        ),
                        SettingSection(
                            title = stringResource(id = R.string.tools),
                            features = listOf(
                                stringResource(R.string.description_tools)
                            ),
                            icon = Icons.Rounded.Work,
                            onClick = { navController.navigate(NavRoutes.Tools.route) }
                        )
                    )
                )
            }
            item {
                SectionBlock(
                    listOf(
                        SettingSection(
                            title = stringResource(id = R.string.about),
                            features = listOf(
                                stringResource(R.string.description_about)
                            ),
                            icon = Icons.Rounded.Info,
                            onClick = { navController.navigate(NavRoutes.About.route) }
                        )
                    )
                )
            }
        }
    }
}
