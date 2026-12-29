package com.cineo.mobile.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.model.AppSettings
import com.cineo.core.model.MediaKind
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodItem
import com.cineo.core.model.WatchProgress
import com.cineo.mobile.ui.components.CinematicArtwork
import com.cineo.mobile.ui.components.CineoWordmark
import com.cineo.mobile.ui.components.PosterCard
import com.cineo.mobile.ui.components.SectionHeader
import com.cineo.mobile.ui.theme.LocalCineoPalette

@Composable
fun MobileHomeScreen(
    snapshot: CineoSnapshot,
    settings: AppSettings,
    onSelectPlaylist: (String?) -> Unit,
    onOpenDetail: (VodItem) -> Unit,
    onPlayItem: (VodItem) -> Unit,
    onToggleWatchlist: (VodItem) -> Unit,
    onResumeProgress: (WatchProgress) -> Unit,
    onRemoveProgress: (String) -> Unit,
    onSelectService: (StreamingService) -> Unit,
    onNavigateTab: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    val featured = snapshot.featured
    val series = snapshot.series
    val topMovies = snapshot.topMovies
    val recentItems = snapshot.recentItems
    val itemsById = snapshot.itemsById
    val fourKCount = snapshot.fourKMovieCount
    val activePlaylistLabel = remember(snapshot.playlists, settings.activePlaylistId) {
        snapshot.playlists.firstOrNull { it.id == settings.activePlaylistId }?.name ?: "All Playlists"
    }
    var playlistMenuOpen by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(top = 12.dp, bottom = 110.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        // Top Header Bar
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                CineoWordmark()
                Spacer(Modifier.width(12.dp))
                Box {
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(0.5.dp, palette.border),
                        modifier = Modifier.clickable { playlistMenuOpen = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.Layers, null, tint = palette.accentGlow, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = activePlaylistLabel,
                                color = palette.textPrimary,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                            )
                            Icon(Icons.Rounded.KeyboardArrowDown, null, tint = palette.textSecondary, modifier = Modifier.size(16.dp))
                        }
                    }
                    DropdownMenu(
                        expanded = playlistMenuOpen,
                        onDismissRequest = { playlistMenuOpen = false },
                    ) {
                        DropdownMenuItem(
                            text = { Text("All Playlists") },
                            onClick = { playlistMenuOpen = false; onSelectPlaylist(null) },
                        )
                        snapshot.playlists.forEach { pl ->
                            DropdownMenuItem(
                                text = { Text("${pl.name} (${pl.movieCount}M • ${pl.seriesCount}S)") },
                                onClick = { playlistMenuOpen = false; onSelectPlaylist(pl.id) },
                            )
                        }
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { onNavigateTab("search") },
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(palette.surface),
                ) {
                    Icon(Icons.Rounded.Search, "Search", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(6.dp))
                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(palette.surface),
                ) {
                    Icon(Icons.Rounded.Settings, "Settings", tint = palette.textPrimary, modifier = Modifier.size(18.dp))
                }
            }
        }

        // Featured Hero Carousel
        if (featured.isNotEmpty() && !settings.liteMode) {
            item(contentType = "hero") {
                val pagerState = rememberPagerState(pageCount = { featured.size })
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    HorizontalPager(
                        state = pagerState,
                        beyondViewportPageCount = 0,
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        pageSpacing = 12.dp,
                    ) { page ->
                        val item = featured[page]
                        HeroBannerCard(
                            item = item,
                            onWatch = { onPlayItem(item) },
                            onToggleList = { onToggleWatchlist(item) },
                            onInfo = { onOpenDetail(item) },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        repeat(featured.size) { idx ->
                            val active = idx == pagerState.currentPage
                            Box(
                                modifier = Modifier
                                    .height(6.dp)
                                    .width(if (active) 22.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (active) palette.accent else palette.textSecondary.copy(alpha = 0.35f)),
                            )
                        }
                    }
                }
            }
        }

        // Browse by Streaming Service (Netflix, Prime, Max, Disney+, Apple TV+, Hulu, Paramount+, Peacock)
        item(contentType = "services") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("Browse by Service")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    items(StreamingService.entries, key = { it.name }, contentType = { "service_pill" }) { svc ->
                        val brandColor = Color(svc.brandHex)
                        Surface(
                            color = brandColor.copy(alpha = 0.22f),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, brandColor.copy(alpha = 0.7f)),
                            modifier = Modifier.clickable { onSelectService(svc) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(brandColor),
                                )
                                Text(
                                    text = svc.shortLabel,
                                    color = palette.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Black,
                                    letterSpacing = 0.3.sp,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Continue Watching
        if (snapshot.continueWatching.isNotEmpty()) {
            item(contentType = "row") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Continue watching", onAction = { onNavigateTab("mylist") })
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(snapshot.continueWatching, key = { it.mediaKey }, contentType = { "continue" }) { progress ->
                            val matched = itemsById[progress.itemId]
                            ContinueWatchingCard(
                                progress = progress,
                                accentHex = matched?.accentHex ?: 0xFF1E3A8A,
                                secondaryHex = matched?.secondaryAccentHex ?: 0xFF0F172A,
                                onClick = { onResumeProgress(progress) },
                                onRemove = { onRemoveProgress(progress.mediaKey) },
                            )
                        }
                    }
                }
            }
        }

        // Quick-Access 2x2 VOD Grid (adapted from Video 1 without Live TV / Sports)
        item {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionTile(
                        title = "Resume",
                        subtitle = "${snapshot.continueWatching.size} in progress",
                        icon = Icons.Rounded.History,
                        iconTint = palette.accent,
                        modifier = Modifier.weight(1f),
                        onClick = { snapshot.continueWatching.firstOrNull()?.let(onResumeProgress) ?: onNavigateTab("mylist") },
                    )
                    QuickActionTile(
                        title = "My List",
                        subtitle = "${snapshot.watchlistItems.size} saved",
                        icon = Icons.Rounded.Bookmark,
                        iconTint = palette.accentGlow,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("mylist") },
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QuickActionTile(
                        title = "Collections",
                        subtitle = "Free metadata",
                        icon = Icons.Rounded.Layers,
                        iconTint = Color(0xFF14B8A6),
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("movies") },
                    )
                    QuickActionTile(
                        title = "4K Releases",
                        subtitle = "$fourKCount titles",
                        icon = Icons.Rounded.AutoAwesome,
                        iconTint = palette.starGold,
                        modifier = Modifier.weight(1f),
                        onClick = { onNavigateTab("movies") },
                    )
                }
            }
        }

        // Top 10 Movies Today
        if (topMovies.isNotEmpty()) {
            item(contentType = "row") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Top 10 Movies Today", onAction = { onNavigateTab("movies") })
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        itemsIndexed(topMovies, key = { _, it -> it.id }, contentType = { _, _ -> "poster" }) { idx, item ->
                            PosterCard(item = item, rank = idx + 1, onClick = { onOpenDetail(item) })
                        }
                    }
                }
            }
        }

        // Trending Series
        if (series.isNotEmpty()) {
            item(contentType = "row") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    SectionHeader("Trending Series", onAction = { onNavigateTab("series") })
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(series, key = { it.id }, contentType = { "poster" }) { item ->
                            PosterCard(item = item, onClick = { onOpenDetail(item) })
                        }
                    }
                }
            }
        }

        // Recently Added
        item(contentType = "row") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionHeader("Recently Added", onAction = { onNavigateTab("movies") })
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(recentItems, key = { it.id }, contentType = { "poster" }) { item ->
                        PosterCard(item = item, width = 118.dp, height = 172.dp, onClick = { onOpenDetail(item) })
                    }
                }
            }
        }
    }
}

@Composable
private fun HeroBannerCard(
    item: VodItem,
    onWatch: () -> Unit,
    onToggleList: () -> Unit,
    onInfo: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(320.dp)
            .clip(shape)
            .border(BorderStroke(0.8.dp, palette.border.copy(alpha = 0.7f)), shape)
            .clickable(onClick = onInfo),
    ) {
        CinematicArtwork(
            url = item.backdropUrl ?: item.posterUrl,
            title = item.cleanTitle,
            accentHex = item.accentHex,
            secondaryAccentHex = item.secondaryAccentHex,
            decodeWidthDp = 420.dp,
            decodeHeightDp = 320.dp,
            showTypographyFallback = false,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        colors = listOf(Color(0x22000000), Color(0x880B0D14), Color(0xEE0B0D14)),
                    ),
                ),
        )
        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(18.dp),
        ) {
            Surface(
                color = Color(0x881E1B4B),
                shape = RoundedCornerShape(50),
                border = BorderStroke(0.5.dp, Color.White.copy(alpha = 0.25f)),
            ) {
                Text(
                    text = "NEW ON ${item.playlistName.uppercase()}",
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.6.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = item.cleanTitle.uppercase(),
                color = Color.White,
                fontSize = 24.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 0.8.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                val meta = buildList {
                    if (item.genres.isNotEmpty()) add(item.genres.take(2).joinToString(", "))
                    item.year?.let { add(it.toString()) }
                }.joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(meta, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp)
                }
                item.rating?.let { r ->
                    Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(13.dp))
                    Text(String.format("%.1f", r), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
                if (item.qualityTag.isNotBlank()) {
                    Text("• ${item.qualityTag}", color = Color(0xFF93C5FD), fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (item.overview.isNotBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = item.overview,
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    color = palette.accent,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier.clickable(onClick = onWatch),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Watch now", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                }
                Surface(
                    color = Color(0x661E293B),
                    shape = RoundedCornerShape(50),
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.28f)),
                    modifier = Modifier.clickable(onClick = onToggleList),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (item.isInWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                            null,
                            tint = Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            if (item.isInWatchlist) "Saved" else "My List",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
                IconButton(
                    onClick = onInfo,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .border(BorderStroke(0.8.dp, Color.White.copy(alpha = 0.35f)), CircleShape),
                ) {
                    Icon(Icons.Rounded.Info, "Details", tint = Color.White, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun ContinueWatchingCard(
    progress: WatchProgress,
    accentHex: Long,
    secondaryHex: Long,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    val shape = RoundedCornerShape(14.dp)
    Column(modifier = Modifier.width(210.dp).clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(118.dp)
                .clip(shape)
                .border(BorderStroke(0.5.dp, palette.border.copy(alpha = 0.6f)), shape),
        ) {
            CinematicArtwork(
                url = progress.artworkUrl,
                title = progress.title,
                accentHex = accentHex,
                secondaryAccentHex = secondaryHex,
                showTypographyFallback = false,
                decodeWidthDp = 210.dp,
                decodeHeightDp = 118.dp,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(Color(0xBB000000))
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Remove from Continue Watching", tint = Color.White, modifier = Modifier.size(14.dp))
            }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 10.dp, bottom = 12.dp)
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(16.dp))
            }
            Text(
                text = progress.remainingLabel,
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 10.dp, bottom = 16.dp),
            )
            LinearProgressIndicator(
                progress = { progress.fraction },
                color = palette.accent,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .align(Alignment.BottomCenter),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = progress.title,
            color = palette.textPrimary,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = progress.subtitle,
            color = palette.textSecondary,
            fontSize = 11.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun QuickActionTile(
    title: String,
    subtitle: String,
    icon: ImageVector,
    iconTint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(0.6.dp, palette.border),
        modifier = modifier.clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(10.dp))
            Column {
                Text(title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(subtitle, color = palette.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
