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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.Coil
import com.cineo.core.data.ApkVerificationResult
import com.cineo.core.data.AppUpdateInfo
import com.cineo.core.data.AppUpdater
import com.cineo.core.data.CineoLogger
import com.cineo.core.data.CineoRepository
import com.cineo.core.data.CineoSnapshot
import com.cineo.core.data.DiscoveredLanDevice
import com.cineo.core.data.LanSyncManager
import java.io.File
import com.cineo.core.model.AppSettings
import com.cineo.core.model.CineoThemeId
import com.cineo.core.model.LanguagePreference
import com.cineo.core.model.TraktDeviceCode
import com.cineo.mobile.ui.theme.LocalCineoPalette
import com.cineo.mobile.ui.theme.paletteFor
import kotlinx.coroutines.launch

@Composable
fun MobileSettingsScreen(
    repository: CineoRepository,
    snapshot: CineoSnapshot,
    settings: AppSettings,
    initialUpdate: AppUpdateInfo? = null,
    onBack: () -> Unit,
) {
    val palette = LocalCineoPalette.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val currentVersion = remember(context) { AppUpdater.getCurrentVersionName(context) }
    val currentVersionCode = remember(context) { AppUpdater.getCurrentVersionCode(context) }
    val installedSigShort = remember(context) { AppUpdater.getInstalledSignatureSha256(context)?.take(11) ?: "unknown" }

    var showAddPlaylist by remember { mutableStateOf(false) }
    var showExportJson by remember { mutableStateOf<String?>(null) }
    var showImportJson by remember { mutableStateOf(false) }
    var traktDeviceCode by remember { mutableStateOf<TraktDeviceCode?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var availableUpdate by remember(initialUpdate) { mutableStateOf(initialUpdate) }
    var pendingPermissionInstall by remember { mutableStateOf(false) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var signatureMismatchMsg by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(AppUpdater.getLastCheckStatus(context).takeIf { it.isNotBlank() }) }
    var downloadPercent by remember { mutableStateOf<Int?>(null) }

    fun installVerifiedApk(apk: File, update: AppUpdateInfo) {
        when (val verify = AppUpdater.verifyDownloadedApk(context, apk)) {
            is ApkVerificationResult.Valid -> {
                signatureMismatchMsg = null
                updateStatus = "Opening installer for v${update.versionName}..."
                AppUpdater.launchInstaller(context, apk).onFailure { err ->
                    updateStatus = err.message ?: "Could not open package installer"
                }
            }
            is ApkVerificationResult.SignatureMismatch -> {
                signatureMismatchMsg =
                    "Signature mismatch (installed: ${verify.installedSigShort}… vs update: ${verify.apkSigShort}…). " +
                    "Uninstall your old build ONCE, then install v${update.versionName} from the release page. All future updates will install in-place."
                updateStatus = "Uninstall once required to switch to the persistent signing key."
            }
            is ApkVerificationResult.Invalid -> {
                updateStatus = "Invalid APK: ${verify.reason}"
            }
        }
    }

    // Auto-resume install after the user enables "Install unknown apps" and returns.
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && pendingPermissionInstall && AppUpdater.canInstallPackages(context)) {
                pendingPermissionInstall = false
                val upd = availableUpdate ?: return@LifecycleEventObserver
                val existing = downloadedApk
                if (existing != null && existing.exists()) {
                    installVerifiedApk(existing, upd)
                } else {
                    scope.launch {
                        downloadPercent = 0
                        val res = AppUpdater.downloadUpdateApk(context, upd) { p -> downloadPercent = p }
                        downloadPercent = null
                        res.onSuccess { apk ->
                            downloadedApk = apk
                            installVerifiedApk(apk, upd)
                        }.onFailure { err -> updateStatus = err.message ?: "Download failed" }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var tmdbKey by remember(settings.tmdbApiKey) { mutableStateOf(settings.tmdbApiKey) }
    var omdbKey by remember(settings.omdbApiKey) { mutableStateOf(settings.omdbApiKey) }
    var openSubKey by remember(settings.openSubtitlesApiKey) { mutableStateOf(settings.openSubtitlesApiKey) }
    var traktId by remember(settings.traktClientId) { mutableStateOf(settings.traktClientId) }
    var traktSecret by remember(settings.traktClientSecret) { mutableStateOf(settings.traktClientSecret) }
    var pinDraft by remember(settings.pinCode) { mutableStateOf(settings.pinCode) }
    var newProfileName by remember { mutableStateOf("") }
    var showCategoriesDialog by remember { mutableStateOf(false) }
    var showDiagnosticsDialog by remember { mutableStateOf(false) }
    var diagSummary by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var lanHostUrl by remember { mutableStateOf<String?>(null) }
    var discoveredPeers by remember { mutableStateOf<List<DiscoveredLanDevice>>(emptyList()) }
    val lanSync = remember(context) { LanSyncManager(context.applicationContext) }
    DisposableEffect(lanSync) {
        onDispose {
            lanSync.stopDiscovery()
            lanSync.stopServer()
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.background),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = palette.textPrimary)
                }
                Text("Settings, Metadata & Sync", color = palette.textPrimary, fontSize = 20.sp, fontWeight = FontWeight.Black)
            }
            if (snapshot.isSyncing) {
                Surface(
                    color = palette.accent.copy(alpha = 0.14f),
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(
                                color = palette.accent,
                                strokeWidth = 2.5.dp,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = snapshot.syncStage ?: "Syncing playlist...",
                                color = palette.textPrimary,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        LinearProgressIndicator(
                            color = palette.accent,
                            trackColor = palette.surfaceElevated,
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                        )
                        if (snapshot.syncCount > 0) {
                            Text(
                                text = "${snapshot.syncCount} titles saved to device so far",
                                color = palette.textSecondary,
                                fontSize = 11.sp,
                            )
                        }
                    }
                }
            } else {
                val errorText = snapshot.syncError
                val statusBanner = feedback ?: snapshot.statusMessage
                if (!statusBanner.isNullOrBlank()) {
                    val isError = errorText != null && statusBanner == errorText ||
                        statusBanner.contains("failed", ignoreCase = true) ||
                        statusBanner.contains("error", ignoreCase = true) ||
                        statusBanner.contains("OOM", ignoreCase = true) ||
                        statusBanner.contains("HTTP ", ignoreCase = true)
                    val tint = if (isError) Color(0xFFEF4444) else palette.accent
                    Surface(
                        color = tint.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(0.8.dp, tint.copy(alpha = 0.45f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = statusBanner,
                            color = tint,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }
            }
        }

        // App Updates (GitHub Releases)
        item {
            SettingsCard("App Updates", Icons.Rounded.SystemUpdate) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Installed: v$currentVersion (build $currentVersionCode) • Key: $installedSigShort…",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                    )
                    updateStatus?.let { msg ->
                        Text(msg, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    signatureMismatchMsg?.let { warn ->
                        Surface(
                            color = Color(0xFFEF4444).copy(alpha = 0.14f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, Color(0xFFEF4444).copy(alpha = 0.55f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(warn, color = Color(0xFFFCA5A5), fontSize = 11.sp, modifier = Modifier.padding(10.dp))
                        }
                    }
                    val update = availableUpdate
                    if (update != null) {
                        Surface(
                            color = palette.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(1.dp, palette.accent.copy(alpha = 0.5f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text("New version available: v${update.versionName}", color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                Text(update.releaseNotes.take(240), color = palette.textSecondary, fontSize = 11.sp)
                                val pct = downloadPercent
                                if (pct != null) {
                                    LinearProgressIndicator(
                                        progress = { pct / 100f },
                                        color = palette.accent,
                                        trackColor = palette.background,
                                        modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(50)),
                                    )
                                    Text("Downloading & verifying update... $pct%", color = palette.accent, fontSize = 11.sp)
                                } else {
                                    Button(
                                        onClick = {
                                            if (!AppUpdater.canInstallPackages(context)) {
                                                pendingPermissionInstall = true
                                                updateStatus = "Enable 'Install unknown apps' — install will resume automatically."
                                                AppUpdater.openInstallPermissionSettings(context).onFailure {
                                                    pendingPermissionInstall = false
                                                    updateStatus = "Could not open install permission settings."
                                                }
                                                return@Button
                                            }
                                            scope.launch {
                                                downloadPercent = 0
                                                val res = AppUpdater.downloadUpdateApk(context, update) { p -> downloadPercent = p }
                                                downloadPercent = null
                                                res.onSuccess { apk ->
                                                    downloadedApk = apk
                                                    installVerifiedApk(apk, update)
                                                }.onFailure { err ->
                                                    updateStatus = err.message ?: "Download failed"
                                                }
                                            }
                                        },
                                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                                        modifier = Modifier.fillMaxWidth(),
                                    ) { Text("Download & Install v${update.versionName}") }
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    TextButton(
                                        onClick = {
                                            AppUpdater.openReleasePage(context, update.releasePageUrl).onFailure {
                                                updateStatus = "No browser available to open release page."
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) { Text("Open Release Page", fontSize = 11.sp) }
                                    TextButton(
                                        onClick = {
                                            AppUpdater.copyToClipboard(context, "Monkeyballz TV APK", update.downloadUrl)
                                            updateStatus = "Download link copied!"
                                        },
                                        modifier = Modifier.weight(1f),
                                    ) { Text("Copy APK Link", fontSize = 11.sp) }
                                }
                            }
                        }
                    }
                    Button(
                        onClick = {
                            checkingUpdate = true
                            signatureMismatchMsg = null
                            updateStatus = "Checking GitHub Releases..."
                            scope.launch {
                                val res = AppUpdater.checkForUpdate(context, isTv = false, forceRefresh = true)
                                checkingUpdate = false
                                res.onSuccess { found ->
                                    availableUpdate = found
                                    updateStatus = if (found != null) "Update v${found.versionName} is ready!" else "You're on the latest version (v$currentVersion)"
                                }.onFailure { err ->
                                    updateStatus = err.message ?: "Update check failed"
                                }
                            }
                        },
                        enabled = !checkingUpdate && downloadPercent == null,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (checkingUpdate) "Checking..." else "Check for Updates", color = palette.textPrimary)
                    }
                }
            }
        }

        // Performance / Lite Mode & Playback
        item {
            SettingsCard("Performance, Playback & Diagnostics", Icons.Rounded.AutoAwesome) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow(
                        title = "Auto-Play Next Episode",
                        subtitle = "Shows a cancelable 10s countdown near the end of an episode",
                        checked = settings.autoPlayNextEpisode,
                        onCheckedChange = { checked -> scope.launch { repository.updateSettings { it.copy(autoPlayNextEpisode = checked) } } },
                    )
                    ToggleRow(
                        title = "Lite / Low-RAM Mode",
                        subtitle = "Disables hero carousel & extra layers for faster scrolling on older devices",
                        checked = settings.liteMode,
                        onCheckedChange = { checked -> scope.launch { repository.setLiteMode(checked) } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val loader = Coil.imageLoader(context)
                                    loader.memoryCache?.clear()
                                    @Suppress("OPT_IN_USAGE")
                                    loader.diskCache?.clear()
                                    feedback = "Image cache cleared"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                            modifier = Modifier.weight(1f),
                        ) { Text("Clear Cache", color = palette.textPrimary, fontSize = 12.sp) }
                        Button(
                            onClick = {
                                scope.launch {
                                    diagSummary = repository.getDiagnosticsSummary()
                                    showDiagnosticsDialog = true
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                            modifier = Modifier.weight(1f),
                        ) { Text("Diagnostics", color = palette.textPrimary, fontSize = 12.sp) }
                    }
                    Button(
                        onClick = { showCategoriesDialog = true },
                        colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Hide / Filter Categories (${settings.hiddenCategoryNames.size} hidden)", color = palette.textPrimary, fontSize = 12.sp) }
                }
            }
        }

        // Profiles, Kids Mode & PIN Lock
        item {
            SettingsCard("Profiles & Kids / PIN Lock", Icons.Rounded.Palette) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        settings.profiles.forEach { prof ->
                            val active = prof.id == settings.activeProfileId
                            Surface(
                                color = if (active) palette.accent else palette.surfaceElevated,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.clickable { scope.launch { repository.switchProfile(prof.id) } },
                            ) {
                                Text(
                                    text = if (prof.isKids) "${prof.name} (Kids)" else prof.name,
                                    color = if (active) Color.White else palette.textPrimary,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                                )
                            }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = newProfileName,
                            onValueChange = { newProfileName = it },
                            label = { Text("New Profile Name") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            scope.launch {
                                repository.addProfile(newProfileName.ifBlank { "Kids" }, isKids = newProfileName.contains("kid", ignoreCase = true))
                                newProfileName = ""
                            }
                        }) { Text("Add") }
                    }
                    ToggleRow(
                        title = "Hide Adult / 18+ Categories",
                        subtitle = "Automatically filters XXX/adult/18+ categories on Home, Browse & Search",
                        checked = settings.hideAdultCategories,
                        onCheckedChange = { checked -> scope.launch { repository.updateSettings { it.copy(hideAdultCategories = checked) } } },
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(
                            value = pinDraft,
                            onValueChange = { if (it.length <= 4) pinDraft = it.filter(Char::isDigit) },
                            label = { Text("Optional 4-digit PIN") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                        Button(onClick = {
                            scope.launch {
                                repository.updateSettings { it.copy(pinCode = pinDraft) }
                                feedback = if (pinDraft.isBlank()) "PIN cleared" else "PIN saved"
                            }
                        }) { Text("Save PIN") }
                    }
                }
            }
        }

        // LAN Phone <-> TV Wi-Fi Sync
        item {
            SettingsCard("Phone ↔ TV Wi-Fi Sync (No Cloud)", Icons.Rounded.Sync) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = lanHostUrl?.let { "Hosting LAN sync on $it" } ?: "Sync playlists, watch history, watchlist & API keys directly over home Wi-Fi.",
                        color = palette.textSecondary,
                        fontSize = 11.sp,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                if (lanHostUrl != null) {
                                    lanSync.stopServer()
                                    lanHostUrl = null
                                } else {
                                    lanHostUrl = lanSync.startServer(
                                        deviceName = "Phone",
                                        onExportBundle = { kotlinx.coroutines.runBlocking { repository.exportSyncBundle() } },
                                        onImportBundle = { raw -> kotlinx.coroutines.runBlocking { repository.importSyncBundle(raw).getOrElse { it.message ?: "Import failed" } } },
                                    )
                                    feedback = lanHostUrl?.let { "Hosting on $it" } ?: "Connect to Wi-Fi first"
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text(if (lanHostUrl != null) "Stop Hosting" else "Host Sync", fontSize = 12.sp) }
                        Button(
                            onClick = {
                                discoveredPeers = emptyList()
                                lanSync.discoverPeers { peer ->
                                    if (discoveredPeers.none { it.host == peer.host && it.port == peer.port }) {
                                        discoveredPeers = discoveredPeers + peer
                                    }
                                }
                                feedback = "Searching home Wi-Fi for Monkeyballz TV..."
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accentGlow),
                            modifier = Modifier.weight(1f),
                        ) { Text("Find TV", fontSize = 12.sp) }
                    }
                    discoveredPeers.forEach { peer ->
                        Surface(color = palette.surfaceElevated, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("${peer.name} (${peer.host})", color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    scope.launch {
                                        val bundle = repository.exportSyncBundle()
                                        val res = lanSync.pushBundle(peer.baseUrl, bundle)
                                        feedback = res.getOrElse { it.message ?: "Push failed" }
                                    }
                                }) { Text("Push", fontSize = 11.sp) }
                                TextButton(onClick = {
                                    scope.launch {
                                        val res = lanSync.pullBundle(peer.baseUrl)
                                        feedback = res.fold(
                                            onSuccess = { json -> repository.importSyncBundle(json).getOrElse { it.message ?: "Import error" } },
                                            onFailure = { it.message ?: "Pull failed" },
                                        )
                                    }
                                }) { Text("Pull", fontSize = 11.sp) }
                            }
                        }
                    }
                }
            }
        }

        // Theme Picker
        item {
            SettingsCard("Theme", Icons.Rounded.Palette) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    CineoThemeId.entries.forEach { theme ->
                        val preview = paletteFor(theme)
                        val selected = settings.themeId == theme
                        Surface(
                            color = if (selected) palette.accent.copy(alpha = 0.15f) else palette.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(if (selected) 1.5.dp else 0.5.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { scope.launch { repository.setTheme(theme) } },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(preview.background)
                                        .border(2.dp, preview.accent, CircleShape),
                                )
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(theme.displayName, color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(theme.subtitle, color = palette.textSecondary, fontSize = 11.sp)
                                }
                                if (selected) Text("Active", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Language Priority
        item {
            SettingsCard("Language Priority", Icons.Rounded.AutoAwesome) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    LanguagePreference.entries.forEach { pref ->
                        val selected = settings.languagePreference == pref
                        Surface(
                            color = if (selected) palette.accent.copy(alpha = 0.15f) else palette.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            border = BorderStroke(if (selected) 1.5.dp else 0.5.dp, if (selected) palette.accent else palette.border),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        repository.setLanguagePreference(pref)
                                        feedback = "Language priority: ${pref.displayName}"
                                    }
                                },
                        ) {
                            Row(
                                modifier = Modifier.padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(pref.displayName, color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                                    Text(pref.subtitle, color = palette.textSecondary, fontSize = 11.sp)
                                }
                                if (selected) Text("Active", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }
        }

        // Xtream Codes IPTV Playlists
        item {
            SettingsCard("Xtream Codes Playlists (VOD Only)", Icons.Rounded.Refresh) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    snapshot.playlists.forEach { pl ->
                        Surface(
                            color = palette.surfaceElevated,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Text(pl.name, color = palette.textPrimary, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("${pl.movieCount} Movies • ${pl.seriesCount} Series • ${pl.status}", color = palette.textSecondary, fontSize = 11.sp)
                                }
                                IconButton(onClick = {
                                    scope.launch {
                                        val res = repository.refreshPlaylist(pl.id)
                                        feedback = if (res.isSuccess) "Refreshed ${pl.name}" else res.exceptionOrNull()?.message
                                    }
                                }) {
                                    Icon(Icons.Rounded.Refresh, "Refresh", tint = palette.accent)
                                }
                                IconButton(onClick = { scope.launch { repository.removePlaylist(pl.id) } }) {
                                    Icon(Icons.Rounded.Delete, "Delete", tint = Color(0xFFEF4444))
                                }
                            }
                        }
                    }
                    if (snapshot.playlists.none { it.isDemo }) {
                        TextButton(
                            onClick = {
                                scope.launch {
                                    repository.restoreDemoCatalog()
                                    feedback = "Demo catalog restored"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text("Restore Demo Catalog", color = palette.textSecondary)
                        }
                    }
                    Button(
                        onClick = { showAddPlaylist = true },
                        enabled = !snapshot.isSyncing,
                        colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (snapshot.isSyncing) {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(snapshot.syncStage ?: "Syncing...")
                        } else {
                            Icon(Icons.Rounded.Add, null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add Xtream Login")
                        }
                    }
                }
            }
        }

        // Free Metadata Sources
        item {
            SettingsCard("Free Metadata Sources", Icons.Rounded.AutoAwesome) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    ToggleRow(
                        title = "TVMaze API (Free, No Key)",
                        subtitle = "HD TV series posters, summaries, ratings & genres",
                        checked = settings.enableTvMazeEnrichment,
                        onCheckedChange = { checked -> scope.launch { repository.updateSettings { it.copy(enableTvMazeEnrichment = checked) } } },
                    )
                    ToggleRow(
                        title = "iTunes Search API (Free, No Key)",
                        subtitle = "Movie artwork, genres, advisory ratings & previews",
                        checked = settings.enableItunesEnrichment,
                        onCheckedChange = { checked -> scope.launch { repository.updateSettings { it.copy(enableItunesEnrichment = checked) } } },
                    )
                    OutlinedTextField(
                        value = tmdbKey,
                        onValueChange = { tmdbKey = it },
                        label = { Text("TMDB API Key (Optional, Free)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = omdbKey,
                        onValueChange = { omdbKey = it },
                        label = { Text("OMDb API Key (Optional, Free)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = openSubKey,
                        onValueChange = { openSubKey = it },
                        label = { Text("OpenSubtitles API Key (Optional SRT)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    repository.updateSettings {
                                        it.copy(
                                            tmdbApiKey = tmdbKey.trim(),
                                            omdbApiKey = omdbKey.trim(),
                                            openSubtitlesApiKey = openSubKey.trim(),
                                        )
                                    }
                                    feedback = "Metadata & subtitle keys saved"
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Save Keys") }
                        Button(
                            onClick = {
                                scope.launch {
                                    val count = repository.enrichVisibleCatalog(12)
                                    feedback = "Enriched $count title(s) from free sources"
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accentGlow),
                            modifier = Modifier.weight(1f),
                        ) { Text("Enrich Now") }
                    }
                }
            }
        }

        // Cross-Device Sync (Trakt.tv + JSON Bundle)
        item {
            SettingsCard("Cross-Device Sync (Phone ↔ TV)", Icons.Rounded.Sync) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = if (settings.traktUsername.isNotBlank()) "Connected to Trakt as ${settings.traktUsername}" else settings.lastSyncMessage,
                        color = palette.textSecondary,
                        fontSize = 12.sp,
                    )
                    OutlinedTextField(
                        value = traktId,
                        onValueChange = { traktId = it },
                        label = { Text("Trakt Client ID (Free App)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = traktSecret,
                        onValueChange = { traktSecret = it },
                        label = { Text("Trakt Client Secret") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = repository.startTraktDeviceAuth(traktId.trim())
                                    res.onSuccess { traktDeviceCode = it }
                                    res.onFailure { feedback = it.message }
                                }
                            },
                            enabled = traktId.isNotBlank(),
                            modifier = Modifier.weight(1f),
                        ) { Text("Connect Trakt") }
                        Button(
                            onClick = {
                                scope.launch {
                                    val res = repository.syncWithTraktNow()
                                    feedback = res.getOrElse { it.message ?: "Sync failed" }
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.accent),
                            modifier = Modifier.weight(1f),
                        ) { Text("Sync Trakt") }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { scope.launch { showExportJson = repository.exportSyncBundle() } },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                            modifier = Modifier.weight(1f),
                        ) { Text("Export Sync JSON", color = palette.textPrimary) }
                        Button(
                            onClick = { showImportJson = true },
                            colors = ButtonDefaults.buttonColors(containerColor = palette.surfaceElevated),
                            modifier = Modifier.weight(1f),
                        ) { Text("Import Sync JSON", color = palette.textPrimary) }
                    }
                }
            }
        }
    }

    if (showCategoriesDialog) {
        val uniqueCats = remember(snapshot.categories) { snapshot.categories.distinctBy { it.cleanName }.sortedBy { it.cleanName } }
        AlertDialog(
            onDismissRequest = { showCategoriesDialog = false },
            containerColor = palette.surface,
            title = { Text("Hide Categories & Sync Filter", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(uniqueCats.size) { idx ->
                        val cat = uniqueCats[idx]
                        val hidden = cat.cleanName in settings.hiddenCategoryNames
                        Surface(
                            color = if (hidden) Color(0xFFEF4444).copy(alpha = 0.14f) else palette.surfaceElevated,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier.fillMaxWidth().clickable {
                                scope.launch {
                                    repository.toggleHiddenCategory(cat.cleanName)
                                    repository.toggleExcludedSyncCategory(cat.id)
                                }
                            },
                        ) {
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(cat.cleanName, color = palette.textPrimary, fontSize = 12.sp, modifier = Modifier.weight(1f))
                                Text(if (hidden) "HIDDEN" else "SHOWN", color = if (hidden) Color(0xFFEF4444) else palette.accent, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showCategoriesDialog = false }) { Text("Done", color = palette.accent) } },
        )
    }

    if (showDiagnosticsDialog) {
        AlertDialog(
            onDismissRequest = { showDiagnosticsDialog = false },
            containerColor = palette.surface,
            title = { Text("Diagnostics & Logs", color = palette.textPrimary, fontWeight = FontWeight.Bold) },
            text = {
                LazyColumn(modifier = Modifier.height(320.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    diagSummary.forEach { (k, v) ->
                        item {
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text(k, color = palette.textSecondary, fontSize = 12.sp)
                                Text(v, color = palette.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                    item {
                        Spacer(Modifier.height(8.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    repository.rebuildSearchIndex()
                                    feedback = "FTS4 search index rebuilt"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Rebuild Search Index") }
                        Spacer(Modifier.height(6.dp))
                        Text("Recent Events", color = palette.accent, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                    }
                    val logs = CineoLogger.entries().takeLast(20).reversed()
                    items(logs.size) { i ->
                        Text(logs[i], color = palette.textSecondary, fontSize = 10.sp)
                    }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    AppUpdater.copyToClipboard(context, "Monkeyballz Diagnostics", CineoLogger.dumpText())
                    feedback = "Diagnostic log copied"
                }) { Text("Copy Log") }
            },
            confirmButton = { TextButton(onClick = { showDiagnosticsDialog = false }) { Text("Close", color = palette.accent) } },
        )
    }

    if (showAddPlaylist) {
        var name by remember { mutableStateOf("") }
        var server by remember { mutableStateOf("") }
        var user by remember { mutableStateOf("") }
        var pass by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAddPlaylist = false },
            title = { Text("Add Xtream Codes Login") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Playlist Name") }, singleLine = true)
                    OutlinedTextField(value = server, onValueChange = { server = it }, label = { Text("Server URL (http://host:port)") }, singleLine = true)
                    OutlinedTextField(value = user, onValueChange = { user = it }, label = { Text("Username") }, singleLine = true)
                    OutlinedTextField(value = pass, onValueChange = { pass = it }, label = { Text("Password") }, singleLine = true)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    showAddPlaylist = false
                    feedback = null
                    scope.launch {
                        val res = repository.addOrSyncPlaylist(name, server, user, pass)
                        feedback = res.fold(
                            onSuccess = { "Synced ${it.movieCount} movies & ${it.seriesCount} series from ${it.name}" },
                            onFailure = { it.message ?: "Login failed" },
                        )
                    }
                }) { Text("Login & Sync") }
            },
            dismissButton = { TextButton(onClick = { showAddPlaylist = false }) { Text("Cancel") } },
        )
    }

    traktDeviceCode?.let { code ->
        AlertDialog(
            onDismissRequest = { traktDeviceCode = null },
            title = { Text("Authorize Trakt.tv") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Visit ${code.verificationUrl} and enter code:")
                    Text(code.userCode, fontSize = 24.sp, fontWeight = FontWeight.Black, color = palette.accent)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch {
                        val res = repository.completeTraktDeviceAuth(traktId.trim(), traktSecret.trim(), code.deviceCode)
                        res.onSuccess { user ->
                            if (user != null) {
                                feedback = "Connected to Trakt as $user"
                                traktDeviceCode = null
                            } else {
                                feedback = "Still waiting for authorization..."
                            }
                        }.onFailure { feedback = it.message }
                    }
                }) { Text("I Authorized It") }
            },
            dismissButton = { TextButton(onClick = { traktDeviceCode = null }) { Text("Close") } },
        )
    }

    showExportJson?.let { jsonText ->
        AlertDialog(
            onDismissRequest = { showExportJson = null },
            title = { Text("Sync Bundle JSON") },
            text = {
                OutlinedTextField(value = jsonText, onValueChange = {}, readOnly = true, maxLines = 8)
            },
            confirmButton = { TextButton(onClick = { showExportJson = null }) { Text("Done") } },
        )
    }

    if (showImportJson) {
        var raw by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showImportJson = false },
            title = { Text("Import Sync Bundle JSON") },
            text = { OutlinedTextField(value = raw, onValueChange = { raw = it }, maxLines = 8, placeholder = { Text("Paste exported JSON...") }) },
            confirmButton = {
                TextButton(onClick = {
                    showImportJson = false
                    scope.launch {
                        val res = repository.importSyncBundle(raw)
                        feedback = res.getOrElse { it.message ?: "Import failed" }
                    }
                }) { Text("Import") }
            },
            dismissButton = { TextButton(onClick = { showImportJson = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun SettingsCard(title: String, icon: androidx.compose.ui.graphics.vector.ImageVector, content: @Composable () -> Unit) {
    val palette = LocalCineoPalette.current
    Surface(
        color = palette.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(0.6.dp, palette.border),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(title, color = palette.textPrimary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
            }
            content()
        }
    }
}

@Composable
private fun ToggleRow(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    val palette = LocalCineoPalette.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = palette.textPrimary, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = palette.textSecondary, fontSize = 11.sp)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
