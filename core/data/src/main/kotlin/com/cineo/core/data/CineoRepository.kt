package com.cineo.core.data

import android.content.Context
import com.cineo.core.metadata.FreeMetadataEnricher
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.MediaKind
import com.cineo.core.model.MetadataEnrichment
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.SyncBundle
import com.cineo.core.model.TraktDeviceCode
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.model.VodSourceOption
import com.cineo.core.model.WatchProgress
import com.cineo.core.xtream.XtreamClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

data class CineoSnapshot(
    val playlists: List<PlaylistAccount> = emptyList(),
    val categories: List<VodCategory> = emptyList(),
    val items: List<VodItem> = emptyList(),
    val continueWatching: List<WatchProgress> = emptyList(),
    val watchlistItems: List<VodItem> = emptyList(),
    val isLoading: Boolean = false,
    val statusMessage: String? = null,
)

class CineoRepository private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val db = CineoDatabase(appContext)
    private val settingsStore = SettingsStore(appContext)
    private val xtreamClient = XtreamClient()
    private val metadataEnricher = FreeMetadataEnricher()
    private val traktClient = TraktSyncClient()
    private val json = Json { ignoreUnknownKeys = true; prettyPrint = true; encodeDefaults = true }
    private val mutex = Mutex()

    val settings: Flow<AppSettings> = settingsStore.settings

    private val _snapshot = MutableStateFlow(CineoSnapshot(isLoading = true))
    val snapshot: StateFlow<CineoSnapshot> = _snapshot.asStateFlow()

    suspend fun initialize() = withContext(Dispatchers.IO) {
        mutex.withLock {
            if (db.getPlaylists().isEmpty() && !settings.first().demoCatalogDisabled) {
                seedDemoCatalogLocked()
            }
            reloadLocked()
        }
    }

    private fun seedDemoCatalogLocked() {
        val account = DemoCatalogSeeder.playlist()
        val items = DemoCatalogSeeder.items()
        db.replacePlaylistCatalog(account, DemoCatalogSeeder.categories(), items)
        items.filter { it.kind == MediaKind.SERIES }.forEach { series ->
            db.replaceEpisodes(series.id, DemoCatalogSeeder.episodesFor(series.id))
        }
        DemoCatalogSeeder.initialProgress().forEach(db::upsertProgress)
        DemoCatalogSeeder.initialWatchlistKeys().forEach { db.setInWatchlist(it, true) }
    }

    suspend fun restoreDemoCatalog() = withContext(Dispatchers.IO) {
        mutex.withLock {
            settingsStore.update { it.copy(demoCatalogDisabled = false) }
            if (db.getPlaylists().none { it.isDemo }) seedDemoCatalogLocked()
            reloadLocked("Demo catalog restored")
        }
    }

    suspend fun setTheme(themeId: CineoThemeId) {
        settingsStore.update { it.copy(themeId = themeId) }
    }

    suspend fun setActivePlaylist(playlistId: String?) {
        settingsStore.update { it.copy(activePlaylistId = playlistId) }
        withContext(Dispatchers.IO) { mutex.withLock { reloadLocked() } }
    }

    suspend fun updateSettings(transform: (AppSettings) -> AppSettings) {
        settingsStore.update(transform)
    }

    suspend fun addOrSyncPlaylist(
        name: String,
        serverUrl: String,
        username: String,
        password: String,
        existingId: String? = null,
    ): Result<PlaylistAccount> = withContext(Dispatchers.IO) {
        runCatching {
            val account = PlaylistAccount(
                id = existingId ?: UUID.randomUUID().toString(),
                name = name.trim().ifBlank { "IPTV Playlist" },
                serverUrl = serverUrl.trim(),
                username = username.trim(),
                password = password.trim(),
                isDemo = false,
            )
            _snapshot.value = _snapshot.value.copy(isLoading = true, statusMessage = "Syncing ${account.name} VOD...")
            val snap = xtreamClient.syncVodCatalog(account)
            mutex.withLock {
                // Never wipe a previously working catalog because a single endpoint
                // timed out, returned HTML, or supplied incompatible JSON.
                val priorItems = db.getVodItems(account.id)
                val priorCategories = db.getCategories(account.id)
                val keepMovies = if (!snap.moviesFetched) priorItems.filter { it.kind == MediaKind.MOVIE } else emptyList()
                val keepShows = if (!snap.seriesFetched) priorItems.filter { it.kind == MediaKind.SERIES } else emptyList()
                val keepMovieCategories = if (!snap.moviesFetched) priorCategories.filter { it.kind == MediaKind.MOVIE } else emptyList()
                val keepSeriesCategories = if (!snap.seriesFetched) priorCategories.filter { it.kind == MediaKind.SERIES } else emptyList()
                val warning = listOfNotNull(snap.movieWarning, snap.seriesWarning).joinToString(" • ")
                val savedAccount = snap.account.copy(
                    movieCount = if (snap.moviesFetched) snap.account.movieCount else keepMovies.size,
                    seriesCount = if (snap.seriesFetched) snap.account.seriesCount else keepShows.size,
                    movieSyncWarning = snap.movieWarning.orEmpty(),
                    seriesSyncWarning = snap.seriesWarning.orEmpty(),
                )
                db.replacePlaylistCatalog(savedAccount,
                    (snap.categories + keepMovieCategories + keepSeriesCategories).distinctBy { it.id },
                    snap.items + keepMovies + keepShows)
                val summary = "Synced ${savedAccount.movieCount} movies & ${savedAccount.seriesCount} series from ${savedAccount.name}"
                settingsStore.update {
                    it.copy(lastSyncMessage = if (warning.isBlank()) summary else "$summary • $warning",
                        lastSyncedAt = System.currentTimeMillis())
                }
                reloadLocked(statusMessage = if (warning.isBlank()) summary else "$summary • $warning")
            }
            db.getPlaylists().first { it.id == account.id }
        }.onFailure { err ->
            _snapshot.value = _snapshot.value.copy(isLoading = false, statusMessage = err.message ?: "Sync failed")
        }
    }

    suspend fun refreshPlaylist(playlistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val account = db.getPlaylists().firstOrNull { it.id == playlistId } ?: return@withContext Result.failure(IllegalArgumentException("Playlist not found"))
        if (account.isDemo) {
            reloadLocked("Demo catalog refreshed")
            return@withContext Result.success(Unit)
        }
        addOrSyncPlaylist(account.name, account.serverUrl, account.username, account.password, account.id).map { Unit }
    }

    suspend fun removePlaylist(playlistId: String) = withContext(Dispatchers.IO) {
        mutex.withLock {
            val account = db.getPlaylists().firstOrNull { it.id == playlistId } ?: return@withLock
            if (account.isDemo) {
                settingsStore.update { it.copy(demoCatalogDisabled = true) }
            }
            db.deletePlaylist(playlistId)
            val current = settings.first()
            if (current.activePlaylistId == playlistId) {
                settingsStore.update { it.copy(activePlaylistId = null) }
            }
            reloadLocked(if (account.isDemo) "Demo catalog permanently removed (restore in Settings)" else "Playlist removed")
        }
    }

    suspend fun toggleWatchlist(item: VodItem) = withContext(Dispatchers.IO) {
        val newState = !item.isInWatchlist
        mutex.withLock {
            db.setInWatchlist(item.mergeKey, newState)
            reloadLocked()
        }
        val current = settings.first()
        if (current.traktClientId.isNotBlank() && current.traktAccessToken.isNotBlank()) {
            traktClient.pushWatchlistTitle(
                clientId = current.traktClientId,
                accessToken = current.traktAccessToken,
                title = item.cleanTitle,
                year = item.year,
                kind = item.kind,
                add = newState,
            )
        }
    }

    suspend fun saveProgress(progress: WatchProgress) = withContext(Dispatchers.IO) {
        mutex.withLock {
            db.upsertProgress(progress)
            reloadLocked()
        }
        val current = settings.first()
        if (current.traktClientId.isNotBlank() && current.traktAccessToken.isNotBlank()) {
            traktClient.pushProgress(current.traktClientId, current.traktAccessToken, progress)
        }
    }

    suspend fun getItemWithDetails(itemId: String): Pair<VodItem?, List<VodEpisode>> = withContext(Dispatchers.IO) {
        val base = _snapshot.value.items.firstOrNull { it.id == itemId }
            ?: db.getVodItems().firstOrNull { it.id == itemId }
            ?: return@withContext null to emptyList()

        val account = db.getPlaylists().firstOrNull { it.id == base.playlistId }
        val currentSettings = settings.first()
        var mergedItem = base
        var episodes = if (base.kind == MediaKind.SERIES) db.getEpisodes(base.id) else emptyList()

        // 1. Fetch fresh Xtream details (plot, backdrop, cast, episodes) for real servers
        if (account != null && !account.isDemo) {
            if (base.kind == MediaKind.MOVIE) {
                xtreamClient.fetchMovieDetails(account, base.remoteId)?.let { d ->
                    mergedItem = mergedItem.copy(
                        overview = d.overview.ifBlank { mergedItem.overview },
                        backdropUrl = d.backdropUrl ?: mergedItem.backdropUrl,
                        cast = d.cast.ifEmpty { mergedItem.cast },
                        director = d.director.ifBlank { mergedItem.director },
                        genres = d.genres.ifEmpty { mergedItem.genres },
                        durationMinutes = d.durationMinutes ?: mergedItem.durationMinutes,
                        rating = d.rating ?: mergedItem.rating,
                        trailerUrl = d.trailerUrl ?: mergedItem.trailerUrl,
                    )
                    db.upsertVodItem(mergedItem)
                }
            } else {
                xtreamClient.fetchSeriesDetails(account, base.id, base.remoteId)?.let { d ->
                    mergedItem = mergedItem.copy(
                        overview = d.overview.ifBlank { mergedItem.overview },
                        backdropUrl = d.backdropUrl ?: mergedItem.backdropUrl,
                        cast = d.cast.ifEmpty { mergedItem.cast },
                        director = d.director.ifBlank { mergedItem.director },
                        genres = d.genres.ifEmpty { mergedItem.genres },
                        rating = d.rating ?: mergedItem.rating,
                        seasonCount = d.episodes.map { it.seasonNumber }.distinct().size,
                    )
                    if (d.episodes.isNotEmpty()) {
                        episodes = d.episodes
                        db.replaceEpisodes(base.id, d.episodes)
                    }
                    db.upsertVodItem(mergedItem)
                }
            }
        }

        // 2. Enrich from free metadata sources (TVMaze, iTunes, optional TMDB / OMDb)
        val cachedEnrichment = db.getEnrichment(mergedItem.mergeKey)
        val enrichment = cachedEnrichment ?: metadataEnricher.enrich(mergedItem, currentSettings)?.also {
            db.upsertEnrichment(it)
        }
        if (enrichment != null) {
            mergedItem = applyEnrichment(mergedItem, enrichment)
        }

        val progressByEp = db.getProgressList().associateBy { it.episodeId }
        val enrichedEpisodes = episodes.map { ep -> ep.copy(progress = progressByEp[ep.id]) }

        mutex.withLock { reloadLocked() }
        mergedItem to enrichedEpisodes
    }

    suspend fun enrichVisibleCatalog(limit: Int = 12): Int = withContext(Dispatchers.IO) {
        val currentSettings = settings.first()
        var updatedCount = 0
        val candidates = db.getVodItems().take(limit)
        candidates.forEach { item ->
            if (db.getEnrichment(item.mergeKey) == null) {
                metadataEnricher.enrich(item, currentSettings)?.let { enrichment ->
                    db.upsertEnrichment(enrichment)
                    updatedCount++
                }
            }
        }
        settingsStore.update {
            it.copy(
                lastSyncMessage = "Metadata enriched ($updatedCount titles updated)",
                lastSyncedAt = System.currentTimeMillis(),
            )
        }
        mutex.withLock { reloadLocked("Metadata updated ($updatedCount)") }
        updatedCount
    }

    suspend fun exportSyncBundle(): String = withContext(Dispatchers.IO) {
        val current = settings.first()
        val bundle = SyncBundle(
            exportedAt = System.currentTimeMillis(),
            playlists = db.getPlaylists().filter { !it.isDemo },
            watchlistKeys = db.getWatchlistKeys().toList(),
            progressList = db.getProgressList(),
            themeId = current.themeId,
        )
        json.encodeToString(bundle)
    }

    suspend fun importSyncBundle(rawJson: String): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val bundle = json.decodeFromString<SyncBundle>(rawJson)
            mutex.withLock {
                bundle.playlists.forEach(db::upsertPlaylist)
                bundle.watchlistKeys.forEach { db.setInWatchlist(it, true) }
                bundle.progressList.forEach(db::upsertProgress)
                settingsStore.update {
                    it.copy(
                        themeId = bundle.themeId,
                        lastSyncMessage = "Imported ${bundle.progressList.size} progress items & ${bundle.watchlistKeys.size} saved titles",
                        lastSyncedAt = System.currentTimeMillis(),
                    )
                }
                reloadLocked("Sync bundle imported")
            }
            "Imported ${bundle.progressList.size} progress items, ${bundle.watchlistKeys.size} watchlist titles, ${bundle.playlists.size} playlists"
        }
    }

    suspend fun startTraktDeviceAuth(clientId: String): Result<TraktDeviceCode> =
        runCatching { traktClient.requestDeviceCode(clientId) }

    suspend fun completeTraktDeviceAuth(
        clientId: String,
        clientSecret: String,
        deviceCode: String,
    ): Result<String?> = runCatching {
        val token = traktClient.pollDeviceToken(clientId, clientSecret, deviceCode) ?: return@runCatching null
        settingsStore.update {
            it.copy(
                traktClientId = clientId,
                traktClientSecret = clientSecret,
                traktAccessToken = token.accessToken,
                traktRefreshToken = token.refreshToken,
                traktUsername = token.username,
                lastSyncMessage = "Connected to Trakt as ${token.username}",
                lastSyncedAt = System.currentTimeMillis(),
            )
        }
        token.username
    }

    suspend fun syncWithTraktNow(): Result<String> = withContext(Dispatchers.IO) {
        val s = settings.first()
        if (s.traktClientId.isBlank() || s.traktAccessToken.isBlank()) {
            return@withContext Result.failure(IllegalStateException("Connect Trakt in Settings first"))
        }
        runCatching {
            val remoteTitles = traktClient.fetchWatchlistTitles(s.traktClientId, s.traktAccessToken)
                .map { it.lowercase() }.toSet()
            val watchlistKeys = db.getWatchlistKeys()
            val localSaved = db.getVodItems().distinctBy { it.mergeKey }
                .filter { it.mergeKey in watchlistKeys }
            var matched = 0
            mutex.withLock {
                db.getVodItems().distinctBy { it.mergeKey }.forEach { item ->
                    if (item.cleanTitle.lowercase() in remoteTitles) {
                        db.setInWatchlist(item.mergeKey, true)
                        matched++
                    }
                }
                reloadLocked("Trakt synced ($matched matched)")
            }
            // Upload only locally saved titles absent from Trakt, in bounded batches.
            // Subsequent syncs can complete a large watchlist without rate-limit bursts.
            var pushed = 0
            localSaved.filter { it.cleanTitle.lowercase() !in remoteTitles }.take(25).forEach { item ->
                if (traktClient.pushWatchlistTitle(
                        s.traktClientId, s.traktAccessToken,
                        item.cleanTitle, item.year, item.kind, add = true,
                    ).isSuccess) pushed++
            }
            settingsStore.update {
                it.copy(
                    lastSyncMessage = "Trakt: $matched pulled, $pushed pushed",
                    lastSyncedAt = System.currentTimeMillis(),
                )
            }
            "Trakt: $matched watchlist matches pulled, $pushed local titles pushed"
        }
    }

    private suspend fun reloadLocked(statusMessage: String? = null) {
        val activePlaylistId = settings.first().activePlaylistId
        val playlists = db.getPlaylists()
        val categories = db.getCategories(activePlaylistId)
        val rawItems = db.getVodItems(activePlaylistId)
        val watchlistKeys = db.getWatchlistKeys()
        val progressList = db.getProgressList()
        val enrichments = db.getAllEnrichments()
        val progressByKey = progressList.associateBy { it.mediaKey }

        // Merge duplicate sources across playlists by normalized title+year+kind
        val allSourcesByKey = db.getVodItems()
            .groupBy { it.mergeKey }
            .mapValues { (_, list) ->
                list.map {
                    VodSourceOption(
                        playlistId = it.playlistId,
                        playlistName = it.playlistName,
                        streamId = it.remoteId,
                        containerExtension = it.containerExtension,
                        streamUrl = it.streamUrl,
                        qualityLabel = it.qualityTag.ifBlank { "HD" },
                    )
                }.distinctBy { it.playlistId + it.streamId }
            }

        // A catalog entry is one title, even when several Xtream accounts provide it.
        // Source options remain available from all accounts while playlist filters
        // control which titles are visible in the currently selected catalog.
        val items = rawItems.groupBy { it.mergeKey }.values.map { copies ->
            val base = copies.first()
            val withEnrich = enrichments[base.mergeKey]?.let { applyEnrichment(base, it) } ?: base
            val sources = (withEnrich.alternateSources + allSourcesByKey[base.mergeKey].orEmpty())
                .distinctBy { "${it.playlistId}:${it.streamId}" }
            val progress = progressByKey[base.mergeKey] ?: progressList
                .filter { it.mediaKey.startsWith("${base.mergeKey}:S") }
                .maxByOrNull { it.updatedAt }
            withEnrich.copy(
                alternateSources = sources,
                isInWatchlist = base.mergeKey in watchlistKeys,
                progress = progress,
            )
        }

        val continueWatching = progressList
            .filter { !it.completed && it.fraction in 0.01f..0.95f }
            .sortedByDescending { it.updatedAt }

        val watchlistItems = items.filter { it.isInWatchlist }

        _snapshot.value = CineoSnapshot(
            playlists = playlists,
            categories = categories,
            items = items,
            continueWatching = continueWatching,
            watchlistItems = watchlistItems,
            isLoading = false,
            statusMessage = statusMessage,
        )
    }

    private fun applyEnrichment(item: VodItem, e: MetadataEnrichment): VodItem = item.copy(
        canonicalMergeKey = item.mergeKey,
        posterUrl = e.posterUrl ?: item.posterUrl,
        backdropUrl = e.backdropUrl ?: item.backdropUrl,
        overview = e.overview?.takeIf { it.isNotBlank() } ?: item.overview,
        rating = e.rating ?: item.rating,
        ratingSource = e.ratingSource ?: item.ratingSource,
        genres = if (e.genres.isNotEmpty()) e.genres else item.genres,
        cast = if (e.cast.isNotEmpty()) e.cast else item.cast,
        contentRating = e.contentRating.ifBlank { item.contentRating },
        year = e.year ?: item.year,
        durationMinutes = e.durationMinutes ?: item.durationMinutes,
        trailerUrl = e.trailerUrl ?: item.trailerUrl,
        metadataSource = if (item.metadataSource == "Xtream") e.source else "${item.metadataSource} • ${e.source}",
    )

    companion object {
        @Volatile
        private var instance: CineoRepository? = null

        fun getInstance(context: Context): CineoRepository =
            instance ?: synchronized(this) {
                instance ?: CineoRepository(context).also { instance = it }
            }
    }
}
