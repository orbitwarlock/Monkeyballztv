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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.cineo.core.data.CineoRepository
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.MediaKind
import com.cineo.core.model.TraktDeviceCode
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.VodItem
import com.cineo.tv.ui.components.TvFocusButton
import com.cineo.tv.ui.components.TvPosterCard
import com.cineo.tv.ui.theme.LocalTvPalette
import com.cineo.tv.ui.theme.tvPaletteFor
import kotlinx.coroutines.launch

@Composable
fun TvBrowseGridScreen(
    title: String,
    items: List<VodItem>,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalTvPalette.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Text(title, color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(18.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            items(items, key = { it.id }) { item ->
                TvPosterCard(item = item, onClick = { onOpenDetail(item) })
            }
        }
    }
}

@Composable
fun TvSearchScreen(
    snapshot: CineoSnapshot,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalTvPalette.current
    var query by remember { mutableStateOf("") }
    val filtered = remember(snapshot.items, query) {
        if (query.isBlank()) snapshot.items
        else {
            val q = query.trim().lowercase()
            snapshot.items.filter {
                q in it.cleanTitle.lowercase() || q in it.rawTitle.lowercase() ||
                    it.genres.any { g -> q in g.lowercase() } || it.cast.any { c -> q in c.lowercase() }
            }
        }
    }
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Text("Search Movies & Series", color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(14.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            placeholder = { Text("Type title or genre...") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(0.6f),
        )
        Spacer(Modifier.height(18.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 156.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp),
            horizontalArrangement = Arrangement.spacedBy(18.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            items(filtered, key = { it.id }) { item ->
                TvPosterCard(item = item, onClick = { onOpenDetail(item) })
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    settings: AppSettings,
) {
    val palette = LocalTvPalette.current
    val scope = rememberCoroutineScope()
    var feedback by remember { mutableStateOf<String?>(null) }
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var playlistName by remember { mutableStateOf("My IPTV") }
    var tmdbKey by remember(settings.tmdbApiKey) { mutableStateOf(settings.tmdbApiKey) }
    var omdbKey by remember(settings.omdbApiKey) { mutableStateOf(settings.omdbApiKey) }
    var traktId by remember(settings.traktClientId) { mutableStateOf(settings.traktClientId) }
    var traktSecret by remember(settings.traktClientSecret) { mutableStateOf(settings.traktClientSecret) }
    var deviceCode by remember { mutableStateOf<TraktDeviceCode?>(null) }
    var pendingRemove by remember { mutableStateOf<PlaylistAccount?>(null) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text("Settings, Themes & Sync", color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
            feedback?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, color = palette.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
        }

        // Theme Row
        item {
            Text("Theme", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                CineoThemeId.entries.forEach { theme ->
                    val p = tvPaletteFor(theme)
                    val active = settings.themeId == theme
                    Surface(
                        color = if (active) palette.surfaceElevated else palette.surface,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(if (active) 2.5.dp else 1.dp, if (active) palette.accent else palette.border),
                        modifier = Modifier
                            .focusable()
                            .clickable { scope.launch { repository.setTheme(theme) } },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(p.background)
                                    .border(2.dp, p.accent, CircleShape),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(theme.displayName, color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        }
                    }
                }
            }
        }

        // Playlist Login
        item {
            Surface(
                color = palette.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth(0.75f),
            ) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Xtream Codes IPTV Login (VOD Only)", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("Active Playlists: ${snapshot.playlists.joinToString { it.name }}", color = palette.textSecondary, fontSize = 13.sp)
                    snapshot.playlists.forEach { pl ->
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("${pl.name}: ${pl.movieCount} movies / ${pl.seriesCount} series", color = palette.textPrimary, fontSize = 13.sp)
                                if (pl.movieSyncWarning.isNotBlank()) Text("Movie sync: ${pl.movieSyncWarning}", color = Color(0xFFF59E0B), fontSize = 12.sp)
                                if (pl.seriesSyncWarning.isNotBlank()) Text("Series sync: ${pl.seriesSyncWarning}", color = Color(0xFFF59E0B), fontSize = 12.sp)
                            }
                            TvFocusButton("Refresh") {
                                scope.launch {
                                    val result = repository.refreshPlaylist(pl.id)
                                    feedback = result.fold({ "Refreshed ${pl.name}" }, { it.message ?: "Refresh failed" })
                                }
                            }
                            TvFocusButton(if (pl.isDemo) "Delete Demo" else "Remove") { pendingRemove = pl }
                        }
                    }
                    if (settings.demoCatalogDisabled && snapshot.playlists.none { it.isDemo }) {
                        TvFocusButton("Restore Demo Catalog") {
                            scope.launch { repository.restoreDemoCatalog(); feedback = "Demo catalog restored" }
                        }
                    }
                    OutlinedTextField(value = playlistName, onValueChange = { playlistName = it }, label = { Text("Playlist Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = { Text("Server URL (http://host:port)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvFocusButton("Login & Sync VOD", isPrimary = true) {
                            scope.launch {
                                val res = repository.addOrSyncPlaylist(playlistName, serverUrl, username, password)
                                feedback = res.fold(
                                    onSuccess = {
                                        "Synced ${it.movieCount} movies & ${it.seriesCount} series" +
                                            listOf(it.movieSyncWarning, it.seriesSyncWarning).filter { warning -> warning.isNotBlank() }
                                                .joinToString(" • ", prefix = if (it.movieSyncWarning.isNotBlank() || it.seriesSyncWarning.isNotBlank()) " • " else "")
                                    },
                                    onFailure = { it.message ?: "Login failed" },
                                )
                            }
                        }
                        TvFocusButton("Enrich Free Metadata") {
                            scope.launch {
                                val count = repository.enrichVisibleCatalog(12)
                                feedback = "Enriched $count title(s) via TVMaze/iTunes/TMDB"
                            }
                        }
                        TvFocusButton("Sync Trakt") {
                            scope.launch {
                                val res = repository.syncWithTraktNow()
                                feedback = res.getOrElse { it.message ?: "Connect Trakt on Mobile or Settings first" }
                            }
                        }
                    }
                }
            }
        }

        item {
            Surface(color = palette.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(0.8f)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Metadata Providers", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("TVMaze and iTunes are free and enabled by default. Optional keys improve artwork and ratings.", color = palette.textSecondary, fontSize = 13.sp)
                    OutlinedTextField(value = tmdbKey, onValueChange = { tmdbKey = it }, label = { Text("TMDB API key (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = omdbKey, onValueChange = { omdbKey = it }, label = { Text("OMDb API key (optional)") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    TvFocusButton("Save Metadata Keys", isPrimary = true) {
                        scope.launch {
                            repository.updateSettings { it.copy(tmdbApiKey = tmdbKey.trim(), omdbApiKey = omdbKey.trim()) }
                            feedback = "Metadata keys saved"
                        }
                    }
                }
            }
        }

        item {
            Surface(color = palette.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth(0.8f)) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Trakt Cross-Device Sync", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(if (settings.traktUsername.isBlank()) "Connect to sync your My List and progress" else "Connected as ${settings.traktUsername}", color = palette.textSecondary, fontSize = 13.sp)
                    OutlinedTextField(value = traktId, onValueChange = { traktId = it }, label = { Text("Trakt Client ID") }, modifier = Modifier.fillMaxWidth(), singleLine = true)
                    OutlinedTextField(value = traktSecret, onValueChange = { traktSecret = it }, label = { Text("Trakt Client Secret") }, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth(), singleLine = true)
                    val currentCode = deviceCode
                    if (currentCode != null) {
                        Text("Open ${currentCode.verificationUrl} and enter: ${currentCode.userCode}", color = palette.accent, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TvFocusButton("I've Authorized") {
                            scope.launch {
                                val result = repository.completeTraktDeviceAuth(traktId.trim(), traktSecret.trim(), currentCode.deviceCode)
                                feedback = result.fold(
                                    { username ->
                                        if (username == null) "Authorization pending. Try again after confirming on Trakt."
                                        else { deviceCode = null; "Trakt connected as $username" }
                                    },
                                    { it.message ?: "Trakt sign-in failed" },
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvFocusButton("Connect Device", isPrimary = true) {
                            scope.launch {
                                val result = repository.startTraktDeviceAuth(traktId.trim())
                                result.onSuccess { deviceCode = it }
                                result.onFailure { feedback = it.message ?: "Connection failed" }
                            }
                        }
                        TvFocusButton("Sync My List") {
                            scope.launch {
                                val result = repository.syncWithTraktNow()
                                feedback = result.getOrElse { it.message ?: "Sync failed" }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingRemove?.let { playlist ->
        AlertDialog(
            onDismissRequest = { pendingRemove = null },
            title = { Text(if (playlist.isDemo) "Delete demo catalog?" else "Remove ${playlist.name}?") },
            text = { Text(if (playlist.isDemo)
                "Demo titles and their local progress will be removed and won't return after restarting. You can restore the demo later from Settings."
                else "Remove this playlist, its titles and local playback progress?") },
            confirmButton = {
                TvFocusButton("Confirm Delete") {
                    pendingRemove = null
                    scope.launch { repository.removePlaylist(playlist.id); feedback = "Removed ${playlist.name}" }
                }
            },
            dismissButton = { TvFocusButton("Cancel") { pendingRemove = null } },
        )
    }

}
