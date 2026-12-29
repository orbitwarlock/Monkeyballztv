package com.cineo.core.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.LanguagePreference
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.cineoDataStore by preferencesDataStore(name = "cineo_settings")

class SettingsStore(private val context: Context) {
    private object Keys {
        val themeId = stringPreferencesKey("theme_id")
        val activePlaylistId = stringPreferencesKey("active_playlist_id")
        val demoCatalogDisabled = booleanPreferencesKey("demo_catalog_disabled")
        val enableTvMaze = booleanPreferencesKey("enable_tvmaze")
        val enableItunes = booleanPreferencesKey("enable_itunes")
        val tmdbApiKey = stringPreferencesKey("tmdb_api_key")
        val omdbApiKey = stringPreferencesKey("omdb_api_key")
        val traktClientId = stringPreferencesKey("trakt_client_id")
        val traktClientSecret = stringPreferencesKey("trakt_client_secret")
        val traktAccessToken = stringPreferencesKey("trakt_access_token")
        val traktRefreshToken = stringPreferencesKey("trakt_refresh_token")
        val traktUsername = stringPreferencesKey("trakt_username")
        val autoPlayNext = booleanPreferencesKey("auto_play_next")
        val hardwareDecoder = booleanPreferencesKey("hardware_decoder")
        val subtitleLang = stringPreferencesKey("subtitle_lang")
        val languagePref = stringPreferencesKey("language_pref")
        val liteMode = booleanPreferencesKey("lite_mode")
        val languageBackfillDone = booleanPreferencesKey("language_backfill_done")
        val lastSyncMessage = stringPreferencesKey("last_sync_message")
        val lastSyncedAt = longPreferencesKey("last_synced_at")
    }

    val settings: Flow<AppSettings> = context.cineoDataStore.data.map { prefs ->
        val themeName = prefs[Keys.themeId] ?: CineoThemeId.DARK_CINEMA.name
        val theme = CineoThemeId.entries.firstOrNull { it.name == themeName } ?: CineoThemeId.DARK_CINEMA
        val langName = prefs[Keys.languagePref] ?: LanguagePreference.EN_THEN_ES.name
        val langPref = LanguagePreference.entries.firstOrNull { it.name == langName } ?: LanguagePreference.EN_THEN_ES
        AppSettings(
            themeId = theme,
            activePlaylistId = prefs[Keys.activePlaylistId]?.takeIf { it.isNotBlank() },
            demoCatalogDisabled = prefs[Keys.demoCatalogDisabled] ?: false,
            enableTvMazeEnrichment = prefs[Keys.enableTvMaze] ?: true,
            enableItunesEnrichment = prefs[Keys.enableItunes] ?: true,
            tmdbApiKey = prefs[Keys.tmdbApiKey].orEmpty(),
            omdbApiKey = prefs[Keys.omdbApiKey].orEmpty(),
            traktClientId = prefs[Keys.traktClientId].orEmpty(),
            traktClientSecret = prefs[Keys.traktClientSecret].orEmpty(),
            traktAccessToken = prefs[Keys.traktAccessToken].orEmpty(),
            traktRefreshToken = prefs[Keys.traktRefreshToken].orEmpty(),
            traktUsername = prefs[Keys.traktUsername].orEmpty(),
            autoPlayNextEpisode = prefs[Keys.autoPlayNext] ?: true,
            preferHardwareDecoder = prefs[Keys.hardwareDecoder] ?: true,
            preferredSubtitleLang = prefs[Keys.subtitleLang] ?: "en",
            languagePreference = langPref,
            liteMode = prefs[Keys.liteMode] ?: false,
            languageBackfillDone = prefs[Keys.languageBackfillDone] ?: false,
            lastSyncMessage = prefs[Keys.lastSyncMessage] ?: "Monkeyballz TV demo catalog ready",
            lastSyncedAt = prefs[Keys.lastSyncedAt] ?: 0L,
        )
    }

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.cineoDataStore.edit { prefs ->
            val current = AppSettings(
                themeId = CineoThemeId.entries.firstOrNull { it.name == prefs[Keys.themeId] } ?: CineoThemeId.DARK_CINEMA,
                activePlaylistId = prefs[Keys.activePlaylistId]?.takeIf { it.isNotBlank() },
                demoCatalogDisabled = prefs[Keys.demoCatalogDisabled] ?: false,
                enableTvMazeEnrichment = prefs[Keys.enableTvMaze] ?: true,
                enableItunesEnrichment = prefs[Keys.enableItunes] ?: true,
                tmdbApiKey = prefs[Keys.tmdbApiKey].orEmpty(),
                omdbApiKey = prefs[Keys.omdbApiKey].orEmpty(),
                traktClientId = prefs[Keys.traktClientId].orEmpty(),
                traktClientSecret = prefs[Keys.traktClientSecret].orEmpty(),
                traktAccessToken = prefs[Keys.traktAccessToken].orEmpty(),
                traktRefreshToken = prefs[Keys.traktRefreshToken].orEmpty(),
                traktUsername = prefs[Keys.traktUsername].orEmpty(),
                autoPlayNextEpisode = prefs[Keys.autoPlayNext] ?: true,
                preferHardwareDecoder = prefs[Keys.hardwareDecoder] ?: true,
                preferredSubtitleLang = prefs[Keys.subtitleLang] ?: "en",
                languagePreference = LanguagePreference.entries.firstOrNull { it.name == prefs[Keys.languagePref] } ?: LanguagePreference.EN_THEN_ES,
                liteMode = prefs[Keys.liteMode] ?: false,
                languageBackfillDone = prefs[Keys.languageBackfillDone] ?: false,
                lastSyncMessage = prefs[Keys.lastSyncMessage] ?: "Monkeyballz TV demo catalog ready",
                lastSyncedAt = prefs[Keys.lastSyncedAt] ?: 0L,
            )
            val next = transform(current)
            prefs[Keys.themeId] = next.themeId.name
            prefs[Keys.demoCatalogDisabled] = next.demoCatalogDisabled
            val nextPlaylistId = next.activePlaylistId
            if (nextPlaylistId == null) prefs.remove(Keys.activePlaylistId)
            else prefs[Keys.activePlaylistId] = nextPlaylistId
            prefs[Keys.enableTvMaze] = next.enableTvMazeEnrichment
            prefs[Keys.enableItunes] = next.enableItunesEnrichment
            prefs[Keys.tmdbApiKey] = next.tmdbApiKey
            prefs[Keys.omdbApiKey] = next.omdbApiKey
            prefs[Keys.traktClientId] = next.traktClientId
            prefs[Keys.traktClientSecret] = next.traktClientSecret
            prefs[Keys.traktAccessToken] = next.traktAccessToken
            prefs[Keys.traktRefreshToken] = next.traktRefreshToken
            prefs[Keys.traktUsername] = next.traktUsername
            prefs[Keys.autoPlayNext] = next.autoPlayNextEpisode
            prefs[Keys.hardwareDecoder] = next.preferHardwareDecoder
            prefs[Keys.subtitleLang] = next.preferredSubtitleLang
            prefs[Keys.languagePref] = next.languagePreference.name
            prefs[Keys.liteMode] = next.liteMode
            prefs[Keys.languageBackfillDone] = next.languageBackfillDone
            prefs[Keys.lastSyncMessage] = next.lastSyncMessage
            prefs[Keys.lastSyncedAt] = next.lastSyncedAt
        }
    }
}
