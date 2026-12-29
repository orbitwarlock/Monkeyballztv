package com.cineo.core.data

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.LanguagePreference
import com.cineo.core.model.UserProfile
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.cineoDataStore by preferencesDataStore(name = "cineo_settings")

class SettingsStore(private val context: Context) {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private object Keys {
        val themeId = stringPreferencesKey("theme_id")
        val activePlaylistId = stringPreferencesKey("active_playlist_id")
        val demoCatalogDisabled = booleanPreferencesKey("demo_catalog_disabled")
        val enableTvMaze = booleanPreferencesKey("enable_tvmaze")
        val enableItunes = booleanPreferencesKey("enable_itunes")
        val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
        val omdbApiKey = stringPreferencesKey("omdb_api_key")
        val openSubtitlesApiKey = stringPreferencesKey("opensubtitles_api_key")
        val traktClientId = stringPreferencesKey("trakt_client_id")
        val traktClientSecret = stringPreferencesKey("trakt_client_secret")
        val traktAccessToken = stringPreferencesKey("trakt_access_token")
        val traktRefreshToken = stringPreferencesKey("trakt_refresh_token")
        val traktUsername = stringPreferencesKey("trakt_username")
        val autoPlayNext = booleanPreferencesKey("auto_play_next")
        val hardwareDecoder = booleanPreferencesKey("hardware_decoder")
        val subtitleLang = stringPreferencesKey("subtitle_lang")
        val aspectRatioMode = intPreferencesKey("aspect_ratio_mode")
        val languagePref = stringPreferencesKey("language_pref")
        val liteMode = booleanPreferencesKey("lite_mode")
        val hideAdultCategories = booleanPreferencesKey("hide_adult_categories")
        val pinCode = stringPreferencesKey("pin_code")
        val activeProfileId = stringPreferencesKey("active_profile_id")
        val profilesJson = stringPreferencesKey("profiles_json")
        val hiddenCategories = stringSetPreferencesKey("hidden_categories")
        val excludedSyncCatIds = stringSetPreferencesKey("excluded_sync_cat_ids")
        val languageBackfillDone = booleanPreferencesKey("language_backfill_done")
        val lastSyncMessage = stringPreferencesKey("last_sync_message")
        val lastSyncedAt = longPreferencesKey("last_synced_at")
    }

    val settings: Flow<AppSettings> = context.cineoDataStore.data.map(::decode)

    private fun decode(prefs: Preferences): AppSettings {
        val theme = CineoThemeId.entries.firstOrNull { it.name == prefs[Keys.themeId] } ?: CineoThemeId.DARK_CINEMA
        val langPref = LanguagePreference.entries.firstOrNull { it.name == prefs[Keys.languagePref] } ?: LanguagePreference.EN_THEN_ES
        val profiles = prefs[Keys.profilesJson]?.let { raw ->
            runCatching { json.decodeFromString<List<UserProfile>>(raw) }.getOrNull()
        }?.takeIf { it.isNotEmpty() } ?: listOf(UserProfile())
        return AppSettings(
            themeId = theme,
            activePlaylistId = prefs[Keys.activePlaylistId]?.takeIf { it.isNotBlank() },
            demoCatalogDisabled = prefs[Keys.demoCatalogDisabled] ?: false,
            enableTvMazeEnrichment = prefs[Keys.enableTvMaze] ?: true,
            enableItunesEnrichment = prefs[Keys.enableItunes] ?: true,
            tmdbApiKey = prefs[Keys.tmdbApiKey].orEmpty(),
            omdbApiKey = prefs[Keys.omdbApiKey].orEmpty(),
            openSubtitlesApiKey = prefs[Keys.openSubtitlesApiKey].orEmpty(),
            traktClientId = prefs[Keys.traktClientId].orEmpty(),
            traktClientSecret = prefs[Keys.traktClientSecret].orEmpty(),
            traktAccessToken = prefs[Keys.traktAccessToken].orEmpty(),
            traktRefreshToken = prefs[Keys.traktRefreshToken].orEmpty(),
            traktUsername = prefs[Keys.traktUsername].orEmpty(),
            autoPlayNextEpisode = prefs[Keys.autoPlayNext] ?: true,
            preferHardwareDecoder = prefs[Keys.hardwareDecoder] ?: true,
            preferredSubtitleLang = prefs[Keys.subtitleLang] ?: "en",
            aspectRatioMode = prefs[Keys.aspectRatioMode] ?: 0,
            languagePreference = langPref,
            liteMode = prefs[Keys.liteMode] ?: false,
            hideAdultCategories = prefs[Keys.hideAdultCategories] ?: true,
            pinCode = prefs[Keys.pinCode].orEmpty(),
            activeProfileId = prefs[Keys.activeProfileId]?.takeIf { it.isNotBlank() } ?: "default",
            profiles = profiles,
            hiddenCategoryNames = prefs[Keys.hiddenCategories].orEmpty(),
            excludedSyncCategoryIds = prefs[Keys.excludedSyncCatIds].orEmpty(),
            languageBackfillDone = prefs[Keys.languageBackfillDone] ?: false,
            lastSyncMessage = prefs[Keys.lastSyncMessage] ?: "Monkeyballz TV demo catalog ready",
            lastSyncedAt = prefs[Keys.lastSyncedAt] ?: 0L,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.cineoDataStore.edit { prefs ->
            val next = transform(decode(prefs))
            prefs[Keys.themeId] = next.themeId.name
            prefs[Keys.demoCatalogDisabled] = next.demoCatalogDisabled
            val nextPlaylistId = next.activePlaylistId
            if (nextPlaylistId == null) prefs.remove(Keys.activePlaylistId)
            else prefs[Keys.activePlaylistId] = nextPlaylistId
            prefs[Keys.enableTvMaze] = next.enableTvMazeEnrichment
            prefs[Keys.enableItunes] = next.enableItunesEnrichment
            prefs[Keys.tmdbApiKey] = next.tmdbApiKey
            prefs[Keys.omdbApiKey] = next.omdbApiKey
            prefs[Keys.openSubtitlesApiKey] = next.openSubtitlesApiKey
            prefs[Keys.traktClientId] = next.traktClientId
            prefs[Keys.traktClientSecret] = next.traktClientSecret
            prefs[Keys.traktAccessToken] = next.traktAccessToken
            prefs[Keys.traktRefreshToken] = next.traktRefreshToken
            prefs[Keys.traktUsername] = next.traktUsername
            prefs[Keys.autoPlayNext] = next.autoPlayNextEpisode
            prefs[Keys.hardwareDecoder] = next.preferHardwareDecoder
            prefs[Keys.subtitleLang] = next.preferredSubtitleLang
            prefs[Keys.aspectRatioMode] = next.aspectRatioMode
            prefs[Keys.languagePref] = next.languagePreference.name
            prefs[Keys.liteMode] = next.liteMode
            prefs[Keys.hideAdultCategories] = next.hideAdultCategories
            prefs[Keys.pinCode] = next.pinCode
            prefs[Keys.activeProfileId] = next.activeProfileId
            prefs[Keys.profilesJson] = json.encodeToString(next.profiles)
            prefs[Keys.hiddenCategories] = next.hiddenCategoryNames
            prefs[Keys.excludedSyncCatIds] = next.excludedSyncCategoryIds
            prefs[Keys.languageBackfillDone] = next.languageBackfillDone
            prefs[Keys.lastSyncMessage] = next.lastSyncMessage
            prefs[Keys.lastSyncedAt] = next.lastSyncedAt
        }
    }
}
