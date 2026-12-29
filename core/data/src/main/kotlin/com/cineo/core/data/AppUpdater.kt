package com.cineo.core.data

import android.content.Context
import android.content.Intent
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
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class AppUpdateInfo(
    val tagName: String,
    val versionName: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val assetName: String,
    val sizeBytes: Long,
    val publishedAt: String,
)

/**
 * Checks GitHub Releases for `orbitwarlock/Monkeyballztv`, downloads the matching
 * Mobile or Android TV APK with progress reporting, and triggers Android's package installer.
 */
object AppUpdater {
    const val GITHUB_OWNER = "orbitwarlock"
    const val GITHUB_REPO = "Monkeyballztv"
    private const val LATEST_RELEASE_URL = "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    fun getCurrentVersionName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty().ifBlank { "1.0.0" }
    }.getOrDefault("1.0.0")

    suspend fun checkForUpdate(
        context: Context,
        isTv: Boolean,
    ): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        runCatching {
            val currentVersion = getCurrentVersionName(context)
            val request = Request.Builder()
                .url(LATEST_RELEASE_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "MonkeyballzTV-Updater/$currentVersion")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (response.code == 404) return@withContext Result.success(null) // no releases published yet
                if (!response.isSuccessful) {
                    throw IOException("GitHub update check failed (HTTP ${response.code})")
                }
                val body = response.body?.string().orEmpty()
                val root = json.parseToJsonElement(body).jsonObject
                val tag = root["tag_name"]?.asStringOrNull() ?: return@withContext Result.success(null)
                val remoteVersion = tag.trimStart('v', 'V')
                if (!isNewerVersion(remoteVersion, currentVersion)) {
                    return@withContext Result.success(null)
                }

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
                    ?: return@withContext Result.success(null)

                val url = apkAsset["browser_download_url"]?.asStringOrNull()
                    ?: return@withContext Result.success(null)
                val name = apkAsset["name"]?.asStringOrNull() ?: "monkeyballztv-update.apk"
                val size = apkAsset["size"]?.asLongOrNull() ?: 0L

                AppUpdateInfo(
                    tagName = tag,
                    versionName = remoteVersion,
                    releaseNotes = root["body"]?.asStringOrNull().orEmpty().ifBlank { "New Monkeyballz TV build available." },
                    downloadUrl = url,
                    assetName = name,
                    sizeBytes = size,
                    publishedAt = root["published_at"]?.asStringOrNull().orEmpty().take(10),
                )
            }
        }
    }

    suspend fun downloadUpdateApk(
        context: Context,
        update: AppUpdateInfo,
        onProgress: (percent: Int) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Remove older cached APKs
            updatesDir.listFiles()?.forEach { it.delete() }
            val outFile = File(updatesDir, update.assetName)

            val request = Request.Builder()
                .url(update.downloadUrl)
                .header("User-Agent", "MonkeyballzTV-Updater/1.0")
                .build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed (HTTP ${response.code})")
                }
                val body = response.body ?: throw IOException("Empty download response")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.sizeBytes
                var downloaded = 0L
                var lastPct = -1

                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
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
            onProgress(100)
            outFile
        }
    }

    fun canInstallPackages(context: Context): Boolean =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchInstaller(context: Context, apkFile: File) {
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
        context.startActivity(intent)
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
}

private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
