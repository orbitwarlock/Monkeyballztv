package com.cineo.core.model

import kotlinx.serialization.Serializable

@Serializable
enum class CineoThemeId(val displayName: String, val subtitle: String, val isDark: Boolean) {
    DARK_CINEMA("Dark Cinema", "Obsidian glow & electric blue", true),
    AMOLED_BLACK("AMOLED Black", "True black for OLED screens", true),
    MIDNIGHT_SLATE("Midnight Slate", "Deep teal slate & amber", true),
    LIGHT_EDITORIAL("Light Editorial", "Clean white discovery mode", false),
}

@Serializable
enum class LanguagePreference(val displayName: String, val subtitle: String, val order: List<String>, val filterOnly: Boolean = false) {
    EN_THEN_ES("English → Spanish", "Show English first, then Spanish", listOf("EN", "ES"), false),
    ES_THEN_EN("Spanish → English", "Show Spanish first, then English", listOf("ES", "EN"), false),
    EN_ONLY("English Only", "Hide non-English releases", listOf("EN"), true),
    ES_ONLY("Spanish Only", "Hide non-Spanish releases", listOf("ES"), true),
    ALL("All Languages", "No language filtering or reordering", emptyList(), false),
}

@Serializable
enum class MediaKind { MOVIE, SERIES }

@Serializable
enum class StreamingService(
    val displayName: String,
    val shortLabel: String,
    val brandHex: Long,
    val tmdbProviderId: Int,
    val keywords: List<String>,
) {
    NETFLIX("Netflix", "Netflix", 0xFFE50914, 8, listOf("netflix", "nf ", "[nf]", "(nf)", "nfx")),
    PRIME("Prime Video", "Prime", 0xFF00A8E1, 9, listOf("prime", "amazon", "amz", "amzn", "prime video")),
    MAX("HBO Max", "Max", 0xFF7B2CBF, 1899, listOf("hbo", "hbo max", "max ", "[max]", "(max)")),
    DISNEY("Disney+", "Disney+", 0xFF113CCF, 337, listOf("disney", "dsnp", "disney+")),
    APPLE_TV("Apple TV+", "Apple TV+", 0xFF1F2937, 350, listOf("apple tv", "atvp", "appletv", "apple+")),
    HULU("Hulu", "Hulu", 0xFF1CE783, 15, listOf("hulu")),
    PARAMOUNT("Paramount+", "Paramount+", 0xFF0064FF, 531, listOf("paramount", "pmtp", "paramount+")),
    PEACOCK("Peacock", "Peacock", 0xFF0F172A, 386, listOf("peacock", "pck")),
}

@Serializable
data class UserProfile(
    val id: String = "default",
    val name: String = "Main",
    val isKids: Boolean = false,
    val avatarHex: Long = 0xFF3B82F6,
)

@Serializable
data class PlaylistAccount(
    val id: String,
    val name: String,
    val serverUrl: String,
    val username: String,
    val password: String,
    val isDemo: Boolean = false,
    val status: String = "Active",
    val expiresAt: Long? = null,
    val maxConnections: Int = 1,
    val activeConnections: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
    val lastSyncedAt: Long = 0L,
    val movieSyncWarning: String = "",
    val seriesSyncWarning: String = "",
)

@Serializable
data class VodCategory(
    val id: String,
    val playlistId: String,
    val kind: MediaKind,
    val name: String,
    val cleanName: String,
)

@Serializable
data class VodSourceOption(
    val playlistId: String,
    val playlistName: String,
    val streamId: String,
    val containerExtension: String,
    val streamUrl: String,
    val qualityLabel: String = "HD",
    val languageCode: String = "OTHER",
    val rawTitle: String = "",
)

@Serializable
data class VodItem(
    val id: String, // unique key: "$playlistId:${kind.name}:$remoteId"
    val remoteId: String,
    val playlistId: String,
    val playlistName: String,
    val kind: MediaKind,
    val rawTitle: String,
    val cleanTitle: String,
    val year: Int? = null,
    val categoryId: String = "",
    val categoryName: String = "",
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val rating: Double? = null,
    val ratingSource: String? = null,
    val genres: List<String> = emptyList(),
    val overview: String = "",
    val cast: List<String> = emptyList(),
    val director: String = "",
    val durationMinutes: Int? = null,
    val contentRating: String = "",
    val trailerUrl: String? = null,
    val qualityTag: String = "",
    val languageCode: String = "OTHER",
    val containerExtension: String = "mp4",
    val streamUrl: String = "",
    val addedAt: Long = 0L,
    val isNew: Boolean = false,
    val seasonCount: Int = 0,
    val metadataSource: String = "Xtream",
    val sourceCount: Int = 1,
    val alternateSources: List<VodSourceOption> = emptyList(),
    val accentHex: Long = 0xFF1E3A8A,
    val secondaryAccentHex: Long = 0xFF312E81,
    val canonicalMergeKey: String = "",
    val providerTags: List<String> = emptyList(),
    val isInWatchlist: Boolean = false,
    val progress: WatchProgress? = null,
) {
    val mergeKey: String
        get() = canonicalMergeKey.ifBlank { TitleCleaner.normalizeKey(cleanTitle, year, kind) }
}

@Serializable
data class VodEpisode(
    val id: String,
    val seriesItemId: String,
    val remoteEpisodeId: String,
    val seasonNumber: Int,
    val episodeNumber: Int,
    val title: String,
    val overview: String = "",
    val stillUrl: String? = null,
    val durationMinutes: Int? = null,
    val airDate: String = "",
    val containerExtension: String = "mp4",
    val streamUrl: String = "",
    val progress: WatchProgress? = null,
)

@Serializable
data class WatchProgress(
    val mediaKey: String,
    val itemId: String,
    val episodeId: String? = null,
    val kind: MediaKind,
    val title: String,
    val subtitle: String = "",
    val artworkUrl: String? = null,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean = false,
    val updatedAt: Long = System.currentTimeMillis(),
) {
    val fraction: Float
        get() = if (durationMs <= 0L) 0f else (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)

    val remainingLabel: String
        get() {
            val remainingMin = ((durationMs - positionMs).coerceAtLeast(0L) / 60_000L)
            return when {
                completed -> "Watched"
                remainingMin >= 60 -> "${remainingMin / 60}h ${remainingMin % 60}m left"
                remainingMin > 0 -> "${remainingMin}m left"
                else -> "Starting"
            }
        }
}

@Serializable
data class MetadataEnrichment(
    val mergeKey: String,
    val source: String,
    val title: String? = null,
    val overview: String? = null,
    val posterUrl: String? = null,
    val backdropUrl: String? = null,
    val rating: Double? = null,
    val ratingSource: String? = null,
    val genres: List<String> = emptyList(),
    val cast: List<String> = emptyList(),
    val contentRating: String = "",
    val year: Int? = null,
    val durationMinutes: Int? = null,
    val trailerUrl: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class AppSettings(
    val themeId: CineoThemeId = CineoThemeId.DARK_CINEMA,
    val activePlaylistId: String? = null,
    val demoCatalogDisabled: Boolean = false,
    val enableTvMazeEnrichment: Boolean = true,
    val enableItunesEnrichment: Boolean = true,
    val tmdbApiKey: String = "",
    val omdbApiKey: String = "",
    val openSubtitlesApiKey: String = "",
    val traktClientId: String = "",
    val traktClientSecret: String = "",
    val traktAccessToken: String = "",
    val traktRefreshToken: String = "",
    val traktUsername: String = "",
    val autoPlayNextEpisode: Boolean = true,
    val preferHardwareDecoder: Boolean = true,
    val preferredSubtitleLang: String = "en",
    val aspectRatioMode: Int = 0,
    val languagePreference: LanguagePreference = LanguagePreference.EN_THEN_ES,
    val liteMode: Boolean = false,
    val hideAdultCategories: Boolean = true,
    val pinCode: String = "",
    val activeProfileId: String = "default",
    val profiles: List<UserProfile> = listOf(UserProfile()),
    val hiddenCategoryNames: Set<String> = emptySet(),
    val excludedSyncCategoryIds: Set<String> = emptySet(),
    val languageBackfillDone: Boolean = false,
    val lastSyncMessage: String = "Monkeyballz TV demo catalog ready",
    val lastSyncedAt: Long = 0L,
)

@Serializable
data class SyncBundle(
    val version: Int = 2,
    val exportedAt: Long = System.currentTimeMillis(),
    val appName: String = "Monkeyballz TV",
    val playlists: List<PlaylistAccount> = emptyList(),
    val watchlistKeys: List<String> = emptyList(),
    val progressList: List<WatchProgress> = emptyList(),
    val themeId: CineoThemeId = CineoThemeId.DARK_CINEMA,
    val languagePreference: LanguagePreference = LanguagePreference.EN_THEN_ES,
    val hiddenCategoryNames: Set<String> = emptySet(),
    val tmdbApiKey: String = "",
    val omdbApiKey: String = "",
    val openSubtitlesApiKey: String = "",
    val traktClientId: String = "",
    val traktAccessToken: String = "",
    val traktUsername: String = "",
)

@Serializable
data class TraktDeviceCode(
    val deviceCode: String,
    val userCode: String,
    val verificationUrl: String,
    val expiresIn: Int,
    val interval: Int,
)

@Serializable
data class PlaybackRequest(
    val itemId: String,
    val episodeId: String? = null,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val startPositionMs: Long,
    val mediaKey: String,
    val kind: MediaKind,
    val artworkUrl: String?,
    val sources: List<VodSourceOption> = emptyList(),
    val nextEpisode: VodEpisode? = null,
    val year: Int? = null,
    val openSubtitlesApiKey: String = "",
    val initialResizeMode: Int = 0,
    val autoPlayNext: Boolean = true,
    val preferredSubtitleLang: String = "en",
)
