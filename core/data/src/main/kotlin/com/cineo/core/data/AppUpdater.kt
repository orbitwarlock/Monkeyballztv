package com.cineo.core.data

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val versionCode: Long? = null,
    val releaseNotes: String,
    val downloadUrl: String,
    val assetName: String,
    val sizeBytes: Long,
    val publishedAt: String,
    val sha256: String? = null,
    val releasePageUrl: String = "https://github.com/${AppUpdater.GITHUB_OWNER}/${AppUpdater.GITHUB_REPO}/releases/latest",
)

sealed interface ApkVerificationResult {
    data class Valid(
        val versionName: String,
        val versionCode: Long,
        val signatureSha256Short: String?,
    ) : ApkVerificationResult

    data class SignatureMismatch(
        val installedSigShort: String,
        val apkSigShort: String,
    ) : ApkVerificationResult

    data class Invalid(val reason: String) : ApkVerificationResult
}

/**
 * Checks GitHub Releases for `orbitwarlock/Monkeyballztv` with ETag caching and a
 * redirect-based fallback (avoids the 60 req/hr GitHub API limit), downloads atomically
 * via `.part` temp files, verifies byte size + SHA-256 + signing certificate fingerprint,
 * and safely launches Android's package installer.
 */
object AppUpdater {
    const val GITHUB_OWNER = "orbitwarlock"
    const val GITHUB_REPO = "Monkeyballztv"
    private const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    private const val LATEST_RELEASE_WEB_URL = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"
    private const val PREFS_NAME = "cineo_updater"
    private const val KEY_ETAG = "latest_etag"
    private const val KEY_CACHED_JSON = "latest_json"
    private const val KEY_CHECKED_AT = "latest_checked_at"
    private const val KEY_LAST_STATUS = "last_status"
    private const val SILENT_CACHE_TTL_MS = 2L * 60L * 60L * 1000L // 2 hours

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient = httpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    fun getCurrentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().ifBlank { "1.0.0" }
    }.getOrDefault("1.0.0")

    fun getCurrentVersionCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        packageVersionCode(info)
    }.getOrDefault(1L)

    fun getInstalledSignatureSha256(context: Context): String? = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val info = context.packageManager.getPackageInfo(context.packageName, flags)
        extractSignatureSha256(info)
    }.getOrNull()

    fun getLastCheckStatus(context: Context): String =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).getString(KEY_LAST_STATUS, "").orEmpty()

    suspend fun checkForUpdate(
        context: Context,
        isTv: Boolean,
        forceRefresh: Boolean = false,
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        runCatching {
            val currentVersion = getCurrentVersionName(context)
            val currentCode = getCurrentVersionCode(context)
            val now = System.currentTimeMillis()
            val cachedJson = prefs.getString(KEY_CACHED_JSON, null)
            val checkedAt = prefs.getLong(KEY_CHECKED_AT, 0L)

            // Reuse recent response on silent launch checks to preserve rate limit.
            if (!forceRefresh && !cachedJson.isNullOrBlank() && (now - checkedAt) in 0..SILENT_CACHE_TTL_MS) {
                val parsed = parseReleaseJson(cachedJson, isTv, currentVersion, currentCode, fetchChecksums = false)
                prefs.edit().putString(KEY_LAST_STATUS, if (parsed != null) "Update v${parsed.versionName} cached" else "Up to date (cached)").apply()
                return@runCatching parsed
            }

            val savedEtag = if (forceRefresh) null else prefs.getString(KEY_ETAG, null)
            val reqBuilder = Request.Builder()
                .url(LATEST_RELEASE_API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MonkeyballzTV-Updater/$currentVersion")
            if (!savedEtag.isNullOrBlank()) {
                reqBuilder.header("If-None-Match", savedEtag)
            }

            try {
                httpClient.newCall(reqBuilder.build()).execute().use { response ->
                    when {
                        response.code == 404 -> {
                            prefs.edit().putLong(KEY_CHECKED_AT, now).putString(KEY_LAST_STATUS, "No GitHub releases published yet").apply()
                            return@runCatching null
                        }
                        response.code == 304 && !cachedJson.isNullOrBlank() -> {
                            prefs.edit().putLong(KEY_CHECKED_AT, now).putString(KEY_LAST_STATUS, "HTTP 304 (Not Modified)").apply()
                            return@runCatching parseReleaseJson(cachedJson, isTv, currentVersion, currentCode, fetchChecksums = true)
                        }
                        response.code == 403 || response.code == 429 -> {
                            val fallback = checkViaRedirectFallback(isTv, currentVersion, currentCode)
                            prefs.edit()
                                .putLong(KEY_CHECKED_AT, now)
                                .putString(KEY_LAST_STATUS, "API HTTP ${response.code} → redirect fallback (${fallback?.tagName ?: "up to date"})")
                                .apply()
                            return@runCatching fallback
                        }
                        !response.isSuccessful -> {
                            throw IOException("GitHub update check failed (HTTP ${response.code})")
                        }
                    }
                    val body = response.body?.string().orEmpty()
                    val etag = response.header("ETag")
                    val info = parseReleaseJson(body, isTv, currentVersion, currentCode, fetchChecksums = true)
                    prefs.edit()
                        .putString(KEY_CACHED_JSON, body)
                        .putLong(KEY_CHECKED_AT, now)
                        .apply {
                            if (!etag.isNullOrBlank()) putString(KEY_ETAG, etag)
                            putString(KEY_LAST_STATUS, if (info != null) "HTTP 200 • Found ${info.tagName}" else "HTTP 200 • Up to date")
                        }
                        .apply()
                    info
                }
            } catch (e: IOException) {
                // Attempt zero-quota web redirect fallback before bubbling the error.
                val fallback = runCatching { checkViaRedirectFallback(isTv, currentVersion, currentCode) }.getOrNull()
                if (fallback != null) {
                    prefs.edit().putLong(KEY_CHECKED_AT, now).putString(KEY_LAST_STATUS, "Redirect fallback • Found ${fallback.tagName}").apply()
                    fallback
                } else {
                    prefs.edit().putString(KEY_LAST_STATUS, e.message ?: "Network error").apply()
                    throw e
                }
            }
        }
    }

    private fun parseReleaseJson(
        body: String,
        isTv: Boolean,
        currentVersion: String,
        currentCode: Long,
        fetchChecksums: Boolean,
    ): AppUpdateInfo? {
        val root = json.parseToJsonElement(body).jsonObject
        val tag = root["tag_name"]?.asStringOrNull() ?: return null
        val remoteVersion = tag.trimStart('v', 'V')
        val inferredCode = remoteVersion.split(Regex("[^0-9]+")).lastOrNull()?.toLongOrNull()
        val isNewer = isNewerVersion(remoteVersion, currentVersion) ||
            (remoteVersion == currentVersion && inferredCode != null && inferredCode > currentCode && currentCode > 1L)
        if (!isNewer) return null

        val assets = root["assets"] as? JsonArray ?: JsonArray(emptyList())
        val keyword = if (isTv) "tv" else "mobile"
        val apkAsset = assets
            .mapNotNull { it as? JsonObject }
            .firstOrNull { obj ->
                val name = obj["name"]?.asStringOrNull().orEmpty().lowercase()
                name.endsWith(".apk") && keyword in name
            }
            ?: assets.mapNotNull { it as? JsonObject }
                .firstOrNull { obj -> obj["name"]?.asStringOrNull().orEmpty().lowercase().endsWith(".apk") }
            ?: return null

        val url = apkAsset["browser_download_url"]?.asStringOrNull() ?: return null
        val name = apkAsset["name"]?.asStringOrNull() ?: "monkeyballztv-update.apk"
        val size = apkAsset["size"]?.asLongOrNull() ?: 0L
        val releasePageUrl = root["html_url"]?.asStringOrNull()
            ?: "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/tag/$tag"

        val shaUrl = if (fetchChecksums) {
            assets.mapNotNull { it as? JsonObject }
                .firstOrNull { it["name"]?.asStringOrNull().equals("SHA256SUMS.txt", ignoreCase = true) }
                ?.get("browser_download_url")?.asStringOrNull()
        } else null
        val expectedSha = shaUrl?.let { fetchExpectedSha256(it, name) }

        return AppUpdateInfo(
            tagName = tag,
            versionName = remoteVersion,
            versionCode = inferredCode,
            releaseNotes = root["body"]?.asStringOrNull().orEmpty().ifBlank { "New Monkeyballz TV build available." },
            downloadUrl = url,
            assetName = name,
            sizeBytes = size,
            publishedAt = root["published_at"]?.asStringOrNull().orEmpty().take(10),
            sha256 = expectedSha,
            releasePageUrl = releasePageUrl,
        )
    }

    private fun checkViaRedirectFallback(
        isTv: Boolean,
        currentVersion: String,
        currentCode: Long,
    ): AppUpdateInfo? {
        val req = Request.Builder()
            .url(LATEST_RELEASE_WEB_URL)
            .header("User-Agent", "MonkeyballzTV-Updater/$currentVersion")
            .head()
            .build()
        val location = noRedirectClient.newCall(req).execute().use { resp ->
            resp.header("Location")
        } ?: return null
        val tag = location.substringAfterLast("/tag/", missingDelimiterValue = "").trim().ifBlank { return null }
        val remoteVersion = tag.trimStart('v', 'V')
        val inferredCode = remoteVersion.split(Regex("[^0-9]+")).lastOrNull()?.toLongOrNull()
        val isNewer = isNewerVersion(remoteVersion, currentVersion) ||
            (remoteVersion == currentVersion && inferredCode != null && inferredCode > currentCode && currentCode > 1L)
        if (!isNewer) return null
        val flavor = if (isTv) "tv" else "mobile"
        val assetName = "monkeyballztv-$flavor-$tag.apk"
        val downloadUrl = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$tag/$assetName"
        val shaUrl = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/download/$tag/SHA256SUMS.txt"
        return AppUpdateInfo(
            tagName = tag,
            versionName = remoteVersion,
            versionCode = inferredCode,
            releaseNotes = "Latest release $tag (fetched via fallback link).",
            downloadUrl = downloadUrl,
            assetName = assetName,
            sizeBytes = 0L,
            publishedAt = "",
            sha256 = fetchExpectedSha256(shaUrl, assetName),
            releasePageUrl = "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/tag/$tag",
        )
    }

    private fun fetchExpectedSha256(shaSumsUrl: String, assetName: String): String? = runCatching {
        val req = Request.Builder().url(shaSumsUrl).header("User-Agent", "MonkeyballzTV-Updater/1.0").build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return@runCatching null
            resp.body?.string()?.lineSequence()
                ?.firstOrNull { line -> line.contains(assetName, ignoreCase = true) }
                ?.trim()
                ?.split(Regex("\\s+"))
                ?.firstOrNull()
                ?.lowercase()
                ?.takeIf { it.length == 64 }
        }
    }.getOrNull()

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            val requiredBytes = maxOf(update.sizeBytes * 2L, 16L * 1024L * 1024L)
            if (updatesDir.usableSpace in 1 until requiredBytes) {
                throw IOException("Not enough storage space to download update (${updatesDir.usableSpace / (1024 * 1024)} MB free)")
            }
            val partFile = File(updatesDir, "${update.assetName}.part")
            val finalFile = File(updatesDir, update.assetName)
            if (partFile.exists()) partFile.delete()

            val request = Request.Builder()
                .url(update.downloadUrl)
                .header("User-Agent", "MonkeyballzTV-Updater/1.0")
                .build()

            var downloaded = 0L
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: throw IOException("Empty download response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.sizeBytes
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (totalBytes > 0L) {
                                val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                                if (pct != lastPct) {
                                    lastPct = pct
                                    onProgress(pct)
                                }
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (downloaded <= 1024L) {
                partFile.delete()
                throw IOException("Downloaded file is too small or empty")
            }
            if (update.sizeBytes > 0L && downloaded != update.sizeBytes) {
                partFile.delete()
                throw IOException("Download incomplete ($downloaded / ${update.sizeBytes} bytes). Please retry.")
            }
            val expectedSha = update.sha256
            if (!expectedSha.isNullOrBlank()) {
                val actualSha = fileSha256(partFile)
                if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                    partFile.delete()
                    throw IOException("Downloaded APK checksum mismatch. Please retry.")
                }
            }

            when (val check = verifyDownloadedApk(context, partFile)) {
                is ApkVerificationResult.Invalid -> {
                    partFile.delete()
                    throw IOException("Invalid update package: ${check.reason}")
                }
                is ApkVerificationResult.SignatureMismatch,
                is ApkVerificationResult.Valid,
                -> Unit
            }

            // Atomically replace old APKs only after download + verification succeed
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }
            updatesDir.listFiles()?.forEach { file ->
                if (file.absolutePath != finalFile.absolutePath) file.delete()
            }
            onProgress(100)
            finalFile
        }
    }

    fun verifyDownloadedApk(context: Context, apkFile: File): ApkVerificationResult {
        if (!apkFile.exists() || apkFile.length() <= 1024L) {
            return ApkVerificationResult.Invalid("APK file missing or empty")
        }
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            @Suppress("DEPRECATION")
            PackageManager.GET_SIGNATURES
        }
        val archiveInfo = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageArchiveInfo(
                    apkFile.absolutePath,
                    PackageManager.PackageInfoFlags.of(flags.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageArchiveInfo(apkFile.absolutePath, flags)
            }
        }.getOrNull() ?: return ApkVerificationResult.Invalid("Corrupted or unreadable APK")

        if (archiveInfo.packageName != context.packageName) {
            return ApkVerificationResult.Invalid("Package mismatch (${archiveInfo.packageName})")
        }
        val apkSig = extractSignatureSha256(archiveInfo)
        val installedSig = getInstalledSignatureSha256(context)
        if (!installedSig.isNullOrBlank() && !apkSig.isNullOrBlank() && !installedSig.equals(apkSig, ignoreCase = true)) {
            return ApkVerificationResult.SignatureMismatch(
                installedSigShort = installedSig.take(11),
                apkSigShort = apkSig.take(11),
            )
        }
        return ApkVerificationResult.Valid(
            versionName = archiveInfo.versionName.orEmpty(),
            versionCode = packageVersionCode(archiveInfo),
            signatureSha256Short = apkSig?.take(11),
        )
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            runCatching { context.packageManager.canRequestPackageInstalls() }.getOrDefault(false)
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context): Result<Unit> = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File): Result<Unit> = runCatching {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        if (intent.resolveActivity(context.packageManager) == null) {
            throw IOException("No package installer available on this device. Use Open Release Page instead.")
        }
        context.startActivity(intent)
    }

    fun openReleasePage(context: Context, url: String): Result<Unit> = runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    fun copyToClipboard(context: Context, label: String, text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val rParts = remote.trimStart('v', 'V').split(Regex("[^0-9]+")).filter { it.isNotBlank() }.mapNotNull { it.toIntOrNull() }
        val cParts = current.trimStart('v', 'V').split(Regex("[^0-9]+")).filter { it.isNotBlank() }.mapNotNull { it.toIntOrNull() }
        val maxLen = maxOf(rParts.size, cParts.size)
        for (i in 0 until maxLen) {
            val r = rParts.getOrElse(i) { 0 }
            val c = cParts.getOrElse(i) { 0 }
            if (r != c) return r > c
        }
        return false
    }

    private fun packageVersionCode(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode
        else @Suppress("DEPRECATION") info.versionCode.toLong()

    private fun extractSignatureSha256(info: PackageInfo): String? {
        val bytes = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.apkContentsSigners?.firstOrNull()?.toByteArray()
                ?: info.signingInfo?.signingCertificateHistory?.firstOrNull()?.toByteArray()
        } else {
            @Suppress("DEPRECATION")
            info.signatures?.firstOrNull()?.toByteArray()
        } ?: return null
        return sha256Hex(bytes)
    }

    private fun fileSha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read == -1) break
                md.update(buf, 0, read)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
