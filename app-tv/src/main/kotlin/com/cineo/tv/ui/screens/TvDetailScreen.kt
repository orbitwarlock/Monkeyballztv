package com.cineo.tv.ui.screens

import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.cineo.core.model.MediaKind
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.model.VodSourceOption
import com.cineo.tv.ui.components.TvArtwork
import com.cineo.tv.ui.components.TvFocusButton
import com.cineo.tv.ui.theme.LocalTvPalette

@Composable
fun TvDetailScreen(
    item: VodItem?,
    episodes: List<VodEpisode>,
    onBack: () -> Unit,
    onPlayMovie: (VodItem, VodSourceOption?) -> Unit,
    onPlayEpisode: (VodItem, VodEpisode) -> Unit,
    onToggleWatchlist: (VodItem) -> Unit,
    onMarkWatched: ((VodItem, Boolean) -> Unit)? = null,
) {
    val palette = LocalTvPalette.current
    val context = LocalContext.current
    if (item == null) {
        Box(Modifier.fillMaxSize().background(palette.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.accent)
        }
        return
    }

    val seasons = remember(episodes) { episodes.map { it.seasonNumber }.distinct().sorted() }
    var selectedSeason by remember(seasons) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
    val seasonEpisodes = remember(episodes, selectedSeason) { episodes.filter { it.seasonNumber == selectedSeason } }
    val resumeEp = remember(episodes) { episodes.firstOrNull { it.progress != null && !it.progress!!.completed } ?: episodes.firstOrNull() }
    var sourceIndex by remember(item.id) { mutableIntStateOf(0) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        TvArtwork(
            url = item.backdropUrl ?: item.posterUrl,
            title = item.cleanTitle,
            accentHex = item.accentHex,
            secondaryAccentHex = item.secondaryAccentHex,
            decodeWidthPx = 800,
            decodeHeightPx = 450,
            modifier = Modifier.fillMaxSize(),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.horizontalGradient(
                        colors = listOf(palette.background, palette.background.copy(alpha = 0.88f), Color(0x66090B12)),
                    ),
                ),
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0x55000000), Color.Transparent, palette.background))),
        )

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 42.dp, vertical = 28.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TvFocusButton("Back", Icons.AutoMirrored.Rounded.ArrowBack, onClick = onBack)
                    Surface(
                        color = palette.surface.copy(alpha = 0.85f),
                        shape = RoundedCornerShape(50),
                        border = BorderStroke(0.8.dp, palette.border),
                    ) {
                        Text(
                            text = "Playlist: ${item.playlistName}  •  ${item.metadataSource}",
                            color = palette.textPrimary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                        )
                    }
                }
            }

            item {
                Column(modifier = Modifier.fillMaxWidth(0.68f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = item.cleanTitle.uppercase(),
                        color = Color.White,
                        fontSize = 42.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.sp,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        item.year?.let { Text(it.toString(), color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp) }
                        if (item.kind == MediaKind.SERIES && seasons.isNotEmpty()) {
                            Text("• ${seasons.size} Seasons", color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
                        } else if (item.durationMinutes != null) {
                            Text("• ${item.durationMinutes}m", color = Color.White.copy(alpha = 0.85f), fontSize = 15.sp)
                        }
                        item.rating?.let { r ->
                            Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(16.dp))
                            Text(String.format("%.1f", r), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        if (item.qualityTag.isNotBlank()) {
                            Surface(color = palette.accent.copy(alpha = 0.25f), shape = RoundedCornerShape(6.dp)) {
                                Text(item.qualityTag, color = Color(0xFFBFDBFE), fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                            }
                        }
                    }
                    if (item.overview.isNotBlank()) {
                        Text(
                            text = item.overview,
                            color = Color.White.copy(alpha = 0.86f),
                            fontSize = 15.sp,
                            lineHeight = 22.sp,
                        )
                    }
                    if (item.cast.isNotEmpty()) {
                        Text(
                            text = "Starring: ${item.cast.joinToString(", ")}",
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 13.sp,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        val movieProgress = item.progress
                        val cta = when {
                            item.kind == MediaKind.SERIES && resumeEp?.progress != null -> "Resume S${resumeEp.seasonNumber} • E${resumeEp.episodeNumber}"
                            item.kind == MediaKind.SERIES && resumeEp != null -> "Play S${resumeEp.seasonNumber} • E${resumeEp.episodeNumber}"
                            movieProgress != null && !movieProgress.completed -> "Resume (${movieProgress.remainingLabel})"
                            else -> "Play Movie"
                        }
                        TvFocusButton(
                            label = cta,
                            icon = Icons.Rounded.PlayArrow,
                            isPrimary = true,
                            onClick = {
                                if (item.kind == MediaKind.SERIES && resumeEp != null) onPlayEpisode(item, resumeEp)
                                else onPlayMovie(item, item.alternateSources.getOrNull(sourceIndex))
                            },
                        )
                        TvFocusButton(
                            label = if (item.isInWatchlist) "In My List" else "My List",
                            icon = if (item.isInWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                            onClick = { onToggleWatchlist(item) },
                        )
                        if (onMarkWatched != null) {
                            val isWatched = item.progress?.completed == true
                            TvFocusButton(
                                label = if (isWatched) "Watched" else "Mark Watched",
                                icon = Icons.Rounded.DoneAll,
                                onClick = { onMarkWatched(item, !isWatched) },
                            )
                        }
                        if (!item.trailerUrl.isNullOrBlank()) {
                            TvFocusButton(
                                label = "Trailer",
                                icon = Icons.Rounded.Movie,
                                onClick = {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.trailerUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    }
                                },
                            )
                        }
                        if (item.alternateSources.size > 1) {
                            val activeSrc = item.alternateSources.getOrNull(sourceIndex)
                            val srcLabel = buildList {
                                activeSrc?.languageCode?.takeIf { it != "OTHER" }?.let(::add)
                                activeSrc?.qualityLabel?.takeIf { it.isNotBlank() }?.let(::add)
                                add("${sourceIndex + 1}/${item.alternateSources.size}")
                            }.joinToString(" • ")
                            TvFocusButton(
                                label = srcLabel,
                                icon = Icons.Rounded.SwapHoriz,
                                onClick = { sourceIndex = (sourceIndex + 1) % item.alternateSources.size },
                            )
                        }
                    }
                }
            }

            if (item.kind == MediaKind.SERIES && seasonEpisodes.isNotEmpty()) {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            seasons.forEach { s ->
                                val active = s == selectedSeason
                                Surface(
                                    color = if (active) palette.surfaceElevated else Color.Transparent,
                                    shape = RoundedCornerShape(50),
                                    border = BorderStroke(if (active) 1.5.dp else 0.5.dp, if (active) palette.accent else palette.border),
                                    modifier = Modifier
                                        .focusable()
                                        .clickable { selectedSeason = s },
                                ) {
                                    Text(
                                        text = "Season $s",
                                        color = if (active) Color.White else palette.textSecondary,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        fontSize = 14.sp,
                                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                                    )
                                }
                            }
                            Spacer(Modifier.weight(1f))
                            Text("${seasonEpisodes.size} Episodes", color = palette.textSecondary, fontSize = 13.sp)
                        }

                        LazyRow(horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                            items(seasonEpisodes, key = { it.id }) { ep ->
                                TvEpisodeCard(
                                    ep = ep,
                                    series = item,
                                    onClick = { onPlayEpisode(item, ep) },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TvEpisodeCard(
    ep: VodEpisode,
    series: VodItem,
    onClick: () -> Unit,
) {
    val palette = LocalTvPalette.current
    var focused by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .width(240.dp)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .clickable(onClick = onClick),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(132.dp)
                .clip(RoundedCornerShape(12.dp))
                .border(
                    width = if (focused) 3.dp else 1.dp,
                    color = if (focused) palette.accent else palette.border.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(12.dp),
                ),
        ) {
            TvArtwork(
                url = ep.stillUrl ?: series.backdropUrl ?: series.posterUrl,
                title = ep.title,
                accentHex = series.accentHex,
                secondaryAccentHex = series.secondaryAccentHex,
                decodeWidthPx = 360,
                decodeHeightPx = 200,
                modifier = Modifier.fillMaxSize(),
            )
            ep.progress?.let { p ->
                LinearProgressIndicator(
                    progress = { p.fraction },
                    color = palette.accent,
                    trackColor = Color.White.copy(alpha = 0.25f),
                    modifier = Modifier.fillMaxWidth().height(4.dp).align(Alignment.BottomCenter),
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Text(
            text = "${ep.episodeNumber}. ${ep.title}",
            color = if (focused) Color.White else palette.textPrimary,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Text(
            text = buildString {
                ep.durationMinutes?.let { append("${it}m") }
                ep.progress?.let { if (isNotEmpty()) append(" • "); append(it.remainingLabel) }
            },
            color = if (ep.progress != null) palette.accent else palette.textSecondary,
            fontSize = 12.sp,
        )
    }
}
