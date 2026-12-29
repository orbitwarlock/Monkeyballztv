package com.cineo.core.data

import android.content.Context
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

data class OfflineDownloadState(
    val itemId: String,
    val title: String,
    val percent: Int,
    val isDownloading: Boolean,
    val localPath: String? = null,
    val error: String? = null,
)

/**
 * Lightweight Mobile-only offline VOD downloader storing media in app-specific external storage.
 */
class OfflineDownloadManager private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val dir: File
        get() = (appContext.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: File(appContext.filesDir, "offline"))
            .resolve("monkeyballz_offline")
            .apply { mkdirs() }

    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val _downloads = MutableStateFlow<Map<String, OfflineDownloadState>>(emptyMap())
    val downloads: StateFlow<Map<String, OfflineDownloadState>> = _downloads.asStateFlow()

    fun getLocalFile(itemId: String): File? {
        val safe = safeName(itemId)
        return dir.listFiles()?.firstOrNull { it.nameWithoutExtension == safe && it.length() > 1024L && !it.name.endsWith(".part") }
    }

    fun listDownloadedIds(): Set<String> = _downloads.value.filterValues { it.localPath != null }.keys

    fun deleteDownload(itemId: String) {
        getLocalFile(itemId)?.delete()
        File(dir, "${safeName(itemId)}.part").delete()
        _downloads.value = _downloads.value - itemId
    }

    fun totalUsedBytes(): Long = dir.listFiles()?.sumOf { it.length() } ?: 0L

    suspend fun download(
        itemId: String,
        title: String,
        url: String,
        extension: String,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val ext = extension.trimStart('.').ifBlank { "mp4" }.take(5)
            val safe = safeName(itemId)
            val part = File(dir, "$safe.$ext.part")
            val dest = File(dir, "$safe.$ext")
            _downloads.value = _downloads.value + (itemId to OfflineDownloadState(itemId, title, 0, true))

            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "VLC/3.0.20 LibVLC/3.0.20")
                .build()

            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Download HTTP ${resp.code}")
                val body = resp.body ?: throw IOException("Empty response")
                val total = body.contentLength()
                var readTotal = 0L
                var lastPct = -1
                body.byteStream().use { input ->
                    FileOutputStream(part).use { out ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n == -1) break
                            out.write(buf, 0, n)
                            readTotal += n
                            if (total > 0L) {
                                val pct = ((readTotal * 100L) / total).toInt().coerceIn(0, 100)
                                if (pct != lastPct && pct % 2 == 0) {
                                    lastPct = pct
                                    _downloads.value = _downloads.value + (itemId to OfflineDownloadState(itemId, title, pct, true))
                                }
                            }
                        }
                        out.flush()
                    }
                }
            }
            if (dest.exists()) dest.delete()
            if (!part.renameTo(dest)) {
                part.copyTo(dest, overwrite = true)
                part.delete()
            }
            _downloads.value = _downloads.value + (itemId to OfflineDownloadState(itemId, title, 100, false, dest.absolutePath))
            CineoLogger.log("Offline", "Saved '$title' (${dest.length() / (1024 * 1024)} MB)")
            dest
        }.onFailure { err ->
            _downloads.value = _downloads.value + (itemId to OfflineDownloadState(itemId, title, 0, false, error = err.message))
            CineoLogger.log("Offline", "Failed '$title': ${err.message}")
        }
    }

    private fun safeName(id: String): String = id.replace(Regex("[^a-zA-Z0-9._-]"), "_").take(80)

    companion object {
        @Volatile
        private var instance: OfflineDownloadManager? = null

        fun getInstance(context: Context): OfflineDownloadManager =
            instance ?: synchronized(this) {
                instance ?: OfflineDownloadManager(context).also { instance = it }
            }
    }
}
