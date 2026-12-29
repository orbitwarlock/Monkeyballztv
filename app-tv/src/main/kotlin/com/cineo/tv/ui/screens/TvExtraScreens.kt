package com.cineo.tv.ui.screens

import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.Coil
import com.cineo.core.data.ApkVerificationResult
import com.cineo.core.data.AppUpdateInfo
import com.cineo.core.data.AppUpdater
import com.cineo.core.data.CineoLogger
import com.cineo.core.data.CineoRepository
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.data.LanSyncManager
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.LanguagePreference
import com.cineo.core.model.MediaKind
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodItem
import com.cineo.tv.qr.QrCodeBitmap
import com.cineo.tv.qr.QrPlaylistServer
import com.cineo.tv.ui.components.TvFocusButton
import com.cineo.tv.ui.components.TvPosterCard
import com.cineo.tv.ui.theme.LocalTvPalette
import com.cineo.tv.ui.theme.tvPaletteFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

@Composable
fun TvServiceBrowseScreen(
    service: StreamingService,
    repository: CineoRepository,
    hasTmdbKey: Boolean,
    liteMode: Boolean = false,
    onBack: () -> Unit,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalTvPalette.current
    val brandColor = Color(service.brandHex)
    var items by remember(service) { mutableStateOf<List<VodItem>>(emptyList()) }
    var loading by remember(service) { mutableStateOf(true) }

    LaunchedEffect(service) {
        loading = true
        items = repository.queryByStreamingService(service, limit = 100, useTmdbIfAvailable = hasTmdbKey)
        loading = false
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            TvFocusButton("Back", onClick = onBack)
            Surface(color = brandColor.copy(alpha = 0.28f), shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, brandColor)) {
                Text(service.displayName, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp))
            }
            Text("${items.size} titles", color = palette.textSecondary, fontSize = 14.sp)
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = if (hasTmdbKey) "Matched via Xtream categories + TMDB Watch Providers" else "Matched via Xtream categories (add a free TMDB key via QR setup for full discovery)",
            color = palette.textSecondary,
            fontSize = 12.sp,
        )
        Spacer(Modifier.height(16.dp))
        when {
            loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = brandColor)
            }
            items.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No ${service.displayName} titles found yet in your playlist.", color = palette.textSecondary, fontSize = 15.sp)
            }
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(minSize = 148.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
                contentPadding = PaddingValues(bottom = 48.dp),
            ) {
                items(items, key = { it.id }, contentType = { "poster" }) { item ->
                    TvPosterCard(item = item, liteMode = liteMode, onClick = { onOpenDetail(item) })
                }
            }
        }
    }
}

@Composable
fun TvBrowseGridScreen(
    title: String,
    items: List<VodItem>,
    liteMode: Boolean = false,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalTvPalette.current
    val maxCount = if (liteMode) 60 else 120
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
    ) {
        Text(title, color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Spacer(Modifier.height(18.dp))
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 148.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            items(items.take(maxCount), key = { it.id }, contentType = { "poster" }) { item ->
                TvPosterCard(item = item, liteMode = liteMode, onClick = { onOpenDetail(item) })
            }
        }
    }
}

@Composable
fun TvSearchScreen(
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    liteMode: Boolean = false,
    onOpenDetail: (VodItem) -> Unit,
) {
    val palette = LocalTvPalette.current
    var query by remember { mutableStateOf("") }
    var filtered by remember { mutableStateOf<List<VodItem>>(emptyList()) }

    LaunchedEffect(query, snapshot.totalMovieCount, snapshot.totalSeriesCount) {
        if (query.isNotBlank()) delay(180)
        filtered = repository.queryCatalog(
            searchQuery = query.takeIf { it.isNotBlank() },
            sortMode = "Top Rated",
            limit = if (liteMode) 50 else 80,
        )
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
            items(filtered, key = { it.id }, contentType = { "poster" }) { item ->
                TvPosterCard(item = item, liteMode = liteMode, onClick = { onOpenDetail(item) })
            }
        }
    }
}

@Composable
fun TvSettingsScreen(
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    settings: AppSettings,
    initialUpdate: AppUpdateInfo? = null,
) {
    val palette = LocalTvPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember(context) { AppUpdater.getCurrentVersionName(context) }
    val currentVersionCode = remember(context) { AppUpdater.getCurrentVersionCode(context) }
    val installedSigShort = remember(context) { AppUpdater.getInstalledSignatureSha256(context)?.take(11) ?: "unknown" }
    var feedback by remember { mutableStateOf<String?>(AppUpdater.getLastCheckStatus(context).takeIf { it.isNotBlank() }) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember(initialUpdate) { mutableStateOf(initialUpdate) }
    var pendingPermissionInstall by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var signatureMismatchMsg by remember { mutableStateOf<String?>(null) }
    var downloadPercent by remember { mutableStateOf<Int?>(null) }
    var showQrModal by remember { mutableStateOf(false) }
    var playlistName by remember { mutableStateOf("") }
    var serverUrl by remember { mutableStateOf("") }
    var username by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var lanHostUrl by remember { mutableStateOf<String?>(null) }
    var showDiag by remember { mutableStateOf(false) }
    var diagSummary by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    val lanSync = remember(context) { LanSyncManager(context.applicationContext) }
    DisposableEffect(lanSync) {
        onDispose { lanSync.stopServer() }
    }

    fun installVerifiedTvApk(apk: File, update: AppUpdateInfo) {
        when (val verify = AppUpdater.verifyDownloadedApk(context, apk)) {
            is ApkVerificationResult.Valid -> {
                signatureMismatchMsg = null
                feedback = "Opening installer for v${update.versionName}..."
                AppUpdater.launchInstaller(context, apk).onFailure { err ->
                    feedback = err.message ?: "No package installer found on TV"
                }
            }
            is ApkVerificationResult.SignatureMismatch -> {
                signatureMismatchMsg =
                    "Signature mismatch (installed: ${verify.installedSigShort}… vs update: ${verify.apkSigShort}…). " +
                    "Uninstall the old TV build ONCE, then install v${update.versionName}. Future updates will install in-place."
                feedback = "Uninstall once required to switch signing key."
            }
            is ApkVerificationResult.Invalid -> {
                feedback = "Invalid APK: ${verify.reason}"
            }
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingPermissionInstall && AppUpdater.canInstallPackages(context)) {
                pendingPermissionInstall = false
                val upd = availableUpdate ?: return@LifecycleEventObserver
                val existing = downloadedApk
                if (existing != null && existing.exists()) {
                    installVerifiedTvApk(existing, upd)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background)
            .padding(horizontal = 36.dp, vertical = 24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
    ) {
        item {
            Text("Settings, Themes & Sync", color = palette.textPrimary, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(10.dp))
            if (snapshot.isSyncing) {
                Surface(
                    color = palette.accent.copy(alpha = 0.16f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(0.75f),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = palette.accent, strokeWidth = 2.5.dp, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(snapshot.syncStage ?: "Syncing playlist...", color = palette.textPrimary, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        }
                        LinearProgressIndicator(
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                        )
                        if (snapshot.syncCount > 0) {
                            Text("${snapshot.syncCount} titles saved to TV", color = palette.textSecondary, fontSize = 12.sp)
                        }
                    }
                }
            } else {
                val statusBanner = feedback ?: snapshot.statusMessage
                if (!statusBanner.isNullOrBlank()) {
                    val isError = statusBanner.contains("failed", ignoreCase = true) ||
                        statusBanner.contains("error", ignoreCase = true) ||
                        statusBanner.contains("OOM", ignoreCase = true) ||
                        statusBanner.contains("HTTP ", ignoreCase = true)
                    Text(
                        text = statusBanner,
                        color = if (isError) Color(0xFFEF4444) else palette.accent,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
            }
        }

        // App Updates Row (GitHub Releases)
        item {
            Surface(
                color = palette.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth(0.75f),
            ) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("App Updates (v$currentVersion • build $currentVersionCode • Key $installedSigShort…)", color = palette.textPrimary, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    signatureMismatchMsg?.let { warn ->
                        Text(warn, color = Color(0xFFFCA5A5), fontSize = 12.sp)
                    }
                    val pct = downloadPercent
                    if (pct != null) {
                        LinearProgressIndicator(
                            progress = { pct / 100f },
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                        )
                        Text("Downloading & verifying update... $pct%", color = palette.accent, fontSize = 13.sp)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvFocusButton(if (checkingUpdate) "Checking..." else "Check for Updates") {
                            if (checkingUpdate) return@TvFocusButton
                            checkingUpdate = true
                            signatureMismatchMsg = null
                            feedback = "Checking GitHub Releases..."
                            scope.launch {
                                val res = AppUpdater.checkForUpdate(context, isTv = true, forceRefresh = true)
                                checkingUpdate = false
                                res.onSuccess { found ->
                                    availableUpdate = found
                                    feedback = if (found != null) "Update v${found.versionName} available!" else "You're on the latest version (v$currentVersion)"
                                }.onFailure { err ->
                                    feedback = err.message ?: "Update check failed"
                                }
                            }
                        }
                        availableUpdate?.let { update ->
                            TvFocusButton("Install v${update.versionName}", isPrimary = true) {
                                if (!AppUpdater.canInstallPackages(context)) {
                                    pendingPermissionInstall = true
                                    feedback = "Allow 'Install unknown apps' for Monkeyballz TV first"
                                    AppUpdater.openInstallPermissionSettings(context).onFailure {
                                        pendingPermissionInstall = false
                                        feedback = "TV blocked unknown-app settings. Copy link or open release page instead."
                                    }
                                    return@TvFocusButton
                                }
                                scope.launch {
                                    downloadPercent = 0
                                    val res = AppUpdater.downloadUpdateApk(context, update) { p -> downloadPercent = p }
                                    downloadPercent = null
                                    res.onSuccess { apk ->
                                        downloadedApk = apk
                                        installVerifiedTvApk(apk, update)
                                    }.onFailure { err -> feedback = err.message ?: "Download failed" }
                                }
                            }
                            TvFocusButton("Copy Link") {
                                AppUpdater.copyToClipboard(context, "Monkeyballz TV APK", update.downloadUrl)
                                feedback = "APK download URL copied"
                            }
                        }
                    }
                }
            }
        }

        // TV Performance / Low-RAM Mode
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Performance (2 GB RAM TV Boxes)", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFocusButton(
                        label = if (settings.liteMode) "Lite Mode: ON" else "Lite Mode: OFF",
                        isPrimary = settings.liteMode,
                    ) {
                        scope.launch {
                            repository.setLiteMode(!settings.liteMode)
                            feedback = if (!settings.liteMode) "Lite Mode enabled (faster UI, lower RAM)" else "Lite Mode disabled"
                        }
                    }
                    TvFocusButton("Clear Image Cache") {
                        scope.launch {
                            val loader = Coil.imageLoader(context)
                            loader.memoryCache?.clear()
                            @Suppress("OPT_IN_USAGE")
                            loader.diskCache?.clear()
                            feedback = "TV image cache cleared"
                        }
                    }
                    TvFocusButton(if (lanHostUrl != null) "Stop Phone Sync" else "Host Phone Sync") {
                        if (lanHostUrl != null) {
                            lanSync.stopServer()
                            lanHostUrl = null
                            feedback = "LAN Phone sync stopped"
                        } else {
                            lanHostUrl = lanSync.startServer(
                                deviceName = "AndroidTV",
                                onExportBundle = { kotlinx.coroutines.runBlocking { repository.exportSyncBundle() } },
                                onImportBundle = { raw -> kotlinx.coroutines.runBlocking { repository.importSyncBundle(raw).getOrElse { it.message ?: "Import failed" } } },
                            )
                            feedback = lanHostUrl?.let { "Hosting Phone Sync on $it" } ?: "Connect TV to Wi-Fi first"
                        }
                    }
                    TvFocusButton("Diagnostics") {
                        scope.launch {
                            diagSummary = repository.getDiagnosticsSummary()
                            showDiag = true
                        }
                    }
                }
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

        // Language Priority Row
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Language Priority", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    LanguagePreference.entries.forEach { pref ->
                        TvFocusButton(
                            label = pref.displayName,
                            isPrimary = settings.languagePreference == pref,
                        ) {
                            scope.launch {
                                repository.setLanguagePreference(pref)
                                feedback = "Language priority: ${pref.displayName}"
                            }
                        }
                    }
                }
            }
        }

        // Playlist Switcher & Management
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Active Playlist", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvFocusButton(
                        label = "All Playlists",
                        isPrimary = settings.activePlaylistId == null,
                    ) {
                        scope.launch {
                            repository.setActivePlaylist(null)
                            feedback = "Showing All Playlists"
                        }
                    }
                    snapshot.playlists.forEach { pl ->
                        TvFocusButton(
                            label = "${pl.name} (${pl.movieCount}M • ${pl.seriesCount}S)",
                            isPrimary = settings.activePlaylistId == pl.id,
                        ) {
                            scope.launch {
                                repository.setActivePlaylist(pl.id)
                                feedback = "Switched to ${pl.name}"
                            }
                        }
                    }
                }
                snapshot.playlists.forEach { pl ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("${pl.name}: ${pl.movieCount} movies, ${pl.seriesCount} series (${pl.status})", color = palette.textSecondary, fontSize = 13.sp)
                        TvFocusButton("Refresh") {
                            scope.launch {
                                val res = repository.refreshPlaylist(pl.id)
                                feedback = res.fold(
                                    onSuccess = { "Refreshed ${pl.name}" },
                                    onFailure = { it.message ?: "Refresh failed" },
                                )
                            }
                        }
                        TvFocusButton(if (pl.isDemo) "Remove Demo" else "Remove") {
                            scope.launch {
                                repository.removePlaylist(pl.id)
                                feedback = if (pl.isDemo) "Demo catalog removed" else "Removed ${pl.name}"
                            }
                        }
                    }
                }
                if (snapshot.playlists.none { it.isDemo }) {
                    TvFocusButton("Restore Demo Catalog") {
                        scope.launch {
                            repository.restoreDemoCatalog()
                            feedback = "Demo catalog restored"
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
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Xtream Codes IPTV Login (VOD Only)", color = palette.textPrimary, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        TvFocusButton("Scan QR with Phone", icon = Icons.Rounded.QrCode2, isPrimary = true) {
                            showQrModal = true
                        }
                    }
                    Text("Tip: Tap \"Scan QR with Phone\" to enter your login on your phone browser instead of typing with the remote.", color = palette.textSecondary, fontSize = 12.sp)
                    OutlinedTextField(value = playlistName, onValueChange = { playlistName = it }, label = { Text("Playlist Name (optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it }, label = { Text("Server URL (http://host:port)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = username, onValueChange = { username = it }, label = { Text("Username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    OutlinedTextField(value = password, onValueChange = { password = it }, label = { Text("Password") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvFocusButton("Login & Sync VOD", isPrimary = true) {
                            scope.launch {
                                val label = playlistName.trim().ifBlank { "My IPTV" }
                                val res = repository.addOrSyncPlaylist(label, serverUrl, username, password)
                                feedback = res.fold(
                                    onSuccess = { "Synced ${it.movieCount} movies & ${it.seriesCount} series from ${it.name}" },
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
    }

    if (showDiag) {
        AlertDialog(
            onDismissRequest = { showDiag = false },
            containerColor = palette.surface,
            title = { Text("TV Diagnostics", color = palette.textPrimary, fontWeight = FontWeight.Black) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    diagSummary.forEach { (k, v) ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(k, color = palette.textSecondary, fontSize = 13.sp)
                            Text(v, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text("Recent Events: ${CineoLogger.entries().size}", color = palette.accent, fontSize = 12.sp)
                }
            },
            confirmButton = {
                TvFocusButton("Rebuild Index", isPrimary = true) {
                    scope.launch {
                        repository.rebuildSearchIndex()
                        showDiag = false
                        feedback = "FTS4 search index rebuilt"
                    }
                }
            },
            dismissButton = {
                TvFocusButton("Close") { showDiag = false }
            },
        )
    }

    if (showQrModal) {
        QrPlaylistSetupDialog(
            onDismiss = { showQrModal = false },
            onReceived = { creds ->
                showQrModal = false
                playlistName = creds.name
                serverUrl = creds.serverUrl
                username = creds.username
                password = creds.password
                feedback = "Received ${creds.name} from phone — syncing VOD..."
                scope.launch {
                    if (creds.tmdbApiKey.isNotBlank() || creds.openSubtitlesApiKey.isNotBlank() || creds.languagePref.isNotBlank()) {
                        repository.updateSettings { cur ->
                            cur.copy(
                                tmdbApiKey = creds.tmdbApiKey.ifBlank { cur.tmdbApiKey },
                                openSubtitlesApiKey = creds.openSubtitlesApiKey.ifBlank { cur.openSubtitlesApiKey },
                                languagePreference = LanguagePreference.entries.firstOrNull { it.name == creds.languagePref } ?: cur.languagePreference,
                            )
                        }
                    }
                    val res = repository.addOrSyncPlaylist(creds.name, creds.serverUrl, creds.username, creds.password)
                    feedback = res.fold(
                        onSuccess = { "Synced ${it.movieCount} movies & ${it.seriesCount} series from ${it.name}" },
                        onFailure = { it.message ?: "Login failed" },
                    )
                }
            },
        )
    }
}

@Composable
private fun QrPlaylistSetupDialog(
    onDismiss: () -> Unit,
    onReceived: (com.cineo.tv.qr.ReceivedPlaylistCredentials) -> Unit,
) {
    val palette = LocalTvPalette.current
    val scope = rememberCoroutineScope()
    var setupUrl by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val server = remember {
        QrPlaylistServer { creds ->
            scope.launch { onReceived(creds) }
        }
    }

    DisposableEffect(Unit) {
        val url = server.start()
        if (url != null) {
            setupUrl = url
            qrBitmap = QrCodeBitmap.generate(url, sizePx = 420)
        } else {
            errorMsg = "Could not detect TV Wi-Fi/Ethernet IP address. Connect to your home network and try again."
        }
        onDispose { server.stop() }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = {
            Text("Scan QR Code with Your Phone", color = palette.textPrimary, fontWeight = FontWeight.Black, fontSize = 20.sp)
        },
        text = {
            Row(
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val bmp = qrBitmap
                if (bmp != null) {
                    Surface(color = Color.White, shape = RoundedCornerShape(14.dp)) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Playlist setup QR code",
                            modifier = Modifier.size(200.dp).padding(8.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    errorMsg?.let { Text(it, color = Color(0xFFEF4444), fontSize = 13.sp) }
                    Text("1. Make sure your phone is on the same Wi-Fi as this TV.", color = palette.textPrimary, fontSize = 13.sp)
                    Text("2. Point your phone camera at the QR code.", color = palette.textPrimary, fontSize = 13.sp)
                    Text("3. Enter your Xtream login and tap Send to TV.", color = palette.textPrimary, fontSize = 13.sp)
                    setupUrl?.let { url ->
                        Spacer(Modifier.height(4.dp))
                        Text("Or open in phone browser:", color = palette.textSecondary, fontSize = 11.sp)
                        Text(url, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        },
        confirmButton = {
            TvFocusButton("Close", onClick = onDismiss)
        },
    )
}
