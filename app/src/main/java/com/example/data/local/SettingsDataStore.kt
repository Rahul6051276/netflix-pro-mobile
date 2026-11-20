package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.netflixProDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "netflix_pro_settings"
)

data class AppPreferences(
    val gistUrl: String = SettingsDataStore.DEFAULT_GIST_URL,
    val gistEnabled: Boolean = true,
    val filterDailySoaps: Boolean = true,
    val preferHindiAudio: Boolean = true
)

class SettingsDataStore(private val context: Context) {

    val preferencesFlow: Flow<AppPreferences> = context.netflixProDataStore.data.map { prefs ->
        AppPreferences(
            gistUrl = prefs[KEY_GIST_URL]?.takeIf { it.isNotBlank() } ?: DEFAULT_GIST_URL,
            gistEnabled = prefs[KEY_GIST_ENABLED] ?: true,
            filterDailySoaps = prefs[KEY_FILTER_SOAPS] ?: true,
            preferHindiAudio = prefs[KEY_PREFER_HINDI] ?: true
        )
    }

    suspend fun currentPreferences(): AppPreferences = preferencesFlow.first()

    suspend fun saveGistUrl(url: String) {
        val cleaned = url.trim().ifBlank { DEFAULT_GIST_URL }
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_GIST_URL] = cleaned
        }
    }

    suspend fun resetGistUrl() {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_GIST_URL] = DEFAULT_GIST_URL
        }
    }

    suspend fun setGistEnabled(enabled: Boolean) {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_GIST_ENABLED] = enabled
        }
    }

    suspend fun setFilterDailySoaps(enabled: Boolean) {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_FILTER_SOAPS] = enabled
        }
    }

    suspend fun setPreferHindiAudio(enabled: Boolean) {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_PREFER_HINDI] = enabled
        }
    }

    companion object {
        const val DEFAULT_GIST_URL =
            "https://gist.githubusercontent.com/Rahul6051276/239654d65b2124bffd0ea21b5251dc02/raw/providers.json"

        private val KEY_GIST_URL = stringPreferencesKey("gist_url")
        private val KEY_GIST_ENABLED = booleanPreferencesKey("gist_enabled")
        private val KEY_FILTER_SOAPS = booleanPreferencesKey("filter_daily_soaps")
        private val KEY_PREFER_HINDI = booleanPreferencesKey("prefer_hindi_audio")
    }
}
