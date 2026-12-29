package com.cineo.core.data

import android.content.Context
import com.cineo.core.metadata.FreeMetadataEnricher
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.LanguagePreference
import com.cineo.core.model.MediaKind
import com.cineo.core.model.MetadataEnrichment
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.SyncBundle
import com.cineo.core.model.TitleCleaner
import com.cineo.core.model.TraktDeviceCode
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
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
    val movies: List<VodItem> = emptyList(),
    val series: List<VodItem> = emptyList(),
    val topMovies: List<VodItem> = emptyList(),
    val featured: List<VodItem> = emptyList(),
    val recentItems: List<VodItem> = emptyList(),
    val itemsById: Map<String, VodItem> = emptyMap(),
    val fourKMovieCount: Int = 0,
    val continueWatching: List<WatchProgress> = emptyList(),
    val watchlistItems: List<VodItem> = emptyList(),
    val totalMovieCount: Int = 0,
    val totalSeriesCount: Int = 0,
    val isLoading: Boolean = false,
    val isSyncing: Boolean = false,
    val syncStage: String? = null,
    val syncCount: Int = 0,
    val syncError: String? = null,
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
            val s = settings.first()
            if (db.getPlaylists().isEmpty() && !s.demoCatalogDisabled) {
                seedDemoCatalogLocked()
            }
            if (!s.languageBackfillDone) {
                db.backfillLanguageCodesIfNeeded()
                db.rebuildFtsIndex()
                settingsStore.update { it.copy(languageBackfillDone = true) }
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

    suspend fun setLanguagePreference(pref: LanguagePreference) {
        settingsStore.update { it.copy(languagePreference = pref) }
        withContext(Dispatchers.IO) { mutex.withLock { reloadLocked("Language priority: ${pref.displayName}") } }
    }

    suspend fun setLiteMode(enabled: Boolean) {
        settingsStore.update { it.copy(liteMode = enabled) }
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

            _snapshot.value = _snapshot.value.copy(
                isLoading = true,
                isSyncing = true,
                syncStage = "Connecting to ${account.name}...",
                syncCount = 0,
                syncError = null,
                statusMessage = null,
            )

            val result = xtreamClient.syncVodCatalogStreaming(
                account = account,
                onProgress = { stage, count ->
                    _snapshot.value = _snapshot.value.copy(
                        isSyncing = true,
                        syncStage = stage,
                        syncCount = count,
                    )
                },
                onAuthenticated = { verified ->
                    db.upsertPlaylist(verified)
                },
                onClearKind = { playlistId, kind ->
                    db.clearPlaylistKind(playlistId, kind)
                },
                onCategoriesBatch = { batch ->
                    db.insertCategoriesBatch(batch)
                },
                onItemsBatch = { batch ->
                    db.insertVodItemsBatch(batch)
                },
            )

            mutex.withLock {
                val finalMovies = if (result.moviesFetched) result.movieCount else db.countItems(account.id, MediaKind.MOVIE)
                val finalSeries = if (result.seriesFetched) result.seriesCount else db.countItems(account.id, MediaKind.SERIES)
                val savedAccount = result.account.copy(
                    movieCount = finalMovies,
                    seriesCount = finalSeries,
                )
                db.upsertPlaylist(savedAccount)
                _snapshot.value = _snapshot.value.copy(syncStage = "Building fast search index...")
                db.rebuildFtsIndex()
                val warning = listOfNotNull(result.movieWarning, result.seriesWarning).joinToString(" • ")
                val summary = "Synced $finalMovies movies & $finalSeries series from ${savedAccount.name}"
                val fullMsg = if (warning.isBlank()) summary else "$summary • $warning"
                settingsStore.update { current ->
                    current.copy(
                        activePlaylistId = if (existingId == null) savedAccount.id else current.activePlaylistId,
                        lastSyncMessage = fullMsg,
                        lastSyncedAt = System.currentTimeMillis(),
                    )
                }
                reloadLocked(statusMessage = fullMsg)
                savedAccount
            }
        }.onFailure { err ->
            val msg = err.message ?: err.javaClass.simpleName
            _snapshot.value = _snapshot.value.copy(
                isLoading = false,
                isSyncing = false,
                syncStage = null,
                syncError = msg,
                statusMessage = msg,
            )
        }
    }

    suspend fun refreshPlaylist(playlistId: String): Result<Unit> = withContext(Dispatchers.IO) {
        val account = db.getPlaylists().firstOrNull { it.id == playlistId }
            ?: return@withContext Result.failure(IllegalArgumentException("Playlist not found"))
        if (account.isDemo) {
            mutex.withLock { reloadLocked("Demo catalog refreshed") }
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
            reloadLocked(if (account.isDemo) "Demo catalog removed" else "Playlist removed")
        }
    }

    suspend fun queryCatalog(
        kind: MediaKind? = null,
        categoryName: String? = null,
        searchQuery: String? = null,
        sortMode: String = "Top Rated",
        limit: Int = 240,
        offset: Int = 0,
    ): List<VodItem> = withContext(Dispatchers.IO) {
        val currentSettings = settings.first()
        val langPref = currentSettings.languagePreference
        val orderBy = when (sortMode) {
            "Top Rated" -> "COALESCE(rating, 0) DESC, added_at DESC"
            "Newest" -> "COALESCE(year, 0) DESC, added_at DESC"
            "A–Z" -> "clean_title_lc ASC"
            else -> "added_at DESC"
        }
        val watchlistKeys = db.getWatchlistKeys()
        val progressByItem = db.getProgressList().groupBy { it.itemId }.mapValues { it.value.maxByOrNull { p -> p.updatedAt } }
        val raw = db.getVodItems(
            playlistId = currentSettings.activePlaylistId,
            kind = kind,
            categoryName = categoryName,
            searchQuery = searchQuery,
            languagePreference = langPref,
            orderBy = orderBy,
            limit = limit * 2,
            offset = offset,
        )
        val grouped = groupByRelease(raw, langPref).take(limit)
        val enrichments = db.getEnrichmentsForMergeKeys(grouped.map { it.mergeKey })
        grouped.map { base ->
            val withEnrich = enrichments[base.mergeKey]?.let { applyEnrichment(base, it) } ?: base
            withEnrich.copy(
                isInWatchlist = withEnrich.mergeKey in watchlistKeys,
                progress = progressByItem[withEnrich.id],
            )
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

    /**
     * Lightweight progress write: persists directly to SQLite and patches only in-memory
     * continue-watching/item progress state instead of triggering a full catalog reloadLocked().
     */
    suspend fun saveProgress(progress: WatchProgress, pushRemote: Boolean = false) = withContext(Dispatchers.IO) {
        db.upsertProgress(progress)

        val current = _snapshot.value
        val updatedContinue = (listOf(progress) + current.continueWatching.filterNot { it.mediaKey == progress.mediaKey })
            .filter { !it.completed && it.fraction in 0.01f..0.95f }
            .sortedByDescending { it.updatedAt }
        val existingItem = current.itemsById[progress.itemId]
        val nextItems = if (existingItem != null) {
            current.items.map { if (it.id == progress.itemId) it.copy(progress = progress) else it }
        } else {
            current.items
        }
        val nextMap = if (existingItem != null) {
            current.itemsById + (progress.itemId to existingItem.copy(progress = progress))
        } else {
            current.itemsById
        }
        _snapshot.value = current.copy(
            items = nextItems,
            itemsById = nextMap,
            continueWatching = updatedContinue,
        )

        if (pushRemote || progress.completed) {
            val s = settings.first()
            if (s.traktClientId.isNotBlank() && s.traktAccessToken.isNotBlank()) {
                traktClient.pushProgress(s.traktClientId, s.traktAccessToken, progress)
            }
        }
    }

    suspend fun getItemWithDetails(itemId: String): Pair<VodItem?, List<VodEpisode>> = withContext(Dispatchers.IO) {
        val base = db.getVodItemById(itemId)
            ?: _snapshot.value.items.firstOrNull { it.id == itemId }
            ?: return@withContext null to emptyList()

        val account = db.getPlaylists().firstOrNull { it.id == base.playlistId }
        val currentSettings = settings.first()
        var mergedItem = base
        var episodes = if (base.kind == MediaKind.SERIES) db.getEpisodes(base.id) else emptyList()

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

        val cachedEnrichment = db.getEnrichment(mergedItem.mergeKey)
        val enrichment = cachedEnrichment ?: metadataEnricher.enrich(mergedItem, currentSettings)?.also {
            db.upsertEnrichment(it)
        }
        if (enrichment != null) {
            mergedItem = applyEnrichment(mergedItem, enrichment)
        }

        val sources = (base.alternateSources + db.getSourcesForMergeKey(mergedItem.mergeKey, currentSettings.languagePreference))
            .distinctBy { it.playlistId + ":" + it.streamId }

        val progressList = db.getProgressList()
        val progressByEp = progressList.associateBy { it.episodeId }
        val movieProgress = progressList.firstOrNull { it.itemId == mergedItem.id && it.episodeId == null }
        val watchlistKeys = db.getWatchlistKeys()

        mergedItem = mergedItem.copy(
            sourceCount = sources.size.coerceAtLeast(1),
            alternateSources = sources,
            isInWatchlist = mergedItem.mergeKey in watchlistKeys,
            progress = movieProgress,
        )
        val enrichedEpisodes = episodes.map { ep -> ep.copy(progress = progressByEp[ep.id]) }

        mutex.withLock { reloadLocked() }
        mergedItem to enrichedEpisodes
    }

    suspend fun enrichVisibleCatalog(limit: Int = 12): Int = withContext(Dispatchers.IO) {
        val currentSettings = settings.first()
        var updatedCount = 0
        val candidates = db.getVodItems(
            playlistId = currentSettings.activePlaylistId,
            languagePreference = currentSettings.languagePreference,
            orderBy = "added_at DESC",
            limit = limit,
        )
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
                .map { it.lowercase() }
                .toSet()
            var matched = 0
            mutex.withLock {
                remoteTitles.forEach { title ->
                    db.getVodItems(searchQuery = title, limit = 3).forEach { item ->
                        if (item.cleanTitle.lowercase() == title) {
                            db.setInWatchlist(item.mergeKey, true)
                            matched++
                        }
                    }
                }
                reloadLocked("Trakt synced ($matched matched)")
            }
            settingsStore.update {
                it.copy(
                    lastSyncMessage = "Trakt synced ($matched watchlist matches)",
                    lastSyncedAt = System.currentTimeMillis(),
                )
            }
            "Synced with Trakt ($matched watchlist matches)"
        }
    }

    private suspend fun reloadLocked(statusMessage: String? = null) {
        val currentSettings = settings.first()
        val activePlaylistId = currentSettings.activePlaylistId
        val langPref = currentSettings.languagePreference
        val playlists = db.getPlaylists()
        val categories = db.getCategories(activePlaylistId)
        val totalMovies = db.countItems(activePlaylistId, MediaKind.MOVIE)
        val totalSeries = db.countItems(activePlaylistId, MediaKind.SERIES)
        val watchlistKeys = db.getWatchlistKeys()
        val progressList = db.getProgressList()
        val progressByItem = progressList.groupBy { it.itemId }.mapValues { it.value.maxByOrNull { p -> p.updatedAt } }

        val recentMovies = db.getVodItems(activePlaylistId, MediaKind.MOVIE, languagePreference = langPref, orderBy = "added_at DESC", limit = 160)
        val topMoviesRaw = db.getVodItems(activePlaylistId, MediaKind.MOVIE, languagePreference = langPref, orderBy = "COALESCE(rating, 0) DESC, added_at DESC", limit = 160)
        val recentSeries = db.getVodItems(activePlaylistId, MediaKind.SERIES, languagePreference = langPref, orderBy = "added_at DESC", limit = 160)
        val topSeries = db.getVodItems(activePlaylistId, MediaKind.SERIES, languagePreference = langPref, orderBy = "COALESCE(rating, 0) DESC, added_at DESC", limit = 160)
        val resumeItems = db.getVodItemsByIds(progressList.map { it.itemId }.distinct())
        val savedItems = db.getVodItemsByMergeKeys(watchlistKeys)

        val grouped = groupByRelease(
            (recentMovies + topMoviesRaw + recentSeries + topSeries + resumeItems + savedItems).distinctBy { it.id },
            langPref,
        )
        val mergeKeys = grouped.map { it.mergeKey }
        val enrichments = db.getEnrichmentsForMergeKeys(mergeKeys)
        val sourceCounts = db.countSourcesForMergeKeys(mergeKeys)

        val combined = grouped.map { base ->
            val withEnrich = enrichments[base.mergeKey]?.let { applyEnrichment(base, it) } ?: base
            withEnrich.copy(
                sourceCount = maxOf(base.sourceCount, sourceCounts[base.mergeKey] ?: 1),
                isInWatchlist = withEnrich.mergeKey in watchlistKeys,
                progress = progressByItem[withEnrich.id],
            )
        }

        val moviesList = combined.filter { it.kind == MediaKind.MOVIE }
        val seriesList = combined.filter { it.kind == MediaKind.SERIES }
        val topMovies = moviesList.sortedByDescending { it.rating ?: 0.0 }.take(10)
        val featured = combined.sortedByDescending { it.rating ?: 0.0 }.take(5)
        val recentItems = combined.sortedByDescending { it.addedAt }.take(10)
        val itemsById = combined.associateBy { it.id }
        val fourKCount = moviesList.count { it.qualityTag.contains("4K", ignoreCase = true) }

        val continueWatching = progressList
            .filter { !it.completed && it.fraction in 0.01f..0.95f }
            .sortedByDescending { it.updatedAt }

        val watchlistItems = combined.filter { it.isInWatchlist }

        _snapshot.value = CineoSnapshot(
            playlists = playlists,
            categories = categories,
            items = combined,
            movies = moviesList,
            series = seriesList,
            topMovies = topMovies,
            featured = featured,
            recentItems = recentItems,
            itemsById = itemsById,
            fourKMovieCount = fourKCount,
            continueWatching = continueWatching,
            watchlistItems = watchlistItems,
            totalMovieCount = totalMovies,
            totalSeriesCount = totalSeries,
            isLoading = false,
            isSyncing = false,
            syncStage = null,
            syncCount = 0,
            syncError = null,
            statusMessage = statusMessage,
        )
    }

    private fun groupByRelease(items: List<VodItem>, langPref: LanguagePreference): List<VodItem> {
        if (items.isEmpty()) return emptyList()
        return items
            .groupBy { it.mergeKey }
            .values
            .map { group ->
                val best = group.sortedWith(
                    compareBy<VodItem> { item ->
                        val idx = langPref.order.indexOf(item.languageCode)
                        when {
                            idx >= 0 -> idx
                            item.languageCode == "OTHER" -> langPref.order.size
                            else -> langPref.order.size + 1
                        }
                    }.thenByDescending { TitleCleaner.qualityScore(it.qualityTag) }
                        .thenByDescending { it.rating ?: 0.0 }
                        .thenByDescending { it.addedAt },
                ).first()
                best.copy(sourceCount = maxOf(best.sourceCount, group.size))
            }
    }

    private fun applyEnrichment(item: VodItem, e: MetadataEnrichment): VodItem = item.copy(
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
