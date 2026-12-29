package com.cineo.core.xtream

import android.util.JsonReader
import android.util.JsonToken
import com.cineo.core.model.MediaKind
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.TitleCleaner
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class XtreamCatalogSnapshot(
    val account: PlaylistAccount,
    val categories: List<VodCategory>,
    val items: List<VodItem>,
    val moviesFetched: Boolean = true,
    val seriesFetched: Boolean = true,
    val movieWarning: String? = null,
    val seriesWarning: String? = null,
)

data class XtreamSyncResult(
    val account: PlaylistAccount,
    val movieCount: Int,
    val seriesCount: Int,
    val moviesFetched: Boolean,
    val seriesFetched: Boolean,
    val movieWarning: String? = null,
    val seriesWarning: String? = null,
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
 * - Uses streaming [JsonReader] in [syncVodCatalogStreaming] to avoid OOM on 50k-150k+ VOD servers.
 * - Keeps per-category fallback + nested `data.movies` envelope support + [syncVodCatalog] for unit tests.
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
        val body = stripBom(getString(url)).trim()
        ensureJsonNotHtml(body, "login")
        val root = runCatching { json.parseToJsonElement(body).jsonObject }
            .getOrElse { throw IOException("Server did not return valid Xtream JSON during login: ${it.message}") }
        val userInfo = root["user_info"]?.jsonObjectOrNull()
            ?: throw IOException("Server did not return Xtream user_info (check server URL)")

        val authenticated = userInfo["auth"]?.asAuthFlag() ?: false
        if (!authenticated) {
            val status = userInfo["status"]?.asStringOrNull() ?: "Unauthorized"
            val message = userInfo["message"]?.asStringOrNull()
            throw IOException(
                if (!message.isNullOrBlank()) "Login failed ($status): $message" else "Login failed ($status)",
            )
        }

        val status = userInfo["status"]?.asStringOrNull() ?: "Active"
        val expDate = userInfo["exp_date"]?.asLongOrNull()?.takeIf { it > 0L }?.times(1000L)
        val maxConn = userInfo["max_connections"]?.asIntOrNull() ?: 1
        val activeConn = userInfo["active_cons"]?.asIntOrNull() ?: 0

        account.copy(
            serverUrl = base,
            status = status,
            expiresAt = expDate,
            maxConnections = maxConn,
            activeConnections = activeConn,
        )
    }

    /**
     * Backward-compatible in-memory sync used by unit tests and small catalogs.
     * Supports nested envelopes (`{"data": {"movies": [...]}}`) and per-category fallback.
     */
    suspend fun syncVodCatalog(account: PlaylistAccount): XtreamCatalogSnapshot = withContext(Dispatchers.IO) {
        val verified = authenticate(account)
        val base = verified.serverUrl
        val now = System.currentTimeMillis()
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        val movieCategories = mutableListOf<VodCategory>()
        val seriesCategories = mutableListOf<VodCategory>()
        val categoryLookup = HashMap<String, String>()

        runCatching {
            fetchEnvelopeList(apiUrl(base, verified.username, verified.password, "get_vod_categories"))
        }.getOrDefault(emptyList()).forEach { el ->
            val obj = el.jsonObjectOrNull() ?: return@forEach
            val id = obj["category_id"]?.asStringOrNull() ?: return@forEach
            val name = obj["category_name"]?.asStringOrNull() ?: "Movies"
            val cat = VodCategory("${verified.id}:MOVIE:$id", verified.id, MediaKind.MOVIE, name, TitleCleaner.cleanCategory(name))
            movieCategories.add(cat)
            categoryLookup[cat.id] = cat.cleanName
        }

        runCatching {
            fetchEnvelopeList(apiUrl(base, verified.username, verified.password, "get_series_categories"))
        }.getOrDefault(emptyList()).forEach { el ->
            val obj = el.jsonObjectOrNull() ?: return@forEach
            val id = obj["category_id"]?.asStringOrNull() ?: return@forEach
            val name = obj["category_name"]?.asStringOrNull() ?: "Series"
            val cat = VodCategory("${verified.id}:SERIES:$id", verified.id, MediaKind.SERIES, name, TitleCleaner.cleanCategory(name))
            seriesCategories.add(cat)
            categoryLookup[cat.id] = cat.cleanName
        }

        var moviesFetched = false
        var movieWarning: String? = null
        val movies = mutableListOf<VodItem>()
        try {
            val rawMovies = fetchEnvelopeList(apiUrl(base, verified.username, verified.password, "get_vod_streams"))
            moviesFetched = true
            rawMovies.forEach { el ->
                mapMovieObject(el.jsonObjectOrNull() ?: return@forEach, verified, base, categoryLookup, now, sevenDaysMs)?.let(movies::add)
            }
        } catch (err: Exception) {
            movieWarning = "Movies unavailable: ${err.message ?: err.javaClass.simpleName}"
        }

        // Per-category fallback if main movie endpoint returned empty
        if (movies.isEmpty() && movieCategories.isNotEmpty()) {
            movieCategories.forEach { cat ->
                val rawCatId = cat.id.substringAfterLast(':')
                runCatching {
                    val catUrl = apiUrl(base, verified.username, verified.password, "get_vod_streams") + "&category_id=$rawCatId"
                    val raw = fetchEnvelopeList(catUrl)
                    if (raw.isNotEmpty()) moviesFetched = true
                    raw.forEach { el ->
                        mapMovieObject(el.jsonObjectOrNull() ?: return@forEach, verified, base, categoryLookup, now, sevenDaysMs)?.let(movies::add)
                    }
                }
            }
            if (movies.isNotEmpty()) movieWarning = null
        }

        var seriesFetched = false
        var seriesWarning: String? = null
        val series = mutableListOf<VodItem>()
        try {
            val rawSeries = fetchEnvelopeList(apiUrl(base, verified.username, verified.password, "get_series"))
            seriesFetched = true
            rawSeries.forEach { el ->
                mapSeriesObject(el.jsonObjectOrNull() ?: return@forEach, verified, categoryLookup, now, sevenDaysMs)?.let(series::add)
            }
        } catch (err: Exception) {
            seriesWarning = "Series unavailable: ${err.message ?: err.javaClass.simpleName}"
        }

        val updatedAccount = verified.copy(
            movieCount = movies.size,
            seriesCount = series.size,
            lastSyncedAt = now,
            movieSyncWarning = movieWarning.orEmpty(),
            seriesSyncWarning = seriesWarning.orEmpty(),
        )
        XtreamCatalogSnapshot(
            account = updatedAccount,
            categories = movieCategories + seriesCategories,
            items = movies + series,
            moviesFetched = moviesFetched,
            seriesFetched = seriesFetched,
            movieWarning = movieWarning,
            seriesWarning = seriesWarning,
        )
    }

    /**
     * Streaming production sync: streams HTTP byteStream -> JsonReader -> SQLite 500-item batches.
     * Prevents OutOfMemoryError on massive IPTV catalogs (50k-150k+ items) while keeping per-kind warnings.
     */
    suspend fun syncVodCatalogStreaming(
        account: PlaylistAccount,
        onProgress: (stage: String, count: Int) -> Unit,
        onAuthenticated: (PlaylistAccount) -> Unit,
        onClearKind: (String, MediaKind) -> Unit,
        onCategoriesBatch: (List<VodCategory>) -> Unit,
        onItemsBatch: (List<VodItem>) -> Unit,
        excludedCategoryIds: Set<String> = emptySet(),
    ): XtreamSyncResult = withContext(Dispatchers.IO) {
        onProgress("Authenticating with server...", 0)
        val verified = authenticate(account)
        val base = verified.serverUrl
        val now = System.currentTimeMillis()
        val sevenDaysMs = 7L * 24L * 60L * 60L * 1000L

        onAuthenticated(verified)

        onProgress("Loading movie categories...", 0)
        val movieCategories = mutableListOf<VodCategory>()
        val categoryLookup = HashMap<String, String>()
        runCatching {
            streamJsonObjects(apiUrl(base, verified.username, verified.password, "get_vod_categories"), "movie categories") { reader ->
                readCategoryObject(reader, verified.id, MediaKind.MOVIE)?.let { cat ->
                    movieCategories.add(cat)
                    categoryLookup[cat.id] = cat.cleanName
                }
            }
        }

        onProgress("Loading series categories...", movieCategories.size)
        val seriesCategories = mutableListOf<VodCategory>()
        runCatching {
            streamJsonObjects(apiUrl(base, verified.username, verified.password, "get_series_categories"), "series categories") { reader ->
                readCategoryObject(reader, verified.id, MediaKind.SERIES)?.let { cat ->
                    seriesCategories.add(cat)
                    categoryLookup[cat.id] = cat.cleanName
                }
            }
        }

        // Movies — streamed in 500-item batches; only clear old movies once the stream succeeds
        var movieCount = 0
        var moviesFetched = false
        var movieWarning: String? = null
        val movieBatch = ArrayList<VodItem>(BATCH_SIZE)
        onProgress("Downloading movies...", 0)
        try {
            var cleared = false
            streamJsonObjects(apiUrl(base, verified.username, verified.password, "get_vod_streams"), "movies") { reader ->
                val item = readMovieObject(reader, verified, base, categoryLookup, now, sevenDaysMs) ?: return@streamJsonObjects
                if (item.categoryId in excludedCategoryIds) return@streamJsonObjects
                if (!cleared) {
                    cleared = true
                    onClearKind(verified.id, MediaKind.MOVIE)
                    if (movieCategories.isNotEmpty()) onCategoriesBatch(movieCategories)
                }
                movieBatch.add(item)
                movieCount++
                if (movieBatch.size >= BATCH_SIZE) {
                    onItemsBatch(movieBatch.toList())
                    movieBatch.clear()
                    onProgress("Syncing movies ($movieCount loaded)...", movieCount)
                }
            }
            if (movieBatch.isNotEmpty()) {
                onItemsBatch(movieBatch.toList())
                movieBatch.clear()
            }
            moviesFetched = true
        } catch (err: Exception) {
            movieWarning = "Movies unavailable: ${err.message ?: err.javaClass.simpleName}"
        }

        // Series — streamed in 500-item batches; never wipes existing series if endpoint fails
        var seriesCount = 0
        var seriesFetched = false
        var seriesWarning: String? = null
        val seriesBatch = ArrayList<VodItem>(BATCH_SIZE)
        onProgress("Movies synced ($movieCount). Downloading series...", movieCount)
        try {
            var cleared = false
            streamJsonObjects(apiUrl(base, verified.username, verified.password, "get_series"), "series") { reader ->
                val item = readSeriesObject(reader, verified, categoryLookup, now, sevenDaysMs) ?: return@streamJsonObjects
                if (item.categoryId in excludedCategoryIds) return@streamJsonObjects
                if (!cleared) {
                    cleared = true
                    onClearKind(verified.id, MediaKind.SERIES)
                    if (seriesCategories.isNotEmpty()) onCategoriesBatch(seriesCategories)
                }
                seriesBatch.add(item)
                seriesCount++
                if (seriesBatch.size >= BATCH_SIZE) {
                    onItemsBatch(seriesBatch.toList())
                    seriesBatch.clear()
                    onProgress("Syncing series ($seriesCount loaded)...", movieCount + seriesCount)
                }
            }
            if (seriesBatch.isNotEmpty()) {
                onItemsBatch(seriesBatch.toList())
                seriesBatch.clear()
            }
            seriesFetched = true
        } catch (err: Exception) {
            seriesWarning = "Series unavailable: ${err.message ?: err.javaClass.simpleName}"
        }

        val updatedAccount = verified.copy(
            movieCount = movieCount,
            seriesCount = seriesCount,
            lastSyncedAt = now,
            movieSyncWarning = movieWarning.orEmpty(),
            seriesSyncWarning = seriesWarning.orEmpty(),
        )
        XtreamSyncResult(
            account = updatedAccount,
            movieCount = movieCount,
            seriesCount = seriesCount,
            moviesFetched = moviesFetched,
            seriesFetched = seriesFetched,
            movieWarning = movieWarning,
            seriesWarning = seriesWarning,
        )
    }

    private fun mapMovieObject(
        obj: JsonObject,
        verified: PlaylistAccount,
        base: String,
        categoryLookup: Map<String, String>,
        now: Long,
        sevenDaysMs: Long,
    ): VodItem? {
        val streamId = obj["stream_id"]?.asStringOrNull() ?: obj["vod_id"]?.asStringOrNull() ?: return null
        val rawName = obj["name"]?.asStringOrNull() ?: obj["title"]?.asStringOrNull() ?: return null
        val cleaned = TitleCleaner.clean(rawName)
        val ext = obj["container_extension"]?.asStringOrNull()?.trim()?.trimStart('.')?.ifBlank { "mp4" } ?: "mp4"
        val catIdRaw = obj["category_id"]?.asStringOrNull().orEmpty()
        val fullCatId = "${verified.id}:MOVIE:$catIdRaw"
        val catName = categoryLookup[fullCatId] ?: "Movies"
        val addedMs = obj["added"]?.asLongOrNull()?.times(1000L) ?: 0L
        val ratingVal = obj["rating_5based"]?.asDoubleOrNull()?.let { if (it in 0.1..5.0) it * 2.0 else null }
            ?: obj["rating"]?.asDoubleOrNull()?.takeIf { it > 0.0 }
        return VodItem(
            id = "${verified.id}:MOVIE:$streamId",
            remoteId = streamId,
            playlistId = verified.id,
            playlistName = verified.name,
            kind = MediaKind.MOVIE,
            rawTitle = rawName,
            cleanTitle = cleaned.title,
            year = cleaned.year,
            categoryId = fullCatId,
            categoryName = catName,
            posterUrl = normalizeMediaUrl(obj["stream_icon"]?.asStringOrNull()),
            rating = ratingVal,
            ratingSource = if (ratingVal != null) "Xtream" else null,
            qualityTag = cleaned.qualityTag,
            languageCode = TitleCleaner.detectLanguage(rawName, catName),
            containerExtension = ext,
            streamUrl = buildStreamUrl(base, "movie", verified.username, verified.password, "$streamId.$ext"),
            addedAt = addedMs,
            isNew = addedMs > 0L && (now - addedMs) < sevenDaysMs,
            metadataSource = "Xtream",
        )
    }

    private fun mapSeriesObject(
        obj: JsonObject,
        verified: PlaylistAccount,
        categoryLookup: Map<String, String>,
        now: Long,
        sevenDaysMs: Long,
    ): VodItem? {
        val seriesId = obj["series_id"]?.asStringOrNull() ?: return null
        val rawName = obj["name"]?.asStringOrNull() ?: obj["title"]?.asStringOrNull() ?: return null
        val cleaned = TitleCleaner.clean(rawName)
        val catIdRaw = obj["category_id"]?.asStringOrNull().orEmpty()
        val fullCatId = "${verified.id}:SERIES:$catIdRaw"
        val catName = categoryLookup[fullCatId] ?: "Series"
        val lastModMs = obj["last_modified"]?.asLongOrNull()?.times(1000L) ?: 0L
        val ratingVal = obj["rating_5based"]?.asDoubleOrNull()?.let { if (it in 0.1..5.0) it * 2.0 else null }
            ?: obj["rating"]?.asDoubleOrNull()?.takeIf { it > 0.0 }
        val backdrop = obj["backdrop_path"]?.let { pathEl ->
            when (pathEl) {
                is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                else -> pathEl.asStringOrNull()
            }
        }?.let(::normalizeMediaUrl)
        val genres = obj["genre"]?.asStringOrNull()?.split(',', '/', ';')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val year = obj["releaseDate"]?.asStringOrNull()?.take(4)?.toIntOrNull()
            ?: obj["year"]?.asStringOrNull()?.take(4)?.toIntOrNull()
            ?: cleaned.year
        return VodItem(
            id = "${verified.id}:SERIES:$seriesId",
            remoteId = seriesId,
            playlistId = verified.id,
            playlistName = verified.name,
            kind = MediaKind.SERIES,
            rawTitle = rawName,
            cleanTitle = cleaned.title,
            year = year,
            categoryId = fullCatId,
            categoryName = catName,
            posterUrl = normalizeMediaUrl(obj["cover"]?.asStringOrNull()),
            backdropUrl = backdrop,
            rating = ratingVal,
            ratingSource = if (ratingVal != null) "Xtream" else null,
            genres = genres,
            overview = obj["plot"]?.asStringOrNull().orEmpty(),
            cast = obj["cast"]?.asStringOrNull()?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            director = obj["director"]?.asStringOrNull().orEmpty(),
            qualityTag = cleaned.qualityTag,
            languageCode = TitleCleaner.detectLanguage(rawName, catName),
            addedAt = lastModMs,
            isNew = lastModMs > 0L && (now - lastModMs) < sevenDaysMs,
            metadataSource = "Xtream",
        )
    }

    private fun fetchEnvelopeList(url: String): List<JsonElement> {
        val body = stripBom(getString(url)).trim()
        if (body.isEmpty() || body == "null") return emptyList()
        ensureJsonNotHtml(body, url)
        val root = json.parseToJsonElement(body)
        return unwrapList(root)
    }

    private fun unwrapList(el: JsonElement?): List<JsonElement> = when (el) {
        is JsonArray -> el
        is JsonObject -> {
            val nested = el["movies"] ?: el["streams"] ?: el["series"] ?: el["categories"] ?: el["items"] ?: el["data"]
            if (nested != null) unwrapList(nested)
            else el.values.filter { it is JsonObject }
        }
        else -> emptyList()
    }

    private fun readCategoryObject(reader: JsonReader, playlistId: String, kind: MediaKind): VodCategory? {
        var id: String? = null
        var name: String? = null
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "category_id" -> id = reader.nextStringOrNull()
                "category_name" -> name = reader.nextStringOrNull()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        val safeId = id ?: return null
        val safeName = name ?: if (kind == MediaKind.MOVIE) "Movies" else "Series"
        return VodCategory("$playlistId:${kind.name}:$safeId", playlistId, kind, safeName, TitleCleaner.cleanCategory(safeName))
    }

    private fun readMovieObject(
        reader: JsonReader,
        verified: PlaylistAccount,
        base: String,
        categoryLookup: Map<String, String>,
        now: Long,
        sevenDaysMs: Long,
    ): VodItem? {
        var streamId: String? = null
        var rawName: String? = null
        var ext = "mp4"
        var catIdRaw = ""
        var addedSec = 0L
        var rating5: Double? = null
        var rating10: Double? = null
        var icon: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "stream_id", "vod_id" -> streamId = streamId ?: reader.nextStringOrNull()
                "name", "title" -> rawName = rawName ?: reader.nextStringOrNull()
                "container_extension" -> ext = reader.nextStringOrNull()?.trim()?.trimStart('.')?.ifBlank { "mp4" } ?: "mp4"
                "category_id" -> catIdRaw = reader.nextStringOrNull().orEmpty()
                "added" -> addedSec = reader.nextLongOrNull() ?: 0L
                "rating_5based" -> rating5 = reader.nextDoubleOrNull()
                "rating" -> rating10 = reader.nextDoubleOrNull()
                "stream_icon" -> icon = reader.nextStringOrNull()
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val id = streamId ?: return null
        val titleRaw = rawName ?: return null
        val cleaned = TitleCleaner.clean(titleRaw)
        val fullCatId = "${verified.id}:MOVIE:$catIdRaw"
        val catName = categoryLookup[fullCatId] ?: "Movies"
        val addedMs = if (addedSec > 0L) addedSec * 1000L else 0L
        val ratingVal = rating5?.let { if (it in 0.1..5.0) it * 2.0 else null } ?: rating10?.takeIf { it > 0.0 }

        return VodItem(
            id = "${verified.id}:MOVIE:$id",
            remoteId = id,
            playlistId = verified.id,
            playlistName = verified.name,
            kind = MediaKind.MOVIE,
            rawTitle = titleRaw,
            cleanTitle = cleaned.title,
            year = cleaned.year,
            categoryId = fullCatId,
            categoryName = catName,
            posterUrl = normalizeMediaUrl(icon),
            rating = ratingVal,
            ratingSource = if (ratingVal != null) "Xtream" else null,
            qualityTag = cleaned.qualityTag,
            languageCode = TitleCleaner.detectLanguage(titleRaw, catName),
            containerExtension = ext,
            streamUrl = buildStreamUrl(base, "movie", verified.username, verified.password, "$id.$ext"),
            addedAt = addedMs,
            isNew = addedMs > 0L && (now - addedMs) < sevenDaysMs,
            metadataSource = "Xtream",
        )
    }

    private fun readSeriesObject(
        reader: JsonReader,
        verified: PlaylistAccount,
        categoryLookup: Map<String, String>,
        now: Long,
        sevenDaysMs: Long,
    ): VodItem? {
        var seriesId: String? = null
        var rawName: String? = null
        var catIdRaw = ""
        var lastModSec = 0L
        var rating5: Double? = null
        var rating10: Double? = null
        var cover: String? = null
        var backdrop: String? = null
        var genreRaw: String? = null
        var plot: String? = null
        var castRaw: String? = null
        var director: String? = null
        var releaseDate: String? = null
        var yearStr: String? = null

        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "series_id" -> seriesId = reader.nextStringOrNull()
                "name", "title" -> rawName = rawName ?: reader.nextStringOrNull()
                "category_id" -> catIdRaw = reader.nextStringOrNull().orEmpty()
                "last_modified" -> lastModSec = reader.nextLongOrNull() ?: 0L
                "rating_5based" -> rating5 = reader.nextDoubleOrNull()
                "rating" -> rating10 = reader.nextDoubleOrNull()
                "cover" -> cover = reader.nextStringOrNull()
                "backdrop_path" -> backdrop = reader.nextFirstStringFromStringOrArray()
                "genre" -> genreRaw = reader.nextStringOrNull()
                "plot" -> plot = reader.nextStringOrNull()
                "cast" -> castRaw = reader.nextStringOrNull()
                "director" -> director = reader.nextStringOrNull()
                "releaseDate" -> releaseDate = reader.nextStringOrNull()
                "year" -> yearStr = reader.nextStringOrNull()
                else -> reader.skipValue()
            }
        }
        reader.endObject()

        val id = seriesId ?: return null
        val titleRaw = rawName ?: return null
        val cleaned = TitleCleaner.clean(titleRaw)
        val fullCatId = "${verified.id}:SERIES:$catIdRaw"
        val catName = categoryLookup[fullCatId] ?: "Series"
        val lastModMs = if (lastModSec > 0L) lastModSec * 1000L else 0L
        val ratingVal = rating5?.let { if (it in 0.1..5.0) it * 2.0 else null } ?: rating10?.takeIf { it > 0.0 }
        val genres = genreRaw?.split(',', '/', ';')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val year = releaseDate?.take(4)?.toIntOrNull() ?: yearStr?.take(4)?.toIntOrNull() ?: cleaned.year

        return VodItem(
            id = "${verified.id}:SERIES:$id",
            remoteId = id,
            playlistId = verified.id,
            playlistName = verified.name,
            kind = MediaKind.SERIES,
            rawTitle = titleRaw,
            cleanTitle = cleaned.title,
            year = year,
            categoryId = fullCatId,
            categoryName = catName,
            posterUrl = normalizeMediaUrl(cover),
            backdropUrl = normalizeMediaUrl(backdrop),
            rating = ratingVal,
            ratingSource = if (ratingVal != null) "Xtream" else null,
            genres = genres,
            overview = plot.orEmpty(),
            cast = castRaw?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty(),
            director = director.orEmpty(),
            qualityTag = cleaned.qualityTag,
            languageCode = TitleCleaner.detectLanguage(titleRaw, catName),
            addedAt = lastModMs,
            isNew = lastModMs > 0L && (now - lastModMs) < sevenDaysMs,
            metadataSource = "Xtream",
        )
    }

    private fun streamJsonObjects(url: String, label: String, onObject: (JsonReader) -> Unit) {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()

        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $label (${response.message})")
            val body = response.body ?: throw IOException("Empty response body for $label")
            val buffered = BufferedInputStream(body.byteStream(), 32 * 1024)
            buffered.mark(64)
            val probeBytes = ByteArray(32)
            val probeLen = buffered.read(probeBytes).coerceAtLeast(0)
            buffered.reset()
            if (probeLen == 0) return

            val skipCount = if (probeLen >= 3 && probeBytes[0] == 0xEF.toByte() && probeBytes[1] == 0xBB.toByte() && probeBytes[2] == 0xBF.toByte()) 3 else 0
            if (skipCount > 0) buffered.skip(skipCount.toLong())

            val probeText = String(probeBytes, skipCount, (probeLen - skipCount).coerceAtLeast(0), Charsets.UTF_8).trimStart()
            if (probeText.startsWith("<")) throw IOException("Server returned HTML instead of JSON for $label (possible Cloudflare/WAF block)")
            if (probeText.isEmpty() || probeText.startsWith("null")) return

            val reader = JsonReader(InputStreamReader(buffered, Charsets.UTF_8))
            reader.isLenient = true
            readContainerObjects(reader, onObject)
            reader.close()
        }
    }

    private fun readContainerObjects(reader: JsonReader, onObject: (JsonReader) -> Unit) {
        when (reader.peek()) {
            JsonToken.BEGIN_ARRAY -> {
                reader.beginArray()
                while (reader.hasNext()) {
                    if (reader.peek() == JsonToken.BEGIN_OBJECT) onObject(reader) else reader.skipValue()
                }
                reader.endArray()
            }
            JsonToken.BEGIN_OBJECT -> {
                reader.beginObject()
                while (reader.hasNext()) {
                    val key = reader.nextName()
                    when {
                        key in ENVELOPE_KEYS && (reader.peek() == JsonToken.BEGIN_ARRAY || reader.peek() == JsonToken.BEGIN_OBJECT) -> {
                            readContainerObjects(reader, onObject)
                        }
                        reader.peek() == JsonToken.BEGIN_OBJECT -> onObject(reader)
                        else -> reader.skipValue()
                    }
                }
                reader.endObject()
            }
            JsonToken.NULL -> Unit
            else -> reader.skipValue()
        }
    }

    suspend fun fetchMovieDetails(account: PlaylistAccount, vodId: String): XtreamMovieDetails? = withContext(Dispatchers.IO) {
        val base = normalizeBaseUrl(account.serverUrl)
        val url = apiUrl(base, account.username, account.password, "get_vod_info") + "&vod_id=$vodId"
        val body = runCatching { stripBom(getString(url)).trim() }.getOrNull() ?: return@withContext null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext null
        val info = root["info"]?.jsonObjectOrNull() ?: return@withContext null
        val backdrop = info["backdrop_path"]?.let { pathEl ->
            when (pathEl) {
                is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                else -> pathEl.asStringOrNull()
            }
        }?.let(::normalizeMediaUrl)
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
        val body = runCatching { stripBom(getString(url)).trim() }.getOrNull() ?: return@withContext null
        val root = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return@withContext null
        val info = root["info"]?.jsonObjectOrNull()
        val episodesEl = root["episodes"]
        val episodes = buildList {
            when (episodesEl) {
                is JsonObject -> episodesEl.entries.forEach { (seasonKey, listEl) ->
                    val seasonNum = seasonKey.toIntOrNull() ?: 1
                    listEl.toEpisodeElements().forEach { epEl ->
                        epEl.toVodEpisode(base, account, seriesItemId, seasonNum)?.let(::add)
                    }
                }
                is JsonArray -> episodesEl.forEachIndexed { idx, listEl ->
                    listEl.toEpisodeElements().forEach { epEl ->
                        epEl.toVodEpisode(base, account, seriesItemId, idx + 1)?.let(::add)
                    }
                }
                else -> Unit
            }
        }.sortedWith(compareBy({ it.seasonNumber }, { it.episodeNumber }))

        val backdrop = info?.get("backdrop_path")?.let { pathEl ->
            when (pathEl) {
                is JsonArray -> pathEl.firstOrNull()?.asStringOrNull()
                else -> pathEl.asStringOrNull()
            }
        }?.let(::normalizeMediaUrl)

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

    private fun JsonElement.toEpisodeElements(): List<JsonElement> = when (this) {
        is JsonArray -> this
        is JsonObject -> values.toList()
        else -> emptyList()
    }

    private fun JsonElement.toVodEpisode(
        base: String,
        account: PlaylistAccount,
        seriesItemId: String,
        fallbackSeason: Int,
    ): VodEpisode? {
        val ep = jsonObjectOrNull() ?: return null
        val epId = ep["id"]?.asStringOrNull() ?: return null
        val epNum = ep["episode_num"]?.asIntOrNull() ?: 1
        val seasonNum = ep["season"]?.asIntOrNull() ?: fallbackSeason
        val ext = ep["container_extension"]?.asStringOrNull()?.trim()?.trimStart('.')?.ifBlank { "mp4" } ?: "mp4"
        val epInfo = ep["info"]?.jsonObjectOrNull()
        val title = ep["title"]?.asStringOrNull()?.let { TitleCleaner.clean(it).title }?.ifBlank { "Episode $epNum" } ?: "Episode $epNum"
        val durationMin = epInfo?.get("duration_secs")?.asIntOrNull()?.div(60)
            ?: epInfo?.get("duration")?.asStringOrNull()?.let(::parseDurationMinutes)
        return VodEpisode(
            id = "$seriesItemId:S${seasonNum}E$epNum:$epId",
            seriesItemId = seriesItemId,
            remoteEpisodeId = epId,
            seasonNumber = seasonNum,
            episodeNumber = epNum,
            title = title,
            overview = epInfo?.get("plot")?.asStringOrNull().orEmpty(),
            stillUrl = normalizeMediaUrl(epInfo?.get("movie_image")?.asStringOrNull()),
            durationMinutes = durationMin,
            airDate = epInfo?.get("releasedate")?.asStringOrNull().orEmpty(),
            containerExtension = ext,
            streamUrl = buildStreamUrl(base, "series", account.username, account.password, "$epId.$ext"),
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

    private fun buildStreamUrl(base: String, kindPath: String, user: String, pass: String, fileSegment: String): String {
        val parsed = base.toHttpUrlOrNull() ?: return "$base/$kindPath/$user/$pass/$fileSegment"
        return parsed.newBuilder()
            .addPathSegment(kindPath)
            .addPathSegment(user)
            .addPathSegment(pass)
            .addPathSegment(fileSegment)
            .build()
            .toString()
    }

    private fun ensureJsonNotHtml(body: String, label: String) {
        if (body.startsWith("<")) {
            throw IOException("Server returned HTML instead of JSON for $label (possible Cloudflare/WAF block or wrong URL)")
        }
    }

    private fun stripBom(raw: String): String = if (raw.startsWith('\uFEFF')) raw.substring(1) else raw

    private fun getString(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", DEFAULT_USER_AGENT)
            .header("Accept", "application/json, text/plain, */*")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} from Xtream server (${response.message})")
            return response.body?.string().orEmpty()
        }
    }

    companion object {
        const val DEFAULT_USER_AGENT = "VLC/3.0.20 LibVLC/3.0.20"
        private const val BATCH_SIZE = 500
        private val ENVELOPE_KEYS = setOf("data", "movies", "streams", "series", "categories", "items")

        fun normalizeBaseUrl(raw: String): String {
            var trimmed = raw.trim()
            if (!trimmed.startsWith("http://", ignoreCase = true) && !trimmed.startsWith("https://", ignoreCase = true)) {
                trimmed = "http://$trimmed"
            }
            val parsed = trimmed.toHttpUrlOrNull()
            if (parsed != null) {
                val cleanedPath = parsed.encodedPath
                    .replace(Regex("/(player_api|panel_api|get|xmltv)\\.php$", RegexOption.IGNORE_CASE), "")
                    .trimEnd('/')
                val portPart = if (
                    (parsed.scheme == "http" && parsed.port == 80) ||
                    (parsed.scheme == "https" && parsed.port == 443)
                ) "" else ":${parsed.port}"
                return "${parsed.scheme}://${parsed.host}$portPart$cleanedPath"
            }
            return trimmed.substringBefore('?').trimEnd('/')
        }

        fun normalizeMediaUrl(raw: String?): String? {
            val trimmed = raw?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
            return when {
                trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true) -> trimmed
                trimmed.startsWith("//") -> "https:$trimmed"
                else -> null
            }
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
            .cookieJar(InMemoryCookieJar())
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(120, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }
}

private class InMemoryCookieJar : CookieJar {
    private val store = ConcurrentHashMap<String, List<Cookie>>()
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        if (cookies.isNotEmpty()) store[url.host] = cookies
    }
    override fun loadForRequest(url: HttpUrl): List<Cookie> = store[url.host].orEmpty()
}

private fun JsonReader.nextStringOrNull(): String? = when (peek()) {
    JsonToken.NULL -> { nextNull(); null }
    JsonToken.STRING -> nextString().takeIf { it != "null" }
    JsonToken.NUMBER -> nextString()
    JsonToken.BOOLEAN -> nextBoolean().toString()
    else -> { skipValue(); null }
}

private fun JsonReader.nextLongOrNull(): Long? = nextStringOrNull()?.toLongOrNull()
private fun JsonReader.nextDoubleOrNull(): Double? = nextStringOrNull()?.toDoubleOrNull()

private fun JsonReader.nextFirstStringFromStringOrArray(): String? = when (peek()) {
    JsonToken.STRING -> nextString().takeIf { it != "null" }
    JsonToken.BEGIN_ARRAY -> {
        var first: String? = null
        beginArray()
        while (hasNext()) {
            val v = nextStringOrNull()
            if (first == null && !v.isNullOrBlank()) first = v
        }
        endArray()
        first
    }
    else -> { skipValue(); null }
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonElement.asLongOrNull(): Long? = (this as? JsonPrimitive)?.let { it.longOrNull ?: it.contentOrNull?.toLongOrNull() }
private fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
private fun JsonElement.asAuthFlag(): Boolean = (this as? JsonPrimitive)?.let { p ->
    p.booleanOrNull ?: (p.intOrNull == 1) || p.contentOrNull.equals("1") || p.contentOrNull.equals("true", ignoreCase = true)
} ?: false
