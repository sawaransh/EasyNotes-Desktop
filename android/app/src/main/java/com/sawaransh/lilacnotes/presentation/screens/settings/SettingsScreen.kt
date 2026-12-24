package com.sawaransh.lilacnotes.presentation.screens.settings

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.core.constant.ConnectionConst
import com.sawaransh.lilacnotes.presentation.Status
import com.sawaransh.lilacnotes.presentation.components.material.MaterialScaffold
import com.sawaransh.lilacnotes.presentation.navigation.NavRoutes
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.SectionBlock
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.settingsSurface
import com.sawaransh.lilacnotes.presentation.screens.settings.widgets.SettingSection
import com.sawaransh.lilacnotes.widget.AddNoteReceiver
import com.sawaransh.lilacnotes.widget.NotesWidgetReceiver
import com.sawaransh.lilacnotes.widget.hidePreviews

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScaffold(
    settingsViewModel: SettingsViewModel,
    title: String,
    onBackNavClicked: () -> Unit,
    content: @Composable () -> Unit
) {
    MaterialScaffold(
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                navigationIcon = {
                    IconButton(onClick = onBackNavClicked) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.settings_back))
                    }
                },
                title = { Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold) }
            )
        },
        content = {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.TopCenter) {
                Box(Modifier.widthIn(max = 640.dp).padding(horizontal = 16.dp)) { content() }
            }
        }
    )
}

@Composable
fun MainSettings(settingsViewModel: SettingsViewModel, navController: NavController) {
    val links = LocalUriHandler.current
    val radius = settingsViewModel.settings.value.cornerRadius
    var showExport by remember { mutableStateOf(false) }
    if (showExport) {
        com.sawaransh.lilacnotes.sync.ExportNotesSheet(
            notes = settingsViewModel.noteUseCase.notes.filter { !it.encrypted },
            onDismiss = { showExport = false }
        )
    }
    fun open(route: NavRoutes) = { navController.navigate(route.route) { launchSingleTop = true } }
    SettingsScaffold(settingsViewModel, stringResource(R.string.screen_settings), { navController.navigateUp() }) {
        LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)) {
            item {
                Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                    Image(painterResource(R.drawable.splash_icon), null, Modifier.size(72.dp))
                    Text(stringResource(R.string.app_name), fontSize = 21.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(vertical = 10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp),
                            onClick = { navController.navigate(NavRoutes.Support.route) }) {
                            Icon(Icons.Rounded.FavoriteBorder, null, Modifier.size(19.dp))
                            Spacer(Modifier.width(7.dp))
                            Text("Support")
                        }
                        FilledTonalButton(modifier = Modifier.weight(1f), contentPadding = PaddingValues(8.dp),
                            onClick = { links.openUri(ConnectionConst.GITHUB_FEATURE_REQUEST) }) {
                            Icon(Icons.Rounded.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(7.dp))
                            Text(stringResource(R.string.feedback))
                        }
                    }
                }
            }
            item {
                SectionBlock(stringResource(R.string.data_backup), listOf(
                    SettingSection(stringResource(R.string.desktop_sync), Icons.Rounded.CloudSync, open(NavRoutes.Sync)),
                    SettingSection("Export notes", Icons.Rounded.FileDownload, { showExport = true }),
                    SettingSection(stringResource(R.string.backup), Icons.Rounded.Backup, open(NavRoutes.Cloud)),
                    SettingSection("Trash", Icons.Rounded.Delete, open(NavRoutes.Trash))
                ), radius)
            }
            item {
                SectionBlock(stringResource(R.string.screen_settings), listOf(
                    SettingSection(stringResource(R.string.color_styles), Icons.Rounded.Palette, open(NavRoutes.ColorStyles)),
                    SettingSection(stringResource(R.string.Behavior), Icons.Rounded.Tune, open(NavRoutes.Markdown)),
                    SettingSection(stringResource(R.string.privacy), Icons.Rounded.Lock, open(NavRoutes.Privacy)),
                    SettingSection(stringResource(R.string.widgets), Icons.Rounded.Widgets, open(NavRoutes.Widgets)),
                    SettingSection(stringResource(R.string.language), Icons.Rounded.Language, open(NavRoutes.Language)),

                ), radius)
            }
            item {
                SectionBlock(stringResource(R.string.about_updates), listOf(
                    SettingSection("About & GitHub updates", Icons.Rounded.Info, open(NavRoutes.About))
                ), radius)
            }
        }
    }
}

@Composable
fun WidgetSettings(model: SettingsViewModel, nav: NavController) {
    val context = LocalContext.current
    val manager = AppWidgetManager.getInstance(context)
    val hidden = model.settings.value.hidePreviews
    fun pin(provider: Class<*>) {
        val accepted = runCatching {
            manager.requestPinAppWidget(ComponentName(context, provider), null, null)
        }.getOrDefault(false)
        if (!accepted) Status.show(context.getString(R.string.widget_help))
    }
    SettingsScaffold(model, stringResource(R.string.widgets), { nav.navigateUp() }) {
        LazyColumn(contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            item { Text(stringResource(if (manager.isRequestPinAppWidgetSupported) R.string.widget_hint else R.string.widget_help)) }
            items(2) { index ->
                val add = index == 0
                Surface(onClick = { pin(if (add) AddNoteReceiver::class.java else NotesWidgetReceiver::class.java) },
                    enabled = add || !hidden, shape = androidx.compose.foundation.shape.RoundedCornerShape(24.dp),
                    color = settingsSurface()) {
                    Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(painterResource(R.drawable.splash_icon), null, Modifier.size(40.dp))
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(if (add) R.string.new_note else R.string.widget_note),
                                style = MaterialTheme.typography.titleMedium)
                            Text(stringResource(if (add) R.string.widget_add_description else R.string.widget_note_description),
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Icon(if (!add && hidden) Icons.Rounded.Lock else Icons.Rounded.Add, null)
                    }
                }
            }
            item { Text(stringResource(R.string.widget_privacy), color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodyMedium) }
        }
    }
}
