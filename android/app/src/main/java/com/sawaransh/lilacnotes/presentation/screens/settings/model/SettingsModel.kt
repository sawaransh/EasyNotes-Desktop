package com.sawaransh.lilacnotes.presentation.screens.settings.model

import android.content.Context
import com.sawaransh.lilacnotes.presentation.Status
import android.net.Uri
import com.sawaransh.lilacnotes.widget.NotesWidget
import com.sawaransh.lilacnotes.widget.hidePreviews
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.mutableStateOf
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.sawaransh.lilacnotes.BuildConfig
import com.sawaransh.lilacnotes.R
import com.sawaransh.lilacnotes.data.repository.ImportExportRepository
import com.sawaransh.lilacnotes.data.repository.BackupResult
import com.sawaransh.lilacnotes.domain.model.Settings
import com.sawaransh.lilacnotes.domain.usecase.ImportExportUseCase
import com.sawaransh.lilacnotes.domain.usecase.ImportResult
import com.sawaransh.lilacnotes.domain.usecase.NoteUseCase
import com.sawaransh.lilacnotes.domain.usecase.SettingsUseCase
import com.sawaransh.lilacnotes.presentation.components.GalleryObserver
import com.sawaransh.lilacnotes.presentation.navigation.NavRoutes
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserException
import java.io.IOException
import javax.inject.Inject


@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val application: android.app.Application,
    val galleryObserver: GalleryObserver,
    val backup: ImportExportRepository,
    private val settingsUseCase: SettingsUseCase,
    val noteUseCase: NoteUseCase,
    private val importExportUseCase: ImportExportUseCase,
) : ViewModel() {
    var defaultRoute: String? = null

    fun loadDefaultRoute() {
        if (_settings.value.fingerprint == false && _settings.value.passcode == null && _settings.value.pattern == null) {
            defaultRoute = NavRoutes.Home.route
        } else {
            defaultRoute = _settings.value.defaultRouteType

        }
    }

    fun updateDefaultRoute(route: String) {
        _settings.value = _settings.value.copy(defaultRouteType = route)
        update(settings.value.copy(defaultRouteType = route))
    }

    val databaseUpdate = mutableStateOf(false)
    var password : String? = null

    private val _settings = mutableStateOf(Settings())
    var settings: State<Settings> = _settings

    private suspend fun loadSettings() {
        val loadedSettings = settingsUseCase.loadSettingsFromRepository()
        _settings.value = loadedSettings
        if (_settings.value.fingerprint == false && _settings.value.passcode == null && _settings.value.pattern == null) {

            defaultRoute = NavRoutes.Home.route
        } else {
            defaultRoute = loadedSettings.defaultRouteType
        }
    }

    fun update(newSettings: Settings) {
        val privacyChanged = _settings.value.hidePreviews != newSettings.hidePreviews
        _settings.value = newSettings.copy()
        viewModelScope.launch {
            settingsUseCase.saveSettingsToRepository(newSettings)
            if (privacyChanged) NotesWidget.refresh(application)
        }
    }


    fun onExportBackup(uri: Uri, context: Context) {
        viewModelScope.launch {
            val result = backup.exportBackup(uri, password)
            handleBackupResult(result, context)
            databaseUpdate.value = true
        }
    }

    fun onImportBackup(uri: Uri, context: Context) {
        viewModelScope.launch {
            val result = backup.importBackup(uri, password)
            if (result is BackupResult.Success) NotesWidget.refresh(application, reset = true)
            handleBackupResult(result, context, restoring = true)
            databaseUpdate.value = true
        }
    }

    fun onImportFiles(uris: List<Uri>, context: Context) {
        viewModelScope.launch {
            importExportUseCase.importNotes(uris) { result ->
                handleImportResult(result, context)
            }
        }
    }

    // Taken from: https://stackoverflow.com/questions/74114067/get-list-of-locales-from-locale-config-in-android-13
    private fun getLocaleListFromXml(context: Context): LocaleListCompat {
        val tagsList = mutableListOf<CharSequence>()
        try {
            val xpp: XmlPullParser = context.resources.getXml(R.xml.locales_config)
            while (xpp.eventType != XmlPullParser.END_DOCUMENT) {
                if (xpp.eventType == XmlPullParser.START_TAG) {
                    if (xpp.name == "locale") {
                        tagsList.add(xpp.getAttributeValue(0))
                    }
                }
                xpp.next()
            }
        } catch (e: XmlPullParserException) {
            e.printStackTrace()
        } catch (e: IOException) {
            e.printStackTrace()
        }

        return LocaleListCompat.forLanguageTags(tagsList.joinToString(","))
    }

    fun getSupportedLanguages(context: Context): Map<String, String> {
        val localeList = getLocaleListFromXml(context)
        val map = mutableMapOf<String, String>()

        for (a in 0 until localeList.size()) {
            localeList[a].let {
                it?.let { it1 -> map.put(it1.getDisplayName(it), it.toLanguageTag()) }
            }
        }
        return map
    }

    private fun handleBackupResult(result: BackupResult, context: Context, restoring: Boolean = false) {
        when (result) {
            is BackupResult.Success -> Status.show(if (restoring) "Backup restored" else "Backup complete")
            is BackupResult.Error -> Status.show("Couldn’t complete backup. Check the file and try again.", true)
            BackupResult.BadPassword -> Status.show(context.getString(R.string.detabase_restore_error), true)
        }
    }

    private fun handleImportResult(result: ImportResult, context: Context) {
        val text = when (result.successful) {
            0 -> R.string.file_import_error
            result.total -> R.string.file_import_success
            else -> R.string.file_import_partial_error
        }
        Status.show(context.getString(text), text != R.string.file_import_success)
    }

    val version: String = BuildConfig.VERSION_NAME
    val build: String = BuildConfig.BUILD_TYPE

    init {
        runBlocking {
            loadSettings()
        }
    }
}
