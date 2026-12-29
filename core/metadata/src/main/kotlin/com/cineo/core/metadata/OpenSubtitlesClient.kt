package com.cineo.core.metadata

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

data class SubtitleResult(
    val fileId: Int,
    val language: String,
    val releaseName: String,
    val downloadCount: Int,
)

/**
 * OpenSubtitles.com REST API v1 client for searching & downloading external SRT subtitles.
 * Requires the user's free API key from opensubtitles.com (Settings -> Free Metadata Sources).
 */
class OpenSubtitlesClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun search(
        query: String,
        year: Int?,
        language: String,
        apiKey: String,
    ): Result<List<SubtitleResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val key = apiKey.trim()
            if (key.isBlank()) throw IOException("Add your free OpenSubtitles API key in Settings first.")
            val url = "https://api.opensubtitles.com/api/v1/subtitles".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("query", query)
                ?.addQueryParameter("languages", language.ifBlank { "en" })
                ?.apply { if (year != null) addQueryParameter("year", year.toString()) }
                ?.build()?.toString() ?: throw IOException("Invalid query URL")
            val req = Request.Builder()
                .url(url)
                .header("Api-Key", key)
                .header("User-Agent", "MonkeyballzTV v1.0")
                .header("Accept", "application/json")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("OpenSubtitles HTTP ${resp.code}")
                val data = json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["data"] as? JsonArray
                    ?: return@runCatching emptyList()
                data.mapNotNull { el ->
                    val attrs = (el as? JsonObject)?.get("attributes") as? JsonObject ?: return@mapNotNull null
                    val files = attrs["files"] as? JsonArray ?: return@mapNotNull null
                    val fileId = (files.firstOrNull() as? JsonObject)?.get("file_id")?.asIntOrNull() ?: return@mapNotNull null
                    SubtitleResult(
                        fileId = fileId,
                        language = attrs["language"]?.asStringOrNull() ?: language,
                        releaseName = attrs["release"]?.asStringOrNull() ?: query,
                        downloadCount = attrs["download_count"]?.asIntOrNull() ?: 0,
                    )
                }.sortedByDescending { it.downloadCount }.take(12)
            }
        }
    }

    suspend fun downloadSrt(
        context: Context,
        fileId: Int,
        apiKey: String,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val key = apiKey.trim()
            val payload = buildJsonObject { put("file_id", fileId) }.toString()
            val req = Request.Builder()
                .url("https://api.opensubtitles.com/api/v1/download")
                .post(payload.toRequestBody(jsonMedia))
                .header("Api-Key", key)
                .header("User-Agent", "MonkeyballzTV v1.0")
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .build()
            val link = httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Subtitle download link HTTP ${resp.code}")
                json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["link"]?.asStringOrNull()
                    ?: throw IOException("Missing download link")
            }
            val dir = File(context.cacheDir, "subs").apply { mkdirs() }
            val outFile = File(dir, "sub_$fileId.srt")
            val dlReq = Request.Builder().url(link).header("User-Agent", "MonkeyballzTV v1.0").build()
            httpClient.newCall(dlReq).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("SRT download HTTP ${resp.code}")
                val bytes = resp.body?.bytes() ?: throw IOException("Empty subtitle file")
                outFile.writeBytes(bytes)
            }
            outFile
        }
    }
}

private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
