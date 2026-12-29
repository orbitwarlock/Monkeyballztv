package com.cineo.core.metadata

import com.cineo.core.model.AppSettings
import com.cineo.core.model.MediaKind
import com.cineo.core.model.MetadataEnrichment
import com.cineo.core.model.StreamingService
import com.cineo.core.model.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Multi-source metadata enricher combining:
 * 1. Optional TMDB API (user API key in Settings) — HD backdrops, cast, trailers, ratings
 * 2. Optional OMDb API (user API key in Settings) — IMDb ratings & plot
 * 3. Free KEYLESS TVMaze API — TV Series artwork, ratings, genres, overview
 * 4. Free KEYLESS iTunes Search API — Movie artwork, year, genre, rating, trailer preview
 * Falls back gracefully to Xtream metadata when offline or unmatched.
 */
class FreeMetadataEnricher(
    private val httpClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build(),
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    suspend fun enrich(item: VodItem, settings: AppSettings): MetadataEnrichment? = withContext(Dispatchers.IO) {
        val sources = mutableListOf<MetadataEnrichment>()

        // 1. Keyed TMDB (highest visual quality if user configured a free TMDB key)
        if (settings.tmdbApiKey.isNotBlank()) {
            fetchTmdb(item, settings.tmdbApiKey.trim())?.let(sources::add)
        }

        // 2. Free keyless sources (zero signup required!)
        if (item.kind == MediaKind.SERIES && settings.enableTvMazeEnrichment) {
            fetchTvMaze(item)?.let(sources::add)
        }
        if (item.kind == MediaKind.MOVIE && settings.enableItunesEnrichment) {
            fetchItunesMovie(item)?.let(sources::add)
        }

        // 3. Optional OMDb (fills missing IMDb rating/plot/certification)
        if (settings.omdbApiKey.isNotBlank()) {
            fetchOmdb(item, settings.omdbApiKey.trim())?.let(sources::add)
        }

        if (sources.isEmpty()) return@withContext null

        val primarySource = sources.joinToString(" + ") { it.source }
        MetadataEnrichment(
            mergeKey = item.mergeKey,
            source = primarySource,
            title = sources.firstNotNullOfOrNull { it.title },
            overview = sources.firstNotNullOfOrNull { it.overview?.takeIf(String::isNotBlank) },
            posterUrl = sources.firstNotNullOfOrNull { it.posterUrl?.takeIf(String::isNotBlank) },
            backdropUrl = sources.firstNotNullOfOrNull { it.backdropUrl?.takeIf(String::isNotBlank) },
            rating = sources.firstNotNullOfOrNull { it.rating },
            ratingSource = sources.firstNotNullOfOrNull { it.ratingSource },
            genres = sources.firstOrNull { it.genres.isNotEmpty() }?.genres.orEmpty(),
            cast = sources.firstOrNull { it.cast.isNotEmpty() }?.cast.orEmpty(),
            contentRating = sources.firstNotNullOfOrNull { it.contentRating.takeIf(String::isNotBlank) }.orEmpty(),
            year = sources.firstNotNullOfOrNull { it.year },
            durationMinutes = sources.firstNotNullOfOrNull { it.durationMinutes },
            trailerUrl = sources.firstNotNullOfOrNull { it.trailerUrl?.takeIf(String::isNotBlank) },
        )
    }

    /**
     * Free & keyless TVMaze API — great for series posters, ratings, summaries, and genres.
     */
    private fun fetchTvMaze(item: VodItem): MetadataEnrichment? {
        val url = "https://api.tvmaze.com/search/shows".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("q", item.cleanTitle)
            ?.build()?.toString() ?: return null

        val body = getStringOrNull(url) ?: return null
        val arr = runCatching { json.parseToJsonElement(body).jsonArray }.getOrNull() ?: return null
        val best = arr.firstOrNull()?.jsonObjectOrNull()?.get("show")?.jsonObjectOrNull() ?: return null

        val imageObj = best["image"]?.jsonObjectOrNull()
        val poster = imageObj?.get("original")?.asStringOrNull() ?: imageObj?.get("medium")?.asStringOrNull()
        val rawSummary = best["summary"]?.asStringOrNull().orEmpty()
        val cleanSummary = rawSummary.replace(Regex("<[^>]+>"), " ").replace(Regex("\\s{2,}"), " ").trim()
        val rating = best["rating"]?.jsonObjectOrNull()?.get("average")?.asDoubleOrNull()
        val genres = best["genres"]?.jsonArrayOrNull()?.mapNotNull { it.asStringOrNull() }.orEmpty()
        val premieredYear = best["premiered"]?.asStringOrNull()?.take(4)?.toIntOrNull()
        val runtime = best["averageRuntime"]?.asIntOrNull() ?: best["runtime"]?.asIntOrNull()
        // TVMaze show.search supplies portrait artwork only. The images endpoint can provide
        // separately classified landscape/background artwork without an API key.
        val landscape = best["id"]?.asIntOrNull()?.let { showId ->
            val imagesBody = getStringOrNull("https://api.tvmaze.com/shows/$showId/images")
            val images = runCatching { json.parseToJsonElement(imagesBody.orEmpty()).jsonArray }.getOrNull()
            images?.mapNotNull { it.jsonObjectOrNull() }
                ?.firstOrNull { it["type"]?.asStringOrNull().equals("background", ignoreCase = true) }
                ?.get("resolutions")?.jsonObjectOrNull()
                ?.get("original")?.jsonObjectOrNull()
                ?.get("url")?.asStringOrNull()
        }

        return MetadataEnrichment(
            mergeKey = item.mergeKey,
            source = "TVMaze",
            title = best["name"]?.asStringOrNull(),
            overview = cleanSummary.takeIf { it.isNotBlank() },
            posterUrl = poster,
            backdropUrl = landscape ?: poster,
            rating = rating,
            ratingSource = if (rating != null) "TVMaze" else null,
            genres = genres,
            year = premieredYear,
            durationMinutes = runtime,
        )
    }

    /**
     * Free & keyless Apple iTunes Search API — great for movie artwork, descriptions, genres, and previews.
     */
    private fun fetchItunesMovie(item: VodItem): MetadataEnrichment? {
        val url = "https://itunes.apple.com/search".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("term", item.cleanTitle)
            ?.addQueryParameter("media", "movie")
            ?.addQueryParameter("entity", "movie")
            ?.addQueryParameter("limit", "5")
            ?.build()?.toString() ?: return null

        val body = getStringOrNull(url) ?: return null
        val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArrayOrNull() }.getOrNull()
            ?: return null

        val best = results
            .mapNotNull { it.jsonObjectOrNull() }
            .firstOrNull { candidate ->
                val releaseYear = candidate["releaseDate"]?.asStringOrNull()?.take(4)?.toIntOrNull()
                val expectedYear = item.year
                expectedYear == null || releaseYear == null || kotlin.math.abs(releaseYear - expectedYear) <= 1
            }
            ?: results.firstOrNull()?.jsonObjectOrNull()
            ?: return null

        val art = best["artworkUrl100"]?.asStringOrNull()
            ?.replace("100x100bb", "600x900bb")
        val runtimeMin = best["trackTimeMillis"]?.asDoubleOrNull()?.div(60_000.0)?.toInt()
        val genre = best["primaryGenreName"]?.asStringOrNull()?.let { listOf(it) }.orEmpty()
        val releaseYear = best["releaseDate"]?.asStringOrNull()?.take(4)?.toIntOrNull()

        return MetadataEnrichment(
            mergeKey = item.mergeKey,
            source = "iTunes",
            title = best["trackName"]?.asStringOrNull(),
            overview = best["longDescription"]?.asStringOrNull() ?: best["shortDescription"]?.asStringOrNull(),
            posterUrl = art,
            backdropUrl = art,
            genres = genre,
            contentRating = best["contentAdvisoryRating"]?.asStringOrNull().orEmpty(),
            year = releaseYear,
            durationMinutes = runtimeMin,
            trailerUrl = best["previewUrl"]?.asStringOrNull(),
        )
    }

    /**
     * Optional TMDB API enrichment (free developer key from themoviedb.org).
     */
    private fun fetchTmdb(item: VodItem, apiKey: String): MetadataEnrichment? {
        val type = if (item.kind == MediaKind.MOVIE) "movie" else "tv"
        val searchUrl = "https://api.themoviedb.org/3/search/$type".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("api_key", apiKey)
            ?.addQueryParameter("query", item.cleanTitle)
            ?.apply {
                item.year?.let {
                    addQueryParameter(if (item.kind == MediaKind.MOVIE) "year" else "first_air_date_year", it.toString())
                }
            }
            ?.build()?.toString() ?: return null

        val body = getStringOrNull(searchUrl) ?: return null
        val first = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArrayOrNull()?.firstOrNull()?.jsonObjectOrNull() }
            .getOrNull() ?: return null

        val id = first["id"]?.asIntOrNull()
        val posterPath = first["poster_path"]?.asStringOrNull()
        val backdropPath = first["backdrop_path"]?.asStringOrNull()
        val rating = first["vote_average"]?.asDoubleOrNull()?.takeIf { it > 0.0 }
        val overview = first["overview"]?.asStringOrNull()
        val dateStr = first["release_date"]?.asStringOrNull() ?: first["first_air_date"]?.asStringOrNull()
        val year = dateStr?.take(4)?.toIntOrNull()

        var castList: List<String> = emptyList()
        var trailer: String? = null
        var genres: List<String> = emptyList()
        var runtimeMin: Int? = null

        if (id != null) {
            val detailUrl = "https://api.themoviedb.org/3/$type/$id".toHttpUrlOrNull()
                ?.newBuilder()
                ?.addQueryParameter("api_key", apiKey)
                ?.addQueryParameter("append_to_response", "credits,videos")
                ?.build()?.toString()
            detailUrl?.let(::getStringOrNull)?.let { detailBody ->
                runCatching { json.parseToJsonElement(detailBody).jsonObject }.getOrNull()?.let { detail ->
                    genres = detail["genres"]?.jsonArrayOrNull()
                        ?.mapNotNull { it.jsonObjectOrNull()?.get("name")?.asStringOrNull() }
                        .orEmpty()
                    runtimeMin = detail["runtime"]?.asIntOrNull()
                    castList = detail["credits"]?.jsonObjectOrNull()?.get("cast")?.jsonArrayOrNull()
                        ?.take(6)
                        ?.mapNotNull { it.jsonObjectOrNull()?.get("name")?.asStringOrNull() }
                        .orEmpty()
                    trailer = detail["videos"]?.jsonObjectOrNull()?.get("results")?.jsonArrayOrNull()
                        ?.mapNotNull { it.jsonObjectOrNull() }
                        ?.firstOrNull {
                            it["site"]?.asStringOrNull().equals("YouTube", ignoreCase = true) &&
                                it["type"]?.asStringOrNull().equals("Trailer", ignoreCase = true)
                        }
                        ?.get("key")?.asStringOrNull()
                        ?.let { "https://www.youtube.com/watch?v=$it" }
                }
            }
        }

        return MetadataEnrichment(
            mergeKey = item.mergeKey,
            source = "TMDB",
            title = first["title"]?.asStringOrNull() ?: first["name"]?.asStringOrNull(),
            overview = overview?.takeIf { it.isNotBlank() },
            posterUrl = posterPath?.let { "https://image.tmdb.org/t/p/w500$it" },
            backdropUrl = backdropPath?.let { "https://image.tmdb.org/t/p/w1280$it" },
            rating = rating,
            ratingSource = if (rating != null) "TMDB" else null,
            genres = genres,
            cast = castList,
            year = year,
            durationMinutes = runtimeMin,
            trailerUrl = trailer,
        )
    }

    /**
     * Fetches popular titles currently streaming on a given service (Netflix, Prime, Max, Disney+, etc.)
     * via TMDB Discover API (requires user's free TMDB API key).
     */
    suspend fun fetchTmdbWatchProviderTitles(
        service: StreamingService,
        apiKey: String,
        region: String = "US",
        pages: Int = 2,
    ): Set<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext emptySet()
        val titles = linkedSetOf<String>()
        for (type in listOf("movie", "tv")) {
            for (page in 1..pages) {
                val url = "https://api.themoviedb.org/3/discover/$type".toHttpUrlOrNull()
                    ?.newBuilder()
                    ?.addQueryParameter("api_key", key)
                    ?.addQueryParameter("watch_region", region)
                    ?.addQueryParameter("with_watch_providers", service.tmdbProviderId.toString())
                    ?.addQueryParameter("sort_by", "popularity.desc")
                    ?.addQueryParameter("page", page.toString())
                    ?.build()?.toString() ?: continue
                val body = getStringOrNull(url) ?: continue
                val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArrayOrNull() }.getOrNull() ?: continue
                results.forEach { el ->
                    val obj = el.jsonObjectOrNull() ?: return@forEach
                    val name = obj["title"]?.asStringOrNull() ?: obj["name"]?.asStringOrNull()
                    if (!name.isNullOrBlank()) titles.add(name.trim().lowercase())
                }
            }
        }
        titles
    }

    /**
     * Fetches TMDB Trending titles (movies + TV) to cross-match against local Xtream catalog.
     */
    suspend fun fetchTmdbTrendingTitles(apiKey: String): Set<String> = withContext(Dispatchers.IO) {
        val key = apiKey.trim()
        if (key.isBlank()) return@withContext emptySet()
        val url = "https://api.themoviedb.org/3/trending/all/week".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("api_key", key)
            ?.build()?.toString() ?: return@withContext emptySet()
        val body = getStringOrNull(url) ?: return@withContext emptySet()
        val results = runCatching { json.parseToJsonElement(body).jsonObject["results"]?.jsonArrayOrNull() }.getOrNull()
            ?: return@withContext emptySet()
        results.mapNotNull { el ->
            val obj = el.jsonObjectOrNull() ?: return@mapNotNull null
            (obj["title"]?.asStringOrNull() ?: obj["name"]?.asStringOrNull())?.trim()?.lowercase()
        }.toSet()
    }

    /**
     * Optional OMDb API enrichment (free key from omdbapi.com).
     */
    private fun fetchOmdb(item: VodItem, apiKey: String): MetadataEnrichment? {
        val url = "https://www.omdbapi.com/".toHttpUrlOrNull()
            ?.newBuilder()
            ?.addQueryParameter("apikey", apiKey)
            ?.addQueryParameter("t", item.cleanTitle)
            ?.addQueryParameter("type", if (item.kind == MediaKind.MOVIE) "movie" else "series")
            ?.apply { item.year?.let { addQueryParameter("y", it.toString()) } }
            ?.build()?.toString() ?: return null

        val body = getStringOrNull(url) ?: return null
        val obj = runCatching { json.parseToJsonElement(body).jsonObject }.getOrNull() ?: return null
        if (obj["Response"]?.asStringOrNull() != "True") return null

        val imdbRating = obj["imdbRating"]?.asStringOrNull()?.toDoubleOrNull()
        val poster = obj["Poster"]?.asStringOrNull()?.takeIf { it.startsWith("http") }
        val plot = obj["Plot"]?.asStringOrNull()?.takeIf { it != "N/A" }
        val genres = obj["Genre"]?.asStringOrNull()?.takeIf { it != "N/A" }
            ?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val cast = obj["Actors"]?.asStringOrNull()?.takeIf { it != "N/A" }
            ?.split(',')?.map { it.trim() }?.filter { it.isNotBlank() }.orEmpty()
        val rated = obj["Rated"]?.asStringOrNull()?.takeIf { it != "N/A" }.orEmpty()
        val runtime = obj["Runtime"]?.asStringOrNull()?.substringBefore(' ')?.toIntOrNull()

        return MetadataEnrichment(
            mergeKey = item.mergeKey,
            source = "OMDb",
            overview = plot,
            posterUrl = poster,
            rating = imdbRating,
            ratingSource = if (imdbRating != null) "IMDb" else null,
            genres = genres,
            cast = cast,
            contentRating = rated,
            durationMinutes = runtime,
        )
    }

    private fun getStringOrNull(url: String): String? {
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", "MonkeyballzTV-Android-VOD/1.0")
            .build()
        return runCatching {
            httpClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }
}

private fun JsonElement.jsonObjectOrNull(): JsonObject? = this as? JsonObject
private fun JsonElement.jsonArrayOrNull(): JsonArray? = this as? JsonArray
private fun JsonElement.asStringOrNull(): String? = (this as? JsonPrimitive)?.contentOrNull?.takeIf { it != "null" }
private fun JsonElement.asIntOrNull(): Int? = (this as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }
private fun JsonElement.asDoubleOrNull(): Double? = (this as? JsonPrimitive)?.let { it.doubleOrNull ?: it.contentOrNull?.toDoubleOrNull() }
