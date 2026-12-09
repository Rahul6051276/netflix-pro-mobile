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

enum class VideoDecoderMode(
    val shortLabel: String,
    val title: String,
    val description: String
) {
    AUTO(
        shortLabel = "AUTO",
        title = "Auto (HW + SW)",
        description = "Automatically picks the best hardware or software decoder for each video"
    ),
    HW(
        shortLabel = "HW",
        title = "HW (Hardware)",
        description = "Permanently uses hardware acceleration for smooth HD/4K playback"
    ),
    SW(
        shortLabel = "SW",
        title = "SW (Software)",
        description = "Permanently uses software decoding for tricky or unsupported codecs"
    );

    companion object {
        fun fromStored(raw: String?): VideoDecoderMode =
            entries.firstOrNull { it.name.equals(raw?.trim(), ignoreCase = true) } ?: AUTO
    }
}

data class AppPreferences(
    val gistUrl: String = SettingsDataStore.DEFAULT_GIST_URL,
    val gistEnabled: Boolean = true,
    val filterDailySoaps: Boolean = true,
    val preferHindiAudio: Boolean = true,
    val videoDecoderMode: VideoDecoderMode = VideoDecoderMode.AUTO,
    val hwTunnelingEnabled: Boolean = false
)

class SettingsDataStore(private val context: Context) {

    val preferencesFlow: Flow<AppPreferences> = context.netflixProDataStore.data.map { prefs ->
        AppPreferences(
            gistUrl = normalizeGistUrl(prefs[KEY_GIST_URL]),
            gistEnabled = prefs[KEY_GIST_ENABLED] ?: true,
            filterDailySoaps = prefs[KEY_FILTER_SOAPS] ?: true,
            preferHindiAudio = prefs[KEY_PREFER_HINDI] ?: true,
            videoDecoderMode = VideoDecoderMode.fromStored(prefs[KEY_VIDEO_DECODER_MODE]),
            hwTunnelingEnabled = prefs[KEY_HW_TUNNELING_ENABLED] ?: false
        )
    }

    suspend fun currentPreferences(): AppPreferences = preferencesFlow.first()

    suspend fun saveGistUrl(url: String) {
        val cleaned = normalizeGistUrl(url)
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

    suspend fun setVideoDecoderMode(mode: VideoDecoderMode) {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_VIDEO_DECODER_MODE] = mode.name
        }
    }

    suspend fun setHwTunnelingEnabled(enabled: Boolean) {
        context.netflixProDataStore.edit { prefs ->
            prefs[KEY_HW_TUNNELING_ENABLED] = enabled
        }
    }

    companion object {
        const val DEFAULT_GIST_URL =
            "https://gist.githubusercontent.com/Rahul6051276/239654d65b2124bffd0ea21b5251dc02/raw/providers.json"

        private const val DEFAULT_GIST_BASE =
            "https://gist.githubusercontent.com/Rahul6051276/239654d65b2124bffd0ea21b5251dc02"
        private const val DEFAULT_GIST_WEB =
            "https://gist.github.com/Rahul6051276/239654d65b2124bffd0ea21b5251dc02"

        /**
         * Trims whitespace/accidental line breaks without ever stripping `/raw/providers.json`.
         * Automatically repairs truncated copies of the default Gist URL back to the full raw URL.
         */
        fun normalizeGistUrl(raw: String?): String {
            val cleaned = raw
                .orEmpty()
                .replace("\r", "")
                .replace("\n", "")
                .trim()
            if (cleaned.isBlank()) return DEFAULT_GIST_URL

            val withoutTrailingSlash = cleaned.trimEnd('/')
            return when {
                withoutTrailingSlash.equals(DEFAULT_GIST_BASE, ignoreCase = true) ||
                    withoutTrailingSlash.equals("$DEFAULT_GIST_BASE/raw", ignoreCase = true) ||
                    withoutTrailingSlash.equals(DEFAULT_GIST_WEB, ignoreCase = true) ||
                    withoutTrailingSlash.equals("$DEFAULT_GIST_WEB/raw", ignoreCase = true) -> DEFAULT_GIST_URL
                else -> cleaned
            }
        }

        private val KEY_GIST_URL = stringPreferencesKey("gist_url")
        private val KEY_GIST_ENABLED = booleanPreferencesKey("gist_enabled")
        private val KEY_FILTER_SOAPS = booleanPreferencesKey("filter_daily_soaps")
        private val KEY_PREFER_HINDI = booleanPreferencesKey("prefer_hindi_audio")
        private val KEY_VIDEO_DECODER_MODE = stringPreferencesKey("video_decoder_mode")
        private val KEY_HW_TUNNELING_ENABLED = booleanPreferencesKey("hw_tunneling_enabled")
    }
}
