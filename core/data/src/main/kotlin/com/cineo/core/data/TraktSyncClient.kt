package com.cineo.core.data

import com.cineo.core.model.MediaKind
import com.cineo.core.model.TraktDeviceCode
import com.cineo.core.model.WatchProgress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.util.concurrent.TimeUnit

data class TraktTokenResult(
    val accessToken: String,
    val refreshToken: String,
    val username: String,
)

data class TraktPlaybackEntry(
    val title: String,
    val kind: MediaKind,
    val progressPercent: Double,
    val season: Int? = null,
    val episode: Int? = null,
)

data class TraktPullResult(
    val watchlistTitles: Set<String>,
    val playbackEntries: List<TraktPlaybackEntry>,
    val watchedMovieTitles: Set<String>,
)

/**
 * Optional Trakt.tv cross-device sync client (Device-Code OAuth ideal for Android TV & Mobile).
 * Syncs Watchlist & Playback Progress between phone and TV when the user enters their free Trakt Client ID/Secret.
 */
class TraktSyncClient(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()

    suspend fun requestDeviceCode(clientId: String): TraktDeviceCode = withContext(Dispatchers.IO) {
        val payload = buildJsonObject { put("client_id", clientId) }.toString()
        val body = postJson("https://auth.trakt.tv/oauth/device/code", payload, clientId)
        val obj = json.parseToJsonElement(body).jsonObject
        TraktDeviceCode(
            deviceCode = obj["device_code"]?.asStringOrNull() ?: throw IOException("Missing device_code"),
            userCode = obj["user_code"]?.asStringOrNull() ?: throw IOException("Missing user_code"),
            verificationUrl = obj["verification_url"]?.asStringOrNull() ?: "https://auth.trakt.tv/activate",
            expiresIn = obj["expires_in"]?.asIntOrNull() ?: 600,
            interval = obj["interval"]?.asIntOrNull() ?: 5,
        )
    }

    suspend fun pollDeviceToken(
        clientId: String,
        clientSecret: String,
        deviceCode: String,
    ): TraktTokenResult? = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("code", deviceCode)
            put("client_id", clientId)
            // The modern device flow is a public-client flow; keep compatibility
            // with legacy Trakt apps but never require a client secret on-device.
            if (clientSecret.isNotBlank()) put("client_secret", clientSecret)
        }.toString()
        val req = Request.Builder()
            .url("https://auth.trakt.tv/oauth/device/token")
            .post(payload.toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId)
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 400) return@withContext null // pending user authorization
            if (!resp.isSuccessful) throw IOException("Trakt auth error HTTP ${resp.code}")
            val body = resp.body?.string().orEmpty()
            val obj = json.parseToJsonElement(body).jsonObject
            val access = obj["access_token"]?.asStringOrNull() ?: return@withContext null
            val refresh = obj["refresh_token"]?.asStringOrNull().orEmpty()
            val username = fetchUsername(clientId, access)
            TraktTokenResult(accessToken = access, refreshToken = refresh, username = username)
        }
    }

    suspend fun pushProgress(
        clientId: String,
        accessToken: String,
        progress: WatchProgress,
    ) = withContext(Dispatchers.IO) {
        val pct = (progress.fraction * 100.0).coerceIn(1.0, 100.0)
        val bodyObj = buildJsonObject {
            put("progress", pct)
            if (progress.kind == MediaKind.MOVIE) {
                put("movie", buildJsonObject { put("title", progress.title) })
            } else {
                // A show alone is not an episode scrobble: Trakt requires both the show
                // and the season/episode identity, which is encoded into mediaKey.
                val match = Regex(":S(\\d+):E(\\d+)$").find(progress.mediaKey)
                put("show", buildJsonObject { put("title", progress.title) })
                if (match != null) {
                    val season = match.groupValues[1].toIntOrNull()
                    val number = match.groupValues[2].toIntOrNull()
                    if (season != null && number != null) {
                        put("episode", buildJsonObject {
                            put("season", season)
                            put("number", number)
                        })
                    }
                }
            }
        }
        val endpoint = when {
            progress.completed -> "scrobble/stop"
            progress.positionMs <= 15_000L -> "scrobble/start"
            else -> "scrobble/pause"
        }
        runCatching {
            postJson("https://api.trakt.tv/$endpoint", bodyObj.toString(), clientId, accessToken)
        }
    }

    suspend fun fetchWatchlistTitles(
        clientId: String,
        accessToken: String,
    ): List<String> = withContext(Dispatchers.IO) {
        val req = Request.Builder()
            .url("https://api.trakt.tv/sync/watchlist")
            .header("Content-Type", "application/json")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId)
            .header("Authorization", "Bearer $accessToken")
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Trakt watchlist HTTP ${resp.code}")
            val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonArray
                ?: return@withContext emptyList()
            arr.mapNotNull { el ->
                val obj = el as? JsonObject ?: return@mapNotNull null
                (obj["movie"] as? JsonObject)?.get("title")?.asStringOrNull()
                    ?: (obj["show"] as? JsonObject)?.get("title")?.asStringOrNull()
            }
        }
    }

    suspend fun pullFullSync(
        clientId: String,
        accessToken: String,
    ): TraktPullResult = withContext(Dispatchers.IO) {
        val watchlist = fetchWatchlistTitles(clientId, accessToken).map { it.lowercase() }.toSet()
        val playback = runCatching {
            val req = Request.Builder()
                .url("https://api.trakt.tv/sync/playback")
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .header("Authorization", "Bearer $accessToken")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptyList()
                else {
                    val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { el ->
                        val obj = el as? JsonObject ?: return@mapNotNull null
                        val pct = obj["progress"]?.asDoubleOrNull() ?: return@mapNotNull null
                        val movie = obj["movie"] as? JsonObject
                        val show = obj["show"] as? JsonObject
                        val ep = obj["episode"] as? JsonObject
                        when {
                            movie != null -> TraktPlaybackEntry(
                                title = movie["title"]?.asStringOrNull() ?: return@mapNotNull null,
                                kind = MediaKind.MOVIE,
                                progressPercent = pct,
                            )
                            show != null -> TraktPlaybackEntry(
                                title = show["title"]?.asStringOrNull() ?: return@mapNotNull null,
                                kind = MediaKind.SERIES,
                                progressPercent = pct,
                                season = ep?.get("season")?.asIntOrNull(),
                                episode = ep?.get("number")?.asIntOrNull(),
                            )
                            else -> null
                        }
                    }
                }
            }
        }.getOrDefault(emptyList())

        val watchedMovies = runCatching {
            val req = Request.Builder()
                .url("https://api.trakt.tv/sync/watched/movies")
                .header("Content-Type", "application/json")
                .header("trakt-api-version", "2")
                .header("trakt-api-key", clientId)
                .header("Authorization", "Bearer $accessToken")
                .build()
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) emptySet()
                else {
                    val arr = json.parseToJsonElement(resp.body?.string().orEmpty()) as? JsonArray ?: JsonArray(emptyList())
                    arr.mapNotNull { el ->
                        ((el as? JsonObject)?.get("movie") as? JsonObject)?.get("title")?.asStringOrNull()?.lowercase()
                    }.toSet()
                }
            }
        }.getOrDefault(emptySet())

        TraktPullResult(
            watchlistTitles = watchlist,
            playbackEntries = playback,
            watchedMovieTitles = watchedMovies,
        )
    }

    suspend fun pushWatchlistTitle(
        clientId: String,
        accessToken: String,
        title: String,
        year: Int?,
        kind: MediaKind,
        add: Boolean,
    ): Result<String> = withContext(Dispatchers.IO) {
        val entry = buildJsonObject {
            put("title", title)
            year?.let { put("year", it) }
        }
        val bodyObj = buildJsonObject {
            if (kind == MediaKind.MOVIE) put("movies", buildJsonArray { add(entry) })
            else put("shows", buildJsonArray { add(entry) })
        }
        val path = if (add) "sync/watchlist" else "sync/watchlist/remove"
        runCatching { postJson("https://api.trakt.tv/$path", bodyObj.toString(), clientId, accessToken) }
    }

    private fun fetchUsername(clientId: String, accessToken: String): String {
        val req = Request.Builder()
            .url("https://api.trakt.tv/users/me")
            .header("Content-Type", "application/json")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId)
            .header("Authorization", "Bearer $accessToken")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) "Trakt User"
                else json.parseToJsonElement(resp.body?.string().orEmpty()).jsonObject["username"]?.asStringOrNull() ?: "Trakt User"
            }
        }.getOrDefault("Trakt User")
    }

    private fun postJson(
        url: String,
        jsonBody: String,
        clientId: String,
        bearerToken: String? = null,
    ): String {
        val req = Request.Builder()
            .url(url)
            .post(jsonBody.toRequestBody(jsonMedia))
            .header("Content-Type", "application/json")
            .header("trakt-api-version", "2")
            .header("trakt-api-key", clientId)
            .apply { if (!bearerToken.isNullOrBlank()) header("Authorization", "Bearer $bearerToken") }
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) throw IOException("Trakt HTTP ${resp.code}")
            return resp.body?.string().orEmpty()
        }
    }
}

private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
