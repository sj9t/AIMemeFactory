package com.aimemefactory.data.local.datastore

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aimemefactory.domain.model.ExportFormat
import com.aimemefactory.domain.model.ThemeMode
import com.aimemefactory.domain.model.UserPreferences
import com.aimemefactory.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.userPreferencesDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "ai_meme_factory_prefs",
)

class UserPreferencesDataStore(
    private val context: Context,
) : SettingsRepository {

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val DEFAULT_EXPORT_FORMAT = stringPreferencesKey("default_export_format")
    }

    override val preferences: Flow<UserPreferences> = context.userPreferencesDataStore.data.map { prefs ->
        val theme = prefs[Keys.THEME_MODE]?.let { raw ->
            ThemeMode.entries.firstOrNull { it.name == raw }
        } ?: ThemeMode.SYSTEM

        val format = prefs[Keys.DEFAULT_EXPORT_FORMAT]?.let { raw ->
            ExportFormat.entries.firstOrNull { it.name == raw }
        } ?: ExportFormat.PNG

        UserPreferences(
            themeMode = theme,
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            defaultExportFormat = format,
        )
    }

    override suspend fun setThemeMode(mode: ThemeMode) {
        context.userPreferencesDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    override suspend fun setUseDynamicColor(enabled: Boolean) {
        context.userPreferencesDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    override suspend fun setDefaultExportFormat(format: ExportFormat) {
        context.userPreferencesDataStore.edit { it[Keys.DEFAULT_EXPORT_FORMAT] = format.name }
    }
}
