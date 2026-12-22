package com.sawaransh.lilacnotes.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.lifecycleScope
import com.sawaransh.lilacnotes.App
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.data.repository.SettingsRepositoryImpl
import com.sawaransh.lilacnotes.domain.usecase.SettingsUseCase
import com.sawaransh.lilacnotes.presentation.components.material.MaterialScaffold
import com.sawaransh.lilacnotes.presentation.components.material.MaterialBar
import com.sawaransh.lilacnotes.presentation.screens.settings.model.SettingsViewModel
import com.sawaransh.lilacnotes.presentation.theme.LilacNotesTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class NotesWidgetActivity : ComponentActivity() {
    @Inject lateinit var repository: SettingsRepositoryImpl
    private var started = false

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
        setResult(RESULT_CANCELED, result)
        if (id !in NotesWidget.ids(this)) {
            finish()
            return
        }
        setContent {
            val model = hiltViewModel<SettingsViewModel>()
            LilacNotesTheme(settingsModel = model) {
                MaterialScaffold(topBar = {
                    MaterialBar(title = stringResource(R.string.select_note), onBackNavClicked = { finish() })
                }) {
                    if (model.settings.value.hidePreviews) {
                        Text(stringResource(R.string.widget_privacy), Modifier.padding(20.dp))
                        return@MaterialScaffold
                    }
                    val choices = remember { (application as App).notes.noteDao().widgetChoices() }
                    val notes by choices.collectAsState(initial = emptyList())
                    LazyColumn(contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        item {
                            Text(stringResource(if (notes.isEmpty()) R.string.widget_no_notes else R.string.widget_privacy),
                                Modifier.padding(bottom = 12.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                        items(notes, key = { it.id }) { note ->
                            Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surfaceContainer,
                                onClick = {
                                    if (!started) lifecycleScope.launch {
                                        started = true
                                        if (id in NotesWidget.ids(this@NotesWidgetActivity) &&
                                            !SettingsUseCase(repository).loadSettingsFromRepository().hidePreviews) {
                                            repository.putInt(NotesWidgetReceiver.WIDGET_PREFERENCE + id, note.id)
                                            NotesWidget.refresh(application)
                                            setResult(RESULT_OK, result)
                                        }
                                        finish()
                                    }
                                }) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text(note.name.ifBlank { stringResource(R.string.widget_untitled) },
                                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(NotesWidget.preview(note.description), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
