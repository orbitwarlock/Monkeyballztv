package com.cineo.core.xtream

import com.cineo.core.model.MediaKind
import com.cineo.core.model.PlaylistAccount
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XtreamClientTest {
    private val account = PlaylistAccount(
        id = "test-playlist", name = "Test IPTV", serverUrl = "http://example.test:8080",
        username = "user", password = "pass"
    )

    private fun api(handler: (String, String?) -> Pair<Int, String>): XtreamClient {
        val fake = OkHttpClient.Builder().addInterceptor { chain ->
            val action = chain.request().url.queryParameter("action") ?: "auth"
            val categoryId = chain.request().url.queryParameter("category_id")
            val (code, body) = handler(action, categoryId)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(code).message(if (code == 200) "OK" else "Forbidden")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        return XtreamClient(fake)
    }

    private fun defaultResponse(action: String): String = when (action) {
        "auth" -> """{"user_info":{"auth":"1","status":"Active","max_connections":"2","active_cons":0}}"""
        "get_vod_categories" -> """[{"category_id":"11","category_name":"Movies"}]"""
        "get_series_categories" -> "[]"
        "get_series" -> """[{"series_id":"44","name":"Example Series","category_id":"2"}]"""
        else -> "[]"
    }

    @Test fun movieCategoryFallbackRestoresMovieCatalog() = runBlocking {
        val api = api { action, category ->
            200 to when {
                action == "get_vod_streams" && category == "11" ->
                    """{"data":{"movies":[{"vod_id":"123","title":"EN | A Great Film (2025) [4K]","container_extension":"mkv","category_id":"11"}]}}"""
                else -> defaultResponse(action)
            }
        }
        val result = api.syncVodCatalog(account)
        assertTrue(result.moviesFetched)
        assertEquals(1, result.account.movieCount)
        assertEquals(1, result.account.seriesCount)
        assertEquals("A Great Film", result.items.first { it.kind == MediaKind.MOVIE }.cleanTitle)
        assertTrue(result.items.first { it.kind == MediaKind.MOVIE }.streamUrl.endsWith("/movie/user/pass/123.mkv"))
    }

    @Test fun movieEndpointFailureDoesNotPretendMoviesAreEmpty() = runBlocking {
        val api = api { action, _ ->
            if (action == "get_vod_streams") 403 to "blocked"
            else 200 to defaultResponse(action)
        }
        val result = api.syncVodCatalog(account)
        assertFalse(result.moviesFetched)
        assertEquals(1, result.account.seriesCount)
        assertTrue(result.movieWarning.orEmpty().contains("Movies unavailable"))
    }

    @Test fun normalMovieArrayLoads() = runBlocking {
        val api = api { action, _ ->
            200 to if (action == "get_vod_streams")
                """[{"stream_id":123,"name":"Action Film (2024)","container_extension":"mp4"}]"""
            else defaultResponse(action)
        }
        val result = api.syncVodCatalog(account)
        assertEquals(1, result.account.movieCount)
        assertTrue(result.movieWarning == null)
    }
}
