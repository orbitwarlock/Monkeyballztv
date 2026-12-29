package com.cineo.mobile

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import coil.Coil
import coil.ImageLoader
import coil.disk.DiskCache
import coil.memory.MemoryCache
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material3.Icon
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineo.core.data.AppUpdateInfo
import com.cineo.core.data.AppUpdater
import com.cineo.core.data.CineoRepository
import com.cineo.core.data.OfflineDownloadManager
import com.cineo.core.model.AppSettings
import com.cineo.core.model.MediaKind
import com.cineo.core.model.PlaybackRequest
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.player.CineoPlayerScreen
import com.cineo.mobile.ui.screens.MobileBrowseScreen
import com.cineo.mobile.ui.screens.MobileDetailScreen
import com.cineo.mobile.ui.screens.MobileHomeScreen
import com.cineo.mobile.ui.screens.MobileMyListScreen
import com.cineo.mobile.ui.screens.MobileSearchScreen
import com.cineo.mobile.ui.screens.MobileServiceScreen
import com.cineo.mobile.ui.screens.MobileSettingsScreen
import com.cineo.mobile.ui.theme.CineoTheme
import com.cineo.mobile.ui.theme.LocalCineoPalette
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val activityManager = getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val isLowRam = activityManager?.isLowRamDevice == true
        Coil.setImageLoader(
            ImageLoader.Builder(applicationContext)
                .bitmapConfig(if (isLowRam) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888)
                .allowRgb565(true)
                .crossfade(!isLowRam)
                .memoryCache {
                    MemoryCache.Builder(applicationContext)
                        .maxSizePercent(if (isLowRam) 0.12 else 0.18)
                        .build()
                }
                .diskCache {
                    DiskCache.Builder()
                        .directory(cacheDir.resolve("mobile_image_cache"))
                        .maxSizeBytes(if (isLowRam) 80L * 1024L * 1024L else 120L * 1024L * 1024L)
                        .build()
                }
                .build(),
        )
        val repository = CineoRepository.getInstance(applicationContext)
        val offlineManager = OfflineDownloadManager.getInstance(applicationContext)
        setContent {
            val settings by repository.settings.collectAsState(initial = AppSettings())
            val snapshot by repository.snapshot.collectAsState()
            val downloads by offlineManager.downloads.collectAsState()
            val scope = rememberCoroutineScope()

            LaunchedEffect(Unit) {
                repository.initialize()
            }

            CineoTheme(themeId = settings.themeId) {
                val palette = LocalCineoPalette.current
                var activeTab by remember { mutableStateOf("home") }
                var detailItemId by remember { mutableStateOf<String?>(null) }
                var detailItem by remember { mutableStateOf<VodItem?>(null) }
                var detailEpisodes by remember { mutableStateOf<List<VodEpisode>>(emptyList()) }
                var loadingDetail by remember { mutableStateOf(false) }
                var showSettings by remember { mutableStateOf(false) }
                var selectedService by remember { mutableStateOf<StreamingService?>(null) }
                var playbackRequest by remember { mutableStateOf<PlaybackRequest?>(null) }
                var launchUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }

                LaunchedEffect(Unit) {
                    launchUpdate = AppUpdater.checkForUpdate(applicationContext, isTv = false, forceRefresh = false).getOrNull()
                }

                LaunchedEffect(detailItemId) {
                    val id = detailItemId ?: return@LaunchedEffect
                    loadingDetail = true
                    val (loaded, eps) = repository.getItemWithDetails(id)
                    detailItem = loaded
                    detailEpisodes = eps
                    loadingDetail = false
                }

                // Proper phone back-button / gesture navigation stack
                val canNavigateBack = playbackRequest != null || showSettings || detailItemId != null || selectedService != null || activeTab != "home"
                BackHandler(enabled = canNavigateBack) {
                    when {
                        playbackRequest != null -> playbackRequest = null
                        showSettings -> showSettings = false
                        detailItemId != null -> {
                            detailItemId = null
                            detailItem = null
                            detailEpisodes = emptyList()
                        }
                        selectedService != null -> selectedService = null
                        activeTab != "home" -> activeTab = "home"
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.background),
                ) {
                    when {
                        playbackRequest != null -> {
                            val req = playbackRequest!!
                            CineoPlayerScreen(
                                request = req,
                                accentColor = palette.accent,
                                isTv = false,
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

                        showSettings -> {
                            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                                MobileSettingsScreen(
                                    repository = repository,
                                    snapshot = snapshot,
                                    settings = settings,
                                    initialUpdate = launchUpdate,
                                    onBack = { showSettings = false },
                                )
                            }
                        }

                        detailItemId != null -> {
                            val currentDownload = detailItem?.id?.let { downloads[it] }
                            val localFile = detailItem?.id?.let { offlineManager.getLocalFile(it) }
                            val dlLabel = when {
                                currentDownload?.isDownloading == true -> "${currentDownload.percent}%"
                                localFile != null -> "Saved"
                                else -> null
                            }
                            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                                MobileDetailScreen(
                                    item = detailItem,
                                    episodes = detailEpisodes,
                                    isLoadingDetails = loadingDetail,
                                    onBack = { detailItemId = null; detailItem = null; detailEpisodes = emptyList() },
                                    onPlayMovie = { item, source ->
                                        val offlinePath = offlineManager.getLocalFile(item.id)?.let { android.net.Uri.fromFile(it).toString() }
                                        playbackRequest = PlaybackRequest(
                                            itemId = item.id,
                                            title = item.cleanTitle,
                                            subtitle = if (offlinePath != null) "Offline" else "Movie • ${source?.qualityLabel ?: item.qualityTag.ifBlank { "HD" }}",
                                            streamUrl = offlinePath ?: source?.streamUrl ?: item.streamUrl,
                                            startPositionMs = item.progress?.takeIf { !it.completed }?.positionMs ?: 0L,
                                            mediaKey = item.mergeKey,
                                            kind = MediaKind.MOVIE,
                                            artworkUrl = item.backdropUrl ?: item.posterUrl,
                                            sources = if (offlinePath != null) emptyList() else item.alternateSources,
                                            year = item.year,
                                            openSubtitlesApiKey = settings.openSubtitlesApiKey,
                                            initialResizeMode = settings.aspectRatioMode,
                                            autoPlayNext = settings.autoPlayNextEpisode,
                                            preferredSubtitleLang = settings.preferredSubtitleLang,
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
                                            year = item.year,
                                            openSubtitlesApiKey = settings.openSubtitlesApiKey,
                                            initialResizeMode = settings.aspectRatioMode,
                                            autoPlayNext = settings.autoPlayNextEpisode,
                                            preferredSubtitleLang = settings.preferredSubtitleLang,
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
                                    onDownloadMovie = { item, source ->
                                        scope.launch {
                                            if (offlineManager.getLocalFile(item.id) != null) {
                                                offlineManager.deleteDownload(item.id)
                                            } else {
                                                offlineManager.download(
                                                    itemId = item.id,
                                                    title = item.cleanTitle,
                                                    url = source?.streamUrl ?: item.streamUrl,
                                                    extension = source?.containerExtension ?: item.containerExtension,
                                                )
                                            }
                                        }
                                    },
                                    downloadLabel = dlLabel,
                                )
                            }
                        }

                        selectedService != null -> {
                            Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
                                MobileServiceScreen(
                                    service = selectedService!!,
                                    repository = repository,
                                    hasTmdbKey = settings.tmdbApiKey.isNotBlank(),
                                    onBack = { selectedService = null },
                                    onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                )
                            }
                        }

                        else -> {
                            Box(Modifier.fillMaxSize().statusBarsPadding()) {
                                when (activeTab) {
                                    "home" -> MobileHomeScreen(
                                        snapshot = snapshot,
                                        settings = settings,
                                        onSelectPlaylist = { id -> scope.launch { repository.setActivePlaylist(id) } },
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
                                                if (matched.kind == MediaKind.SERIES) {
                                                    detailItem = matched
                                                    detailItemId = matched.id
                                                } else {
                                                    playbackRequest = PlaybackRequest(
                                                        itemId = matched.id,
                                                        title = matched.cleanTitle,
                                                        subtitle = p.subtitle,
                                                        streamUrl = matched.streamUrl,
                                                        startPositionMs = p.positionMs,
                                                        mediaKey = p.mediaKey,
                                                        kind = matched.kind,
                                                        artworkUrl = matched.backdropUrl ?: matched.posterUrl,
                                                        sources = matched.alternateSources,
                                                        year = matched.year,
                                                        openSubtitlesApiKey = settings.openSubtitlesApiKey,
                                                        initialResizeMode = settings.aspectRatioMode,
                                                        autoPlayNext = settings.autoPlayNextEpisode,
                                                        preferredSubtitleLang = settings.preferredSubtitleLang,
                                                    )
                                                }
                                            }
                                        },
                                        onRemoveProgress = { key -> scope.launch { repository.removeContinueWatching(key) } },
                                        onSelectService = { svc -> selectedService = svc },
                                        onNavigateTab = { tab -> activeTab = tab },
                                        onOpenSettings = { showSettings = true },
                                    )
                                    "movies" -> MobileBrowseScreen(
                                        title = "Movies",
                                        kind = MediaKind.MOVIE,
                                        repository = repository,
                                        snapshot = snapshot,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "series" -> MobileBrowseScreen(
                                        title = "TV Series",
                                        kind = MediaKind.SERIES,
                                        repository = repository,
                                        snapshot = snapshot,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "mylist" -> MobileMyListScreen(
                                        snapshot = snapshot,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                    "search" -> MobileSearchScreen(
                                        repository = repository,
                                        snapshot = snapshot,
                                        onOpenDetail = { item -> detailItem = item; detailItemId = item.id },
                                    )
                                }

                                // Optional non-blocking update pill when a newer GitHub Release exists
                                launchUpdate?.let { update ->
                                    Surface(
                                        color = palette.accent,
                                        shape = RoundedCornerShape(50),
                                        shadowElevation = 10.dp,
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .navigationBarsPadding()
                                            .padding(bottom = 86.dp)
                                            .clickable {
                                                showSettings = true
                                            },
                                    ) {
                                        Text(
                                            text = "Update v${update.versionName} available • Tap to update",
                                            color = androidx.compose.ui.graphics.Color.White,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold,
                                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                        )
                                    }
                                }

                                // Frosted floating pill bottom navigation (VOD only — zero Live TV!)
                                FloatingBottomNav(
                                    activeTab = activeTab,
                                    onSelect = { activeTab = it },
                                    modifier = Modifier
                                        .align(Alignment.BottomCenter)
                                        .navigationBarsPadding()
                                        .padding(horizontal = 20.dp, vertical = 14.dp),
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private data class NavTab(val id: String, val label: String, val icon: ImageVector)

@Composable
private fun FloatingBottomNav(
    activeTab: String,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalCineoPalette.current
    val tabs = listOf(
        NavTab("home", "Home", Icons.Rounded.Home),
        NavTab("movies", "Movies", Icons.Rounded.Movie),
        NavTab("series", "Series", Icons.Rounded.Tv),
        NavTab("mylist", "My List", Icons.Rounded.Bookmark),
        NavTab("search", "Search", Icons.Rounded.Search),
    )
    Surface(
        color = palette.navBar,
        shape = RoundedCornerShape(32.dp),
        border = BorderStroke(0.7.dp, palette.border.copy(alpha = 0.8f)),
        shadowElevation = 12.dp,
        modifier = modifier.fillMaxWidth(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            tabs.forEach { tab ->
                val active = tab.id == activeTab
                val tint = if (active) {
                    if (palette.isDark) palette.textPrimary else palette.accent
                } else {
                    palette.textSecondary
                }
                Column(
                    modifier = Modifier
                        .clickable { onSelect(tab.id) }
                        .padding(horizontal = 8.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Icon(tab.icon, tab.label, tint = tint, modifier = Modifier.size(22.dp))
                    Text(
                        text = tab.label,
                        color = tint,
                        fontSize = 10.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                    )
                }
            }
        }
    }
}
