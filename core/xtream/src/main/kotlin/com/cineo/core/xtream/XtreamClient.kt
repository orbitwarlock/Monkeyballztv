package com.cineo.core.xtream

import com.cineo.core.model.MediaKind
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.TitleCleaner
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.TimeUnit

data class XtreamCatalogSnapshot(
    val account: PlaylistAccount,
    val categories: List<VodCategory>,
    val items: List<VodItem>,
)

data class XtreamSeriesDetails(
    val overview: String,
    val backdropUrl: String?,
    val cast: List<String>,
    val director: String,
    val genres: List<String>,
    val rating: Double?,
    val episodes: List<VodEpisode>,
)

data class XtreamMovieDetails(
    val overview: String,
    val backdropUrl: String?,
    val cast: List<String>,
    val director: String,
    val genres: List<String>,
    val durationMinutes: Int?,
    val rating: Double?,
    val trailerUrl: String?,
)

/**
 * Pure VOD-only Xtream Codes API client.
 * Intentionally never calls live TV endpoints (get_live_categories / get_live_streams / xmltv.php).
 */
class XtreamClient(
    private val httpClient: OkHttpClient = defaultClient(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    suspend fun authenticate(account: PlaylistAccount): PlaylistAccount = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(account.serverUrl)
        val url = apiUrl(base, account.username, account.password, action = null)
        val body = getString(url)
        val root = json.parseToJsonElement(body).jsonObject
        val userInfo = root["user_info"]?.jsonObject
            ?: throw IOException("Server did not return Xtream user_info")

        val auth = userInfo["auth"]?.asIntOrNull() ?: 0
        if (auth != 1) {
            val status = userInfo["status"]?.asStringOrNull() ?: "Unauthorized"
            throw IOException("Login failed ($status)")
        }

        val status = userInfo["status"]?.asStringOrNull() ?: "Active"
        val expDate = userInfo["exp_date"]?.asLongOrNull()?.takeIf { it > 0L }?.times(1000L)
        val maxConn = (userInfo["max_connections"]?.asIntOrNull() ?: 1).coerceAtLeast(0)
        val activeConn = (userInfo["active_cons"]?.asIntOrNull() ?: 0).coerceAtLeast(0)
        if (expDate != null && expDate < System.currentTimeMillis()) {
            throw IOException("The Xtream account has expired")
        }
        if (maxConn > 0 && activeConn > maxConn) {
            throw IOException("Xtream account exceeds its connection limit ($activeConn/$maxConn)")
        }

        account.copy(
            serverUrl = base,
            status = status,
            expiresAt = expDate,
            maxConnections = maxConn,
            activeConnections = activeConn,
        )
    }

    suspend fun syncVodCatalog(account: PlaylistAccount): XtreamCatalogSnapshot = withContext(Dispatchers.IO) {
        val verified = authenticate(account)
        val base = verified.serverUrl

        val movieCategoriesJson = getArrayOrEmpty(apiUrl(base, verified.username, verified.password, "get_vod_categories"))
        val seriesCategoriesJson = getArrayOrEmpty(apiUrl(base, verified.username, verified.password, "get_series_categories"))
        val moviesJson = getArrayOrEmpty(apiUrl(base, verified.username, verified.password, "get_vod_streams"))
        val seriesJson = getArrayOrEmpty(apiUrl(base, verified.username, verified.password, "get_series"))

        val categories = buildList {
            movieCategoriesJson.forEach { el ->
                val obj = el.jsonObjectOrNull() ?: return@forEach
                val id = obj["category_id"]?.asStringOrNull() ?: return@forEach
                val name = obj["category_name"]?.asStringOrNull() ?: "Movies"
                add(VodCategory(id = "${verified.id}:MOVIE:$id", playlistId = verified.id, kind = MediaKind.MOVIE, name = name, cleanName = TitleCleaner.cleanCategory(name)))
            }
            seriesCategoriesJson.forEach { el ->
                val obj = el.jsonObjectOrNull() ?: return@forEach
                val id = obj["category_id"]?.asStringOrNull() ?: return@forEach
                val name = obj["category_name"]?.asStringOrNull() ?: "Series"
                add(VodCategory(id = "${verified.id}:SERIES:$id", playlistId = verified.id, kind = MediaKind.SERIES, name = name, cleanName = TitleCleaner.cleanCategory(name)))
            }
        }
        val categoryLookup = categories.associate { it.id to it.cleanName }
        val now = System.currentTimeMillis()
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        val movies = moviesJson.mapNotNull { el ->
            val obj = el.jsonObjectOrNull() ?: return@mapNotNull null
            val streamId = obj["stream_id"]?.asStringOrNull() ?: return@mapNotNull null
            val rawName = obj["name"]?.asStringOrNull() ?: return@mapNotNull null
            val cleaned = TitleCleaner.clean(rawName)
            val ext = obj["container_extension"]?.asStringOrNull()?.ifBlank { "mp4" } ?: "mp4"
            val catIdRaw = obj["category_id"]?.asStringOrNull().orEmpty()
            val fullCatId = "${verified.id}:MOVIE:$catIdRaw"
            val addedMs = obj["added"]?.asLongOrNull()?.times(1000L) ?: 0L
            val ratingVal = obj["rating_5based"]?.asDoubleOrNull()?.let { if (it in 0.1..5.0) it * 2.0 else null }
                ?: obj["rating"]?.asDoubleOrNull()?.takeIf { it > 0.0 }
            val streamUrl = "$base/movie/${verified.username}/${verified.password}/$streamId.$ext"

            VodItem(
                id = "${verified.id}:MOVIE:$streamId",
                remoteId = streamId,
                playlistId = verified.id,
                playlistName = verified.name,
                kind = MediaKind.MOVIE,
                rawTitle = rawName,
                cleanTitle = cleaned.title,
                year = cleaned.year,
                categoryId = fullCatId,
                categoryName = categoryLookup[fullCatId] ?: "Movies",
                posterUrl = obj["stream_icon"]?.asStringOrNull()?.takeIf { it.startsWith("http") },
                backdropUrl = null,
                rating = ratingVal,
                ratingSource = if (ratingVal != null) "Xtream" else null,
                qualityTag = cleaned.qualityTag,
                containerExtension = ext,
                streamUrl = streamUrl,
                addedAt = addedMs,
                isNew = addedMs > 0 && (now - addedMs) < sevenDaysMs,
                metadataSource = "Xtream",
            )
        }

        val series = seriesJson.mapNotNull { el ->
            val obj = el.jsonObjectOrNull() ?: return@mapNotNull null
            val seriesId = obj["series_id"]?.asStringOrNull() ?: return@mapNotNull null
            val rawName = obj["name"]?.asStringOrNull() ?: return@mapNotNull null
            val cleaned = TitleCleaner.clean(rawName)
            val catIdRaw = obj["category_id"]?.asStringOrNull().orEmpty()
            val fullCatId = "${verified.id}:SERIES:$catIdRaw"
            val lastModMs = obj["last_modified"]?.asLongOrNull()?.times(1000L) ?: 0L
            val ratingVal = obj["rating_5based"]?.asDoubleOrNull()?.let { if (it in 0.1..5.0) it * 2.0 else null }
                ?: obj["rating"]?.asDoubleOrNull()?.takeIf { it > 0.0 }
            val backdrop = obj["backdrop_path"]?.let { pathEl ->
                when (pathEl) {
                    is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                    else -> pathEl.asStringOrNull()
                }
            }?.takeIf { it.startsWith("http") }
            val genres = obj["genre"]?.asStringOrNull()
                ?.split(',', '/', ';')
                ?.map { it.trim() }
                ?.filter { it.isNotBlank() }
                .orEmpty()
            val year = obj["releaseDate"]?.asStringOrNull()?.take(4)?.toIntOrNull()
                ?: obj["year"]?.asStringOrNull()?.take(4)?.toIntOrNull()
                ?: cleaned.year

            VodItem(
                id = "${verified.id}:SERIES:$seriesId",
                remoteId = seriesId,
                playlistId = verified.id,
                playlistName = verified.name,
                kind = MediaKind.SERIES,
                rawTitle = rawName,
                cleanTitle = cleaned.title,
                year = year,
                categoryId = fullCatId,
                categoryName = categoryLookup[fullCatId] ?: "Series",
                posterUrl = obj["cover"]?.asStringOrNull()?.takeIf { it.startsWith("http") },
                backdropUrl = backdrop,
                rating = ratingVal,
                ratingSource = if (ratingVal != null) "Xtream" else null,
                genres = genres,
                overview = obj["plot"]?.asStringOrNull().orEmpty(),
                cast = obj["cast"]?.asStringOrNull()?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
                director = obj["director"]?.asStringOrNull().orEmpty(),
                qualityTag = cleaned.qualityTag,
                addedAt = lastModMs,
                isNew = lastModMs > 0 && (now - lastModMs) < sevenDaysMs,
                metadataSource = "Xtream",
            )
        }

        val updatedAccount = verified.copy(
            movieCount = movies.size,
            seriesCount = series.size,
            lastSyncedAt = now,
        )

        XtreamCatalogSnapshot(
            account = updatedAccount,
            categories = categories,
            items = movies + series,
        )
    }

    suspend fun fetchMovieDetails(account: PlaylistAccount, vodId: String): XtreamMovieDetails? = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(account.serverUrl)
        val url = apiUrl(base, account.username, account.password, "get_vod_info") + "&vod_id=$vodId"
        val body = runCatching { getString(url) }.getOrNull() ?: return@withContext null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext null
        val info = root["info"]?.jsonObjectOrNull() ?: return@withContext null

        val backdrop = info["backdrop_path"]?.let { pathEl ->
            when (pathEl) {
                is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                else -> pathEl.asStringOrNull()
            }
        }?.takeIf { it.startsWith("http") }

        val durationMin = info["duration_secs"]?.asIntOrNull()?.div(60)
            ?: info["duration"]?.asStringOrNull()?.let(::parseDurationMinutes)

        XtreamMovieDetails(
            overview = info["plot"]?.asStringOrNull() ?: info["description"]?.asStringOrNull().orEmpty(),
            backdropUrl = backdrop,
            cast = info["cast"]?.asStringOrNull()?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            director = info["director"]?.asStringOrNull().orEmpty(),
            genres = info["genre"]?.asStringOrNull()?.split(',', '/')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            durationMinutes = durationMin,
            rating = info["rating"]?.asDoubleOrNull()?.takeIf { it > 0.0 },
            trailerUrl = info["youtube_trailer"]?.asStringOrNull()?.takeIf { it.isNotBlank() }?.let {
                if (it.startsWith("http")) it else "https://www.youtube.com/watch?v=$it"
            },
        )
    }

    suspend fun fetchSeriesDetails(
        account: PlaylistAccount,
        seriesItemId: String,
        remoteSeriesId: String,
    ): XtreamSeriesDetails? = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(account.serverUrl)
        val url = apiUrl(base, account.username, account.password, "get_series_info") + "&series_id=$remoteSeriesId"
        val body = runCatching { getString(url) }.getOrNull() ?: return@withContext null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext null
        val info = root["info"]?.jsonObjectOrNull()
        val episodesObj = root["episodes"]?.jsonObjectOrNull()

        val episodes = buildList {
            episodesObj?.entries?.forEach { (seasonKey, listEl) ->
                val seasonNum = seasonKey.toIntOrNull() ?: 1
                val epArray = listEl as? JsonArray ?: return@forEach
                epArray.forEach { epEl ->
                    val ep = epEl.jsonObjectOrNull() ?: return@forEach
                    val epId = ep["id"]?.asStringOrNull() ?: return@forEach
                    val epNum = ep["episode_num"]?.asIntOrNull() ?: 1
                    val ext = ep["container_extension"]?.asStringOrNull()?.ifBlank { "mp4" } ?: "mp4"
                    val epInfo = ep["info"]?.jsonObjectOrNull()
                    val title = ep["title"]?.asStringOrNull()
                        ?.let { TitleCleaner.clean(it).title }
                        ?.ifBlank { "Episode $epNum" }
                        ?: "Episode $epNum"
                    val durationMin = epInfo?.get("duration_secs")?.asIntOrNull()?.div(60)
                        ?: epInfo?.get("duration")?.asStringOrNull()?.let(::parseDurationMinutes)

                    add(
                        VodEpisode(
                            id = "$seriesItemId:S${seasonNum}E$epNum:$epId",
                            seriesItemId = seriesItemId,
                            remoteEpisodeId = epId,
                            seasonNumber = seasonNum,
                            episodeNumber = epNum,
                            title = title,
                            overview = epInfo?.get("plot")?.asStringOrNull().orEmpty(),
                            stillUrl = epInfo?.get("movie_image")?.asStringOrNull()?.takeIf { it.startsWith("http") },
                            durationMinutes = durationMin,
                            airDate = epInfo?.get("releasedate")?.asStringOrNull().orEmpty(),
                            containerExtension = ext,
                            streamUrl = "$base/series/${account.username}/${account.password}/$epId.$ext",
                        )
                    )
                }
            }
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))

        val backdrop = info?.get("backdrop_path")?.let { pathEl ->
            when (pathEl) {
                is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                else -> pathEl.asStringOrNull()
            }
        }?.takeIf { it.startsWith("http") }

        XtreamSeriesDetails(
            overview = info?.get("plot")?.asStringOrNull().orEmpty(),
            backdropUrl = backdrop,
            cast = info?.get("cast")?.asStringOrNull()?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            director = info?.get("director")?.asStringOrNull().orEmpty(),
            genres = info?.get("genre")?.asStringOrNull()?.split(',', '/')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            rating = info?.get("rating")?.asDoubleOrNull()?.takeIf { it > 0.0 },
            episodes = episodes,
        )
    }

    private fun apiUrl(base: String, user: String, pass: String, action: String?): String {
        val parsed = "$base/player_api.php".toHttpUrlOrNull()
            ?: throw IOException("Invalid Xtream server URL: $base")
        return parsed.newBuilder().apply {
            addQueryParameter("username", user)
            addQueryParameter("password", pass)
            if (action != null) addQueryParameter("action", action)
        }.build().toString()
    }

    private fun getArrayOrEmpty(url: String): JsonArray {
        val body = runCatching { getString(url) }.getOrNull()?.trim().orEmpty()
        if (body.isEmpty() || !body.startsWith("[")) return JsonArray(emptyList())
        return runCatching { json.parseToJsonElement(body).jsonArray }.getOrDefault(JsonArray(emptyList()))
    }

    private fun getString(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MonkeyballzTV-Android-VOD/1.0")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} from Xtream server")
            }
            return response.body?.string().orEmpty()
        }
    }

    companion object {
        fun normalizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
                .substringBefore('?')
                .removeSuffix("/player_api.php")
                .trimEnd('/')
            if (!trimmed.startsWith("http://") && !trimmed.startsWith("https://")) {
                trimmed = "http://$trimmed"
            }
            return trimmed
        }

        fun parseDurationMinutes(raw: String): Int? {
            val parts = raw.split(':').mapNotNull { it.trim().toIntOrNull() }
            return when (parts.size) {
                3 -> parts[0] * 60 + parts[1]
                2 -> parts[0]
                1 -> parts[0]
                else -> null
            }
        }

        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
private fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
