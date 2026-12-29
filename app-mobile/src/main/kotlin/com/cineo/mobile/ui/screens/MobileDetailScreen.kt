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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.ui.platform.LocalContext
import android.content.Intent
import android.net.Uri
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.cineo.mobile.ui.components.CinematicArtwork
import com.cineo.mobile.ui.theme.LocalCineoPalette

@Composable
fun MobileDetailScreen(
    item: VodItem?,
    episodes: List<VodEpisode>,
    isLoadingDetails: Boolean,
    onBack: () -> Unit,
    onPlayMovie: (VodItem, VodSourceOption?) -> Unit,
    onPlayEpisode: (VodItem, VodEpisode) -> Unit,
    onToggleWatchlist: (VodItem) -> Unit,
    onMarkWatched: ((VodItem, Boolean) -> Unit)? = null,
    onDownloadMovie: ((VodItem, VodSourceOption?) -> Unit)? = null,
    downloadLabel: String? = null,
) {
    val palette = LocalCineoPalette.current
    val context = LocalContext.current
    if (item == null) {
        Box(Modifier.fillMaxSize().background(palette.background), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = palette.accent)
        }
        return
    }

    val seasons = remember(episodes) { episodes.map { it.seasonNumber }.distinct().sorted() }
    var selectedSeason by remember(seasons) { mutableIntStateOf(seasons.firstOrNull() ?: 1) }
    var seasonMenuOpen by remember { mutableStateOf(false) }
    var showSourcesDialog by remember { mutableStateOf(false) }
    var selectedSource by remember(item.id) { mutableStateOf<VodSourceOption?>(null) }

    val seasonEpisodes = remember(episodes, selectedSeason) {
        episodes.filter { it.seasonNumber == selectedSeason }
    }
    val resumeEp = remember(episodes) {
        episodes.firstOrNull { it.progress != null && !it.progress!!.completed } ?: episodes.firstOrNull()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(bottom = 48.dp),
    ) {
        // Backdrop Hero — framed with TopCenter alignment below the status bar so artwork isn't cropped off
        item {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(310.dp),
            ) {
                CinematicArtwork(
                    url = item.backdropUrl ?: item.posterUrl,
                    title = item.cleanTitle,
                    accentHex = item.accentHex,
                    secondaryAccentHex = item.secondaryAccentHex,
                    showTypographyFallback = false,
                    imageAlignment = Alignment.TopCenter,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color(0x66000000), Color.Transparent, palette.background),
                            ),
                        ),
                )
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .padding(16.dp)
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color(0x99000000))
                        .align(Alignment.TopStart),
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = Color.White)
                }
            }
        }

        // Metadata & Actions
        item {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp),
            ) {
                Text(
                    text = item.cleanTitle.uppercase(),
                    color = palette.textPrimary,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Black,
                    letterSpacing = 0.6.sp,
                )
                Spacer(Modifier.height(8.dp))
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item.year?.let { Text(it.toString(), color = palette.textSecondary, fontSize = 13.sp) }
                    if (item.kind == MediaKind.SERIES && seasons.isNotEmpty()) {
                        Text("• ${seasons.size} Seasons", color = palette.textSecondary, fontSize = 13.sp)
                    } else if (item.durationMinutes != null) {
                        Text("• ${item.durationMinutes}m", color = palette.textSecondary, fontSize = 13.sp)
                    }
                    item.rating?.let { r ->
                        Icon(Icons.Rounded.Star, null, tint = palette.starGold, modifier = Modifier.size(14.dp))
                        Text(String.format("%.1f", r), color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    if (item.contentRating.isNotBlank()) {
                        Text("• ${item.contentRating}", color = palette.textSecondary, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (item.languageCode != "OTHER") MetaPill(item.languageCode, palette.accent.copy(alpha = 0.22f), palette.accent)
                    if (item.qualityTag.isNotBlank()) MetaPill(item.qualityTag, palette.accent.copy(alpha = 0.2f), palette.accent)
                    MetaPill("Playlist: ${item.playlistName}", palette.accentGlow.copy(alpha = 0.18f), palette.accentGlow)
                    MetaPill(item.metadataSource, palette.surfaceElevated, palette.textSecondary)
                }
                if (item.overview.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        text = item.overview,
                        color = palette.textPrimary.copy(alpha = 0.86f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                    )
                }
                if (item.cast.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "Starring: ${item.cast.take(5).joinToString(", ")}",
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                }

                Spacer(Modifier.height(16.dp))
                // Primary Play / Resume CTA
                val movieProgress = item.progress
                val ctaLabel = when {
                    item.kind == MediaKind.SERIES && resumeEp?.progress != null -> "Resume S${resumeEp.seasonNumber} • E${resumeEp.episodeNumber}"
                    item.kind == MediaKind.SERIES && resumeEp != null -> "Play S${resumeEp.seasonNumber} • E${resumeEp.episodeNumber}"
                    movieProgress != null && !movieProgress.completed -> "Resume (${movieProgress.remainingLabel})"
                    else -> "Play Movie"
                }
                Surface(
                    color = palette.accent,
                    shape = RoundedCornerShape(50),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .clickable {
                            if (item.kind == MediaKind.SERIES && resumeEp != null) onPlayEpisode(item, resumeEp)
                            else onPlayMovie(item, selectedSource)
                        },
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(ctaLabel, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.6.dp, palette.border),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onToggleWatchlist(item) },
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                if (item.isInWatchlist) Icons.Rounded.Check else Icons.Rounded.Add,
                                null,
                                tint = palette.textPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                if (item.isInWatchlist) "In My List" else "My List",
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                    Surface(
                        color = palette.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.6.dp, palette.border),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { showSourcesDialog = true },
                    ) {
                        Row(
                            modifier = Modifier.padding(vertical = 10.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(Icons.Rounded.SwapHoriz, null, tint = palette.textPrimary, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            val srcCount = maxOf(item.sourceCount, item.alternateSources.size, 1)
                            Text(
                                text = if (srcCount > 1) "$srcCount Qualities" else "Quality",
                                color = palette.textPrimary,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    if (onMarkWatched != null) {
                        val isWatched = item.progress?.completed == true
                        Surface(
                            color = palette.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.6.dp, palette.border),
                            modifier = Modifier.weight(1f).clickable { onMarkWatched(item, !isWatched) },
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.DoneAll, null, tint = if (isWatched) palette.accent else palette.textPrimary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(if (isWatched) "Watched" else "Mark Watched", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (!item.trailerUrl.isNullOrBlank()) {
                        Surface(
                            color = palette.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.6.dp, palette.border),
                            modifier = Modifier.weight(1f).clickable {
                                runCatching {
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(item.trailerUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }
                            },
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Movie, null, tint = palette.textPrimary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Trailer", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    if (item.kind == MediaKind.MOVIE && onDownloadMovie != null) {
                        Surface(
                            color = palette.surface,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(0.6.dp, palette.border),
                            modifier = Modifier.weight(1f).clickable { onDownloadMovie(item, selectedSource) },
                        ) {
                            Row(
                                modifier = Modifier.padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(Icons.Rounded.Download, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(downloadLabel ?: "Save Offline", color = palette.textPrimary, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                if (isLoadingDetails) {
                    Spacer(Modifier.height(10.dp))
                    Text("Refreshing Xtream + free metadata...", color = palette.textSecondary, fontSize = 11.sp)
                }
            }
        }

        // Episodes Section for Series
        if (item.kind == MediaKind.SERIES && seasonEpisodes.isNotEmpty()) {
            item {
                Spacer(Modifier.height(22.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box {
                        Surface(
                            color = palette.surface,
                            shape = RoundedCornerShape(50),
                            border = BorderStroke(0.6.dp, palette.border),
                            modifier = Modifier.clickable { seasonMenuOpen = true },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text("Season $selectedSeason", color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Icon(Icons.Rounded.KeyboardArrowDown, null, tint = palette.textSecondary, modifier = Modifier.size(18.dp))
                            }
                        }
                        DropdownMenu(expanded = seasonMenuOpen, onDismissRequest = { seasonMenuOpen = false }) {
                            seasons.forEach { s ->
                                DropdownMenuItem(
                                    text = { Text("Season $s") },
                                    onClick = { selectedSeason = s; seasonMenuOpen = false },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("${seasonEpisodes.size} Episodes", color = palette.textSecondary, fontSize = 12.sp)
                }
                Spacer(Modifier.height(12.dp))
            }
            items(seasonEpisodes, key = { it.id }) { ep ->
                val active = ep.id == resumeEp?.id && ep.progress != null
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 18.dp, vertical = 6.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(palette.surface)
                        .border(
                            BorderStroke(if (active) 1.5.dp else 0.5.dp, if (active) palette.accent else palette.border),
                            RoundedCornerShape(14.dp),
                        )
                        .clickable { onPlayEpisode(item, ep) }
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .width(106.dp)
                            .height(64.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    ) {
                        CinematicArtwork(
                            url = ep.stillUrl ?: item.backdropUrl ?: item.posterUrl,
                            title = ep.title,
                            accentHex = item.accentHex,
                            secondaryAccentHex = item.secondaryAccentHex,
                            showTypographyFallback = false,
                            modifier = Modifier.fillMaxSize(),
                        )
                        ep.progress?.let { p ->
                            LinearProgressIndicator(
                                progress = { p.fraction },
                                color = palette.accent,
                                trackColor = Color.White.copy(alpha = 0.25f),
                                modifier = Modifier.fillMaxWidth().height(3.dp).align(Alignment.BottomCenter),
                            )
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "${ep.episodeNumber}. ${ep.title}",
                            color = palette.textPrimary,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val durLabel = buildString {
                            ep.durationMinutes?.let { append("${it}m") }
                            ep.progress?.let {
                                if (isNotEmpty()) append(" • ")
                                append(it.remainingLabel)
                            }
                        }
                        if (durLabel.isNotBlank()) {
                            Text(durLabel, color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (ep.overview.isNotBlank()) {
                            Text(
                                text = ep.overview,
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Icon(Icons.Rounded.PlayArrow, null, tint = palette.textPrimary, modifier = Modifier.size(22.dp))
                }
            }
        }
    }

    if (showSourcesDialog) {
        AlertDialog(
            onDismissRequest = { showSourcesDialog = false },
            title = { Text("Choose Quality & Language") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val opts = item.alternateSources.ifEmpty {
                        listOf(
                            VodSourceOption(
                                playlistId = item.playlistId,
                                playlistName = item.playlistName,
                                streamId = item.remoteId,
                                containerExtension = item.containerExtension,
                                streamUrl = item.streamUrl,
                                qualityLabel = item.qualityTag.ifBlank { "HD" },
                                languageCode = item.languageCode,
                                rawTitle = item.rawTitle,
                            ),
                        )
                    }
                    opts.forEach { opt ->
                        Surface(
                            color = palette.surfaceElevated,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedSource = opt
                                    showSourcesDialog = false
                                    onPlayMovie(item, opt)
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    val label = buildList {
                                        if (opt.languageCode != "OTHER") add(opt.languageCode)
                                        add(opt.qualityLabel)
                                        add(opt.containerExtension.uppercase())
                                    }.joinToString(" • ")
                                    Text(label, color = palette.accent, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(
                                        text = opt.rawTitle.ifBlank { opt.playlistName },
                                        color = palette.textSecondary,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Text(opt.playlistName, color = palette.textSecondary, fontSize = 11.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showSourcesDialog = false }) { Text("Close") } },
        )
    }
}

@Composable
private fun MetaPill(text: String, bg: Color, fg: Color) {
    Surface(color = bg, shape = RoundedCornerShape(6.dp)) {
        Text(
            text = text,
            color = fg,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
