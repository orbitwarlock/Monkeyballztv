package com.cineo.tv

import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.cineo.core.data.AppUpdateInfo
import com.cineo.core.data.AppUpdater
import com.cineo.core.data.CineoRepository
import com.cineo.core.model.AppSettings
import com.cineo.core.model.MediaKind
import com.cineo.core.model.PlaybackRequest
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.player.CineoPlayerScreen
import com.cineo.tv.ui.components.TvLogoMark
import com.cineo.tv.ui.screens.TvBrowseGridScreen
import com.cineo.tv.ui.screens.TvDetailScreen
import com.cineo.tv.ui.screens.TvHomeScreen
import com.cineo.tv.ui.screens.TvSearchScreen
import com.cineo.tv.ui.screens.TvServiceBrowseScreen
import com.cineo.tv.ui.screens.TvSettingsScreen
import com.cineo.tv.ui.theme.CineoTvTheme
import com.cineo.tv.ui.theme.LocalTvPalette
import kotlinx.coroutines.launch

class TvMainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Low-RAM Coil configuration tuned for 2 GB RAM Android TV boxes
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext)
                .bitmapConfig(Bitmap.Config.RGB_565)
                .allowRgb565(true)
                .crossfade(false)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(0.12)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("tv_image_cache"))
                        .maxSizeBytes(80L * 1024L * 1024L)
                        .build()
                }
                .build(),
        )
        val repository = CineoRepository.getInstance(applicationContext)
        setContent {
            val settings by repository.settings.collectAsState(initial = AppSettings())
            val snapshot by repository.snapshot.collectAsState()
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) { repository.initialize() }

            CineoTvTheme(themeId = settings.themeId) {
                val palette = LocalTvPalette.current
                var activeNav by remember { mutableStateOf("home") }
                var selectedService by remember { mutableStateOf<StreamingService?>(null) }
                var detailItemId by remember { mutableStateOf<String?>(null) }
                var detailItem by remember { mutableStateOf<VodItem?>(null) }
                var detailEpisodes by remember { mutableStateOf<List<VodEpisode>>(emptyList()) }
                var playbackRequest by remember { mutableStateOf<PlaybackRequest?>(null) }
                var launchUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }

                LaunchedEffect(Unit) {
                    launchUpdate = AppUpdater.checkForUpdate(applicationContext, isTv = true, forceRefresh = false).getOrNull()
                }

                LaunchedEffect(detailItemId) {
                    val id = detailItemId ?: return@LaunchedEffect
                    val (loaded, eps) = repository.getItemWithDetails(id)
                    detailItem = loaded
                    detailEpisodes = eps
                }

                // Proper Android TV remote Back button handling
                val canGoBack = playbackRequest != null || detailItemId != null || selectedService != null || activeNav != "home"
                BackHandler(enabled = canGoBack) {
                    when {
                        playbackRequest != null -> playbackRequest = null
                        detailItemId != null -> {
                            detailItemId = null
                            detailItem = null
                            detailEpisodes = emptyList()
                        }
                        selectedService != null -> selectedService = null
                        activeNav != "home" -> activeNav = "home"
                    }
                }

                when {
                    playbackRequest != null -> {
                        val req = playbackRequest!!
                        CineoPlayerScreen(
                            request = req,
                            accentColor = palette.accent,
                            isTv = true,
                            onProgressUpdate = { p -> scope.launch { repository.saveProgress(p) } },
                            onResizeModeChanged = { mode -> scope.launch { repository.updateSettings { it.copy(aspectRatioMode = mode) } } },
                            onNextEpisode = req.nextEpisode?.let { next ->
                                {
                                    playbackRequest = PlaybackRequest(
                                        itemId = req.itemId,
                                        episodeId = next.id,
                                        title = req.title,
                                        subtitle = "S${next.seasonNumber}:E${next.episodeNumber} • ${next.title}",
                                        streamUrl = next.streamUrl,
                                        startPositionMs = 0L,
                                        mediaKey = "${req.itemId}:S${next.seasonNumber}:E${next.episodeNumber}",
                                        kind = MediaKind.SERIES,
                                        artworkUrl = next.stillUrl ?: req.artworkUrl,
                                        year = req.year,
                                        openSubtitlesApiKey = settings.openSubtitlesApiKey,
                                        initialResizeMode = settings.aspectRatioMode,
                                        autoPlayNext = settings.autoPlayNextEpisode,
                                        preferredSubtitleLang = settings.preferredSubtitleLang,
                                    )
                                }
                            },
                            onBack = { playbackRequest = null },
                        )
                    }

                    detailItemId != null -> {
                        TvDetailScreen(
                            item = detailItem,
                            episodes = detailEpisodes,
                            onBack = { detailItemId = null; detailItem = null; detailEpisodes = emptyList() },
                            onPlayMovie = { item, source ->
                                playbackRequest = PlaybackRequest(
                                    itemId = item.id,
                                    title = item.cleanTitle,
                                    subtitle = "Movie • ${source?.qualityLabel ?: item.qualityTag.ifBlank { "HD" }}",
                                    streamUrl = source?.streamUrl ?: item.streamUrl,
                                    startPositionMs = item.progress?.takeIf { !it.completed }?.positionMs ?: 0L,
                                    mediaKey = item.mergeKey,
                                    kind = MediaKind.MOVIE,
                                    artworkUrl = item.backdropUrl ?: item.posterUrl,
                                    sources = item.alternateSources,
                                )
                            },
                            onPlayEpisode = { item, ep ->
                                val idx = detailEpisodes.indexOfFirst { it.id == ep.id }
                                val nextEp = if (idx >= 0 && idx + 1 < detailEpisodes.size) detailEpisodes[idx + 1] else null
                                playbackRequest = PlaybackRequest(
                                    itemId = item.id,
                                    episodeId = ep.id,
                                    title = item.cleanTitle,
                                    subtitle = "S${ep.seasonNumber}:E${ep.episodeNumber} • ${ep.title}",
                                    streamUrl = ep.streamUrl,
                                    startPositionMs = ep.progress?.takeIf { !it.completed }?.positionMs ?: 0L,
                                    mediaKey = "${item.mergeKey}:S${ep.seasonNumber}:E${ep.episodeNumber}",
                                    kind = MediaKind.SERIES,
                                    artworkUrl = ep.stillUrl ?: item.backdropUrl ?: item.posterUrl,
                                    nextEpisode = nextEp,
                                )
                            },
                            onToggleWatchlist = { item ->
                                scope.launch {
                                    repository.toggleWatchlist(item)
                                    detailItem = detailItem?.copy(isInWatchlist = !item.isInWatchlist)
                                }
                            },
                            onMarkWatched = { item, watched ->
                                scope.launch {
                                    repository.markWatched(item, watched)
                                    detailItem = detailItem?.copy(progress = if (watched) com.cineo.core.model.WatchProgress(item.mergeKey, item.id, kind = item.kind, title = item.cleanTitle, positionMs = 1L, durationMs = 1L, completed = true) else null)
                                }
                            },
                        )
                    }

                    selectedService != null -> {
                        TvServiceBrowseScreen(
                            service = selectedService!!,
                            repository = repository,
                            hasTmdbKey = settings.tmdbApiKey.isNotBlank(),
                            liteMode = settings.liteMode,
                            onBack = { selectedService = null },
                            onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                        )
                    }

                    else -> {
                        Row(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.background),
                        ) {
                            // Slim 10-Foot Left Icon Rail (VOD-only — zero Live TV!)
                            TvNavigationRail(
                                active = activeNav,
                                onSelect = { activeNav = it },
                            )
                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                when (activeNav) {
                                    "home" -> TvHomeScreen(
                                        snapshot = snapshot,
                                        liteMode = settings.liteMode,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                        onPlayItem = { item ->
                                            if (item.kind == MediaKind.SERIES) {
                                                detailItem = item
                                                detailItemId = item.id
                                            } else {
                                                playbackRequest = PlaybackRequest(
                                                    itemId = item.id,
                                                    title = item.cleanTitle,
                                                    subtitle = "Movie • ${item.qualityTag.ifBlank { "HD" }}",
                                                    streamUrl = item.streamUrl,
                                                    startPositionMs = item.progress?.takeIf { !it.completed }?.positionMs ?: 0L,
                                                    mediaKey = item.mergeKey,
                                                    kind = MediaKind.MOVIE,
                                                    artworkUrl = item.backdropUrl ?: item.posterUrl,
                                                    sources = item.alternateSources,
                                                )
                                            }
                                        },
                                        onToggleWatchlist = { item -> scope.launch { repository.toggleWatchlist(item) } },
                                        onResumeProgress = { p ->
                                            val matched = snapshot.itemsById[p.itemId]
                                            if (matched != null) {
                                                detailItem = matched
                                                detailItemId = matched.id
                                            }
                                        },
                                        onRemoveProgress = { key -> scope.launch { repository.removeContinueWatching(key) } },
                                        onSelectService = { svc -> selectedService = svc },
                                    )
                                    "movies" -> TvBrowseGridScreen(
                                        title = "Movies",
                                        items = snapshot.movies,
                                        liteMode = settings.liteMode,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "series" -> TvBrowseGridScreen(
                                        title = "TV Series",
                                        items = snapshot.series,
                                        liteMode = settings.liteMode,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "mylist" -> TvBrowseGridScreen(
                                        title = "My List",
                                        items = snapshot.watchlistItems,
                                        liteMode = settings.liteMode,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "search" -> TvSearchScreen(
                                        repository = repository,
                                        snapshot = snapshot,
                                        liteMode = settings.liteMode,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "settings" -> TvSettingsScreen(
                                        repository = repository,
                                        snapshot = snapshot,
                                        settings = settings,
                                        initialUpdate = launchUpdate,
                                    )
                                }
                                launchUpdate?.let { update ->
                                    androidx.compose.material3.Surface(
                                        color = palette.accent,
                                        shape = androidx.compose.foundation.shape.RoundedCornerShape(50),
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 20.dp, end = 28.dp)
                                            .focusable()
                                            .clickable {
                                                activeNav = "settings"
                                            },
                                    ) {
                                        androidx.compose.material3.Text(
                                            text = "Update v${update.versionName} • Open Settings",
                                            color = Color.White,
                                            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class TvNavItem(val id: String, val icon: ImageVector, val label: String)

@Composable
private fun TvNavigationRail(active: String, onSelect: (String) -> Unit) {
    val palette = LocalTvPalette.current
    val topItems = listOf(
        TvNavItem("search", Icons.Rounded.Search, "Search"),
        TvNavItem("home", Icons.Rounded.Home, "Home"),
        TvNavItem("movies", Icons.Rounded.Movie, "Movies"),
        TvNavItem("series", Icons.Rounded.Tv, "Series"),
        TvNavItem("mylist", Icons.Rounded.Bookmark, "My List"),
    )

    Column(
        modifier = Modifier
            .width(74.dp)
            .fillMaxHeight()
            .background(palette.rail)
            .padding(vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        TvLogoMark(size = 38.dp)
        Column(verticalArrangement = Arrangement.spacedBy(14.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            topItems.forEach { nav ->
                RailIcon(nav.icon, nav.label, active == nav.id) { onSelect(nav.id) }
            }
        }
        RailIcon(Icons.Rounded.Settings, "Settings", active == "settings") { onSelect("settings") }
    }
}

@Composable
private fun RailIcon(icon: ImageVector, label: String, selected: Boolean, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(CircleShape)
            .background(
                when {
                    selected -> palette.accent
                    focused -> palette.surfaceElevated
                    else -> Color.Transparent
                },
            )
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected || focused) Color.White else palette.textSecondary,
            modifier = Modifier.size(22.dp),
        )
    }
}
