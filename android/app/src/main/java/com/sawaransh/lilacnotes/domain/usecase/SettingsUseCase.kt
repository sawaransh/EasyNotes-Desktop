package com.sawaransh.lilacnotes.domain.usecase

import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.sawaransh.lilacnotes.data.repository.SettingsRepositoryImpl
import com.sawaransh.lilacnotes.domain.model.Settings
import javax.inject.Inject

class SettingsUseCase @Inject constructor(private val repository: SettingsRepositoryImpl) {
    // The version 17 release used minified field names as DataStore keys.
    // Read them on upgrade, then retire them atomically on the next save.
    private val legacy = listOf(
        "defaultRouteType", "passcode", "fingerprint", "pattern", "viewMode", "automaticTheme",
        "darkTheme", "dynamicTheme", "amoledTheme", "customColor", "minimalisticMode",
        "extremeAmoledMode", "isMarkdownEnabled", "screenProtection", "encryptBackup",
        "sortDescending", "vaultSettingEnabled", "editMode", "gallerySync", "showOnlyTitle",
        "termsOfService", "useMonoSpaceFont", "lockImmediately", "cornerRadius",
        "disableSwipeInEditMode", "makeSearchBarLonger", "fontSize"
    ).zip("abcdefghijklmnopqrstuvwxyzA".map { it.toString() }).toMap()
    private val fields = Settings::class.java.declaredFields.filter {
        !java.lang.reflect.Modifier.isStatic(it.modifiers) && !it.isSynthetic
    }.onEach { it.isAccessible = true }

    suspend fun loadSettingsFromRepository(): Settings {
        val values = repository.getPreferences().asMap().mapKeys { it.key.name }
        return Settings().apply {
            for (field in fields) {
                val value = values[field.name] ?: legacy[field.name]?.let { values[it] } ?: continue
                if (field.type == Boolean::class.java && value is Boolean ||
                    field.type == String::class.java && value is String ||
                    field.type == Int::class.java && value is Int) field.set(this, value)
            }
            // The previous automatic mode silently enabled wallpaper colors.
            if ("dynamicTheme" !in values && automaticTheme && customColor == -7896468)
                dynamicTheme = false
        }
    }

    suspend fun saveSettingsToRepository(settings: Settings) {
        repository.updateSettings { preferences ->
            for (field in fields) {
                val name = field.name
                legacy[name]?.let { preferences.remove(stringPreferencesKey(it)) }
                when (val value = field.get(settings)) {
                    is Boolean -> preferences[booleanPreferencesKey(name)] = value
                    is Int -> preferences[intPreferencesKey(name)] = value
                    is String -> preferences[stringPreferencesKey(name)] = value
                    null -> preferences.remove(stringPreferencesKey(name))
                }
            }
        }
    }
}
