package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.mediaXDataStore: DataStore<Preferences> by preferencesDataStore(name = "mediax_prefs")

enum class ThemeMode {
    DARK,
    LIGHT,
    SYSTEM
}

class MediaXPreferences(private val context: Context) {
    private object Keys {
        val RUNTIME_INITIALIZED = booleanPreferencesKey("runtime_initialized")
        val ADVANCED_MODE = booleanPreferencesKey("advanced_mode")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val TERMUX_AUTHORIZED = booleanPreferencesKey("termux_authorized")
        val TERMUX_WIZARD_COMPLETED = booleanPreferencesKey("termux_wizard_completed")
        val ALL_ENGINES_INSTALLED = booleanPreferencesKey("all_engines_installed")
    }

    val isRuntimeInitialized: Flow<Boolean> = context.mediaXDataStore.data.map { prefs ->
        prefs[Keys.RUNTIME_INITIALIZED] ?: false
    }

    val isAdvancedMode: Flow<Boolean> = context.mediaXDataStore.data.map { prefs ->
        prefs[Keys.ADVANCED_MODE] ?: false
    }

    val themeMode: Flow<ThemeMode> = context.mediaXDataStore.data.map { prefs ->
        runCatching { ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.DARK.name) }
            .getOrDefault(ThemeMode.DARK)
    }

    val isTermuxAuthorized: Flow<Boolean> = context.mediaXDataStore.data.map { prefs ->
        prefs[Keys.TERMUX_AUTHORIZED] ?: false
    }

    val isTermuxWizardCompleted: Flow<Boolean> = context.mediaXDataStore.data.map { prefs ->
        prefs[Keys.TERMUX_WIZARD_COMPLETED] ?: false
    }

    val areAllEnginesInstalled: Flow<Boolean> = context.mediaXDataStore.data.map { prefs ->
        prefs[Keys.ALL_ENGINES_INSTALLED] ?: false
    }

    suspend fun setRuntimeInitialized(initialized: Boolean) {
        context.mediaXDataStore.edit { it[Keys.RUNTIME_INITIALIZED] = initialized }
    }

    suspend fun setAdvancedMode(advanced: Boolean) {
        context.mediaXDataStore.edit { it[Keys.ADVANCED_MODE] = advanced }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.mediaXDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setTermuxAuthorized(authorized: Boolean) {
        context.mediaXDataStore.edit { it[Keys.TERMUX_AUTHORIZED] = authorized }
    }

    suspend fun setTermuxWizardCompleted(completed: Boolean) {
        context.mediaXDataStore.edit { it[Keys.TERMUX_WIZARD_COMPLETED] = completed }
    }

    suspend fun setAllEnginesInstalled(installed: Boolean) {
        context.mediaXDataStore.edit { it[Keys.ALL_ENGINES_INSTALLED] = installed }
    }
}
