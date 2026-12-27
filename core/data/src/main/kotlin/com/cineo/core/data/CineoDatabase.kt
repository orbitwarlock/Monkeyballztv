package com.cineo.core.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.cineo.core.model.MediaKind
import com.cineo.core.model.MetadataEnrichment
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.model.WatchProgress
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Lightweight zero-KSP SQLite storage for playlists, VOD catalog, episodes,
 * watch progress, watchlist, and cached free-API metadata enrichments.
 */
class CineoDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists (id TEXT PRIMARY KEY, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY, playlist_id TEXT NOT NULL, kind TEXT NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE vod_items (id TEXT PRIMARY KEY, playlist_id TEXT NOT NULL, kind TEXT NOT NULL, merge_key TEXT NOT NULL, clean_title TEXT NOT NULL, added_at INTEGER NOT NULL, rating REAL NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_vod_playlist ON vod_items(playlist_id, kind)")
        db.execSQL("CREATE INDEX idx_vod_merge ON vod_items(merge_key)")
        db.execSQL("CREATE TABLE episodes (id TEXT PRIMARY KEY, series_item_id TEXT NOT NULL, season_num INTEGER NOT NULL, ep_num INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_ep_series ON episodes(series_item_id)")
        db.execSQL("CREATE TABLE watch_progress (media_key TEXT PRIMARY KEY, item_id TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE watchlist (merge_key TEXT PRIMARY KEY, added_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE enrichments (merge_key TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    fun getPlaylists(): List<PlaylistAccount> = readList("SELECT payload FROM playlists") { json.decodeFromString(it) }

    fun upsertPlaylist(account: PlaylistAccount) {
        val cv = ContentValues().apply {
            put("id", account.id)
            put("payload", json.encodeToString(account))
        }
        writableDatabase.insertWithOnConflict("playlists", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun deletePlaylist(playlistId: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("episodes", "series_item_id IN (SELECT id FROM vod_items WHERE playlist_id = ?)", arrayOf(playlistId))
            db.delete("watch_progress", "item_id IN (SELECT id FROM vod_items WHERE playlist_id = ?)", arrayOf(playlistId))
            // Remove saved keys and metadata only if no other playlist owns the same movie/show.
            db.execSQL("DELETE FROM watchlist WHERE merge_key IN (SELECT merge_key FROM vod_items WHERE playlist_id = ?) AND merge_key NOT IN (SELECT merge_key FROM vod_items WHERE playlist_id <> ?)", arrayOf(playlistId, playlistId))
            db.execSQL("DELETE FROM enrichments WHERE merge_key IN (SELECT merge_key FROM vod_items WHERE playlist_id = ?) AND merge_key NOT IN (SELECT merge_key FROM vod_items WHERE playlist_id <> ?)", arrayOf(playlistId, playlistId))
            db.delete("playlists", "id = ?", arrayOf(playlistId))
            db.delete("categories", "playlist_id = ?", arrayOf(playlistId))
            db.delete("vod_items", "playlist_id = ?", arrayOf(playlistId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun replacePlaylistCatalog(
        account: PlaylistAccount,
        categories: List<VodCategory>,
        items: List<VodItem>,
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            upsertPlaylist(account)
            db.delete("categories", "playlist_id = ?", arrayOf(account.id))
            db.delete("vod_items", "playlist_id = ?", arrayOf(account.id))

            categories.forEach { cat ->
                val cv = ContentValues().apply {
                    put("id", cat.id)
                    put("playlist_id", cat.playlistId)
                    put("kind", cat.kind.name)
                    put("payload", json.encodeToString(cat))
                }
                db.insertWithOnConflict("categories", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            items.forEach { item ->
                val cv = ContentValues().apply {
                    put("id", item.id)
                    put("playlist_id", item.playlistId)
                    put("kind", item.kind.name)
                    put("merge_key", item.mergeKey)
                    put("clean_title", item.cleanTitle.lowercase())
                    put("added_at", item.addedAt)
                    put("rating", item.rating ?: 0.0)
                    put("payload", json.encodeToString(item))
                }
                db.insertWithOnConflict("vod_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun upsertVodItem(item: VodItem) {
        val cv = ContentValues().apply {
            put("id", item.id)
            put("playlist_id", item.playlistId)
            put("kind", item.kind.name)
            put("merge_key", item.mergeKey)
            put("clean_title", item.cleanTitle.lowercase())
            put("added_at", item.addedAt)
            put("rating", item.rating ?: 0.0)
            put("payload", json.encodeToString(item))
        }
        writableDatabase.insertWithOnConflict("vod_items", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getCategories(playlistId: String? = null, kind: MediaKind? = null): List<VodCategory> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (playlistId != null) {
            clauses.add("playlist_id = ?")
            args.add(playlistId)
        }
        if (kind != null) {
            clauses.add("kind = ?")
            args.add(kind.name)
        }
        val where = if (clauses.isEmpty()) "" else " WHERE ${clauses.joinToString(" AND ")}"
        return readList("SELECT payload FROM categories$where", args.toTypedArray()) { json.decodeFromString(it) }
    }

    fun getVodItems(playlistId: String? = null): List<VodItem> {
        return if (playlistId == null) {
            readList("SELECT payload FROM vod_items ORDER BY added_at DESC") { json.decodeFromString(it) }
        } else {
            readList("SELECT payload FROM vod_items WHERE playlist_id = ? ORDER BY added_at DESC", arrayOf(playlistId)) {
                json.decodeFromString(it)
            }
        }
    }

    fun getEpisodes(seriesItemId: String): List<VodEpisode> =
        readList(
            "SELECT payload FROM episodes WHERE series_item_id = ? ORDER BY season_num ASC, ep_num ASC",
            arrayOf(seriesItemId),
        ) { json.decodeFromString(it) }

    fun replaceEpisodes(seriesItemId: String, episodes: List<VodEpisode>) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("episodes", "series_item_id = ?", arrayOf(seriesItemId))
            episodes.forEach { ep ->
                val cv = ContentValues().apply {
                    put("id", ep.id)
                    put("series_item_id", seriesItemId)
                    put("season_num", ep.seasonNumber)
                    put("ep_num", ep.episodeNumber)
                    put("payload", json.encodeToString(ep))
                }
                db.insertWithOnConflict("episodes", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun getProgressList(): List<WatchProgress> =
        readList("SELECT payload FROM watch_progress ORDER BY updated_at DESC") { json.decodeFromString(it) }

    fun upsertProgress(progress: WatchProgress) {
        val cv = ContentValues().apply {
            put("media_key", progress.mediaKey)
            put("item_id", progress.itemId)
            put("updated_at", progress.updatedAt)
            put("payload", json.encodeToString(progress))
        }
        writableDatabase.insertWithOnConflict("watch_progress", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    fun getWatchlistKeys(): Set<String> {
        val result = linkedSetOf<String>()
        readableDatabase.rawQuery("SELECT merge_key FROM watchlist ORDER BY added_at DESC", null).use { cursor ->
            while (cursor.moveToNext()) result.add(cursor.getString(0))
        }
        return result
    }

    fun setInWatchlist(mergeKey: String, added: Boolean) {
        if (added) {
            val cv = ContentValues().apply {
                put("merge_key", mergeKey)
                put("added_at", System.currentTimeMillis())
            }
            writableDatabase.insertWithOnConflict("watchlist", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
        } else {
            writableDatabase.delete("watchlist", "merge_key = ?", arrayOf(mergeKey))
        }
    }

    fun getEnrichment(mergeKey: String): MetadataEnrichment? {
        readableDatabase.rawQuery("SELECT payload FROM enrichments WHERE merge_key = ?", arrayOf(mergeKey)).use { cursor ->
            return if (cursor.moveToFirst()) runCatching { json.decodeFromString<MetadataEnrichment>(cursor.getString(0)) }.getOrNull() else null
        }
    }

    fun getAllEnrichments(): Map<String, MetadataEnrichment> {
        val map = mutableMapOf<String, MetadataEnrichment>()
        readableDatabase.rawQuery("SELECT merge_key, payload FROM enrichments", null).use { cursor ->
            while (cursor.moveToNext()) {
                val key = cursor.getString(0)
                runCatching { json.decodeFromString<MetadataEnrichment>(cursor.getString(1)) }.getOrNull()?.let {
                    map[key] = it
                }
            }
        }
        return map
    }

    fun upsertEnrichment(enrichment: MetadataEnrichment) {
        val cv = ContentValues().apply {
            put("merge_key", enrichment.mergeKey)
            put("updated_at", enrichment.updatedAt)
            put("payload", json.encodeToString(enrichment))
        }
        writableDatabase.insertWithOnConflict("enrichments", null, cv, SQLiteDatabase.CONFLICT_REPLACE)
    }

    private inline fun <T> readList(sql: String, args: Array<String>? = null, decode: (String) -> T): List<T> {
        val list = mutableListOf<T>()
        readableDatabase.rawQuery(sql, args).use { cursor ->
            while (cursor.moveToNext()) {
                runCatching { decode(cursor.getString(0)) }.getOrNull()?.let(list::add)
            }
        }
        return list
    }

    companion object {
        private const val DB_NAME = "cineo_vod.db"
        private const val DB_VERSION = 1
    }
}
