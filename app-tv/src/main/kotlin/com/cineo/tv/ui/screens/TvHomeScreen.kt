package com.cineo.tv.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.model.MediaKind
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodItem
import com.cineo.core.model.WatchProgress
import com.cineo.tv.ui.components.TvArtwork
import com.cineo.tv.ui.components.TvFocusButton
import com.cineo.tv.ui.components.TvPosterCard
import com.cineo.tv.ui.theme.LocalTvPalette

@Composable
fun TvHomeScreen(
    snapshot: CineoSnapshot,
    liteMode: Boolean = false,
    onOpenDetail: (VodItem) -> Unit,
    onPlayItem: (VodItem) -> Unit,
    onToggleWatchlist: (VodItem) -> Unit,
    onResumeProgress: (WatchProgress) -> Unit,
    onRemoveProgress: (String) -> Unit,
    onSelectService: (StreamingService) -> Unit,
) {
    val palette = LocalTvPalette.current
    val itemsById = snapshot.itemsById
    val hero = snapshot.featured.firstOrNull()
    val topMovies = snapshot.topMovies
    val trendingSeries = remember(snapshot.series, liteMode) {
        snapshot.series.take(if (liteMode) 10 else 16)
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(bottom = 48.dp),
        verticalArrangement = Arrangement.spacedBy(26.dp),
    ) {
        // Full-bleed Widescreen Hero Spotlight (simplified in Lite Mode for ultra-low-RAM TV boxes)
        if (hero != null) {
            item(contentType = "hero") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(if (liteMode) 280.dp else 380.dp),
                ) {
                    if (!liteMode) {
                        TvArtwork(
                            url = hero.backdropUrl ?: hero.posterUrl,
                            title = hero.cleanTitle,
                            accentHex = hero.accentHex,
                            secondaryAccentHex = hero.secondaryAccentHex,
                            decodeWidthPx = 720,
                            decodeHeightPx = 405,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Single bottom-to-left scrim gradient instead of 2 full-screen blended boxes
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.horizontalGradient(
                                        colors = listOf(
                                            palette.background,
                                            palette.background.copy(alpha = 0.82f),
                                            palette.background.copy(alpha = 0.15f),
                                        ),
                                    ),
                                ),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(palette.surface),
                        )
                    }

                    Column(
                        modifier = Modifier
                            .align(Alignment.CenterStart)
                            .padding(start = 36.dp, end = 340.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text("MONKEYBALLZ TV", color = palette.accent, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                        Surface(
                            color = palette.accentGlow.copy(alpha = 0.28f),
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(0.8.dp, palette.accentGlow.copy(alpha = 0.6f)),
                        ) {
                            Text(
                                text = "NEW ON ${hero.playlistName.uppercase()}",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.8.sp,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                            )
                        }
                        Text(
                            text = hero.cleanTitle.uppercase(),
                            color = Color.White,
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Black,
                            letterSpacing = 1.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            val meta = buildList {
                                if (hero.genres.isNotEmpty()) add(hero.genres.take(2).joinToString(", "))
                                hero.year?.let { add(it.toString()) }
                            }.joinToString(" • ")
                            if (meta.isNotBlank()) {
                                Text(meta, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp)
                            }
                            hero.rating?.let { r ->
                                Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(16.dp))
                                Text(String.format("%.1f", r), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                            if (hero.qualityTag.isNotBlank()) {
                                Text("• ${hero.qualityTag}", color = Color(0xFF93C5FD), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        if (hero.overview.isNotBlank()) {
                            Text(
                                text = hero.overview,
                                color = Color.White.copy(alpha = 0.82f),
                                fontSize = 15.sp,
                                lineHeight = 22.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TvFocusButton(
                                label = "Watch Now",
                                icon = Icons.Rounded.PlayArrow,
                                isPrimary = true,
                                onClick = { onPlayItem(hero) },
                            )
                            TvFocusButton(
                                label = if (hero.isInWatchlist) "Saved" else "My List",
                                icon = if (hero.isInWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                onClick = { onToggleWatchlist(hero) },
                            )
                            TvFocusButton(
                                label = "Details",
                                icon = Icons.Rounded.Info,
                                onClick = { onOpenDetail(hero) },
                            )
                        }
                    }
                }
            }
        }

        // Browse by Streaming Service Row (Netflix, Prime, HBO Max, Disney+, Apple TV+, Hulu, Paramount+, Peacock)
        item(contentType = "services") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Browse by Service",
                    color = palette.textPrimary,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 36.dp),
                )
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 36.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    items(StreamingService.entries, key = { it.name }, contentType = { "service_pill" }) { svc ->
                        TvServicePill(service = svc, onClick = { onSelectService(svc) })
                    }
                }
            }
        }

        // Continue Watching Landscape Row
        if (snapshot.continueWatching.isNotEmpty()) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Continue Watching",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(snapshot.continueWatching.take(12), key = { it.mediaKey }, contentType = { "continue" }) { progress ->
                            val matched = itemsById[progress.itemId]
                            TvContinueCard(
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

        // Top 10 Movies Today
        if (topMovies.isNotEmpty()) {
            item(contentType = "row") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Top 10 Movies Today",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        itemsIndexed(topMovies, key = { _, it -> it.id }, contentType = { _, _ -> "poster" }) { idx, item ->
                            TvPosterCard(item = item, rank = idx + 1, liteMode = liteMode, onClick = { onOpenDetail(item) })
                        }
                    }
                }
            }
        }

        // Trending Series
        if (trendingSeries.isNotEmpty()) {
            item(contentType = "row") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        "Trending Series",
                        color = palette.textPrimary,
                        fontSize = 20.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 36.dp),
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 36.dp),
                        horizontalArrangement = Arrangement.spacedBy(18.dp),
                    ) {
                        items(trendingSeries, key = { it.id }, contentType = { "poster" }) { item ->
                            TvPosterCard(item = item, liteMode = liteMode, onClick = { onOpenDetail(item) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvServicePill(service: StreamingService, onClick: () -> Unit) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    val brandColor = Color(service.brandHex)
    Surface(
        color = if (focused) brandColor else brandColor.copy(alpha = 0.24f),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(if (focused) 2.5.dp else 1.dp, if (focused) Color.White else brandColor.copy(alpha = 0.7f)),
        modifier = Modifier
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 18.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(if (focused) Color.White else brandColor),
            )
            Text(
                text = service.displayName,
                color = if (focused) Color.White else palette.textPrimary,
                fontSize = 14.sp,
                fontWeight = FontWeight.Black,
            )
        }
    }
}

@Composable
private fun TvContinueCard(
    progress: WatchProgress,
    accentHex: Long,
    secondaryHex: Long,
    onClick: () -> Unit,
    onRemove: () -> Unit,
) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }
    var removeFocused by remember { mutableStateOf(false) }
    Column(modifier = Modifier.width(248.dp)) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(136.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) palette.accent else palette.border.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                )
                .onFocusChanged { focused = it.isFocused }
                .focusable()
                .clickable(onClick = onClick),
        ) {
            TvArtwork(
                url = progress.artworkUrl,
                title = progress.title,
                accentHex = accentHex,
                secondaryAccentHex = secondaryHex,
                decodeWidthPx = 360,
                decodeHeightPx = 200,
                modifier = Modifier.fillMaxSize(),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000)))),
            )
            Text(
                text = "${progress.subtitle} • ${progress.remainingLabel}",
                color = Color.White,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = 12.dp, vertical = 14.dp),
            )
            LinearProgressIndicator(
                progress = { progress.fraction },
                color = palette.accent,
                trackColor = Color.White.copy(alpha = 0.25f),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(4.dp)
                    .align(Alignment.BottomCenter),
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = progress.title,
                color = if (focused) palette.textPrimary else palette.textSecondary,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            Spacer(Modifier.width(6.dp))
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(if (removeFocused) Color(0xFFEF4444) else palette.surfaceElevated)
                    .onFocusChanged { removeFocused = it.isFocused }
                    .focusable()
                    .clickable(onClick = onRemove),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Rounded.Close, "Remove", tint = Color.White, modifier = Modifier.size(14.dp))
            }
        }
    }
}
