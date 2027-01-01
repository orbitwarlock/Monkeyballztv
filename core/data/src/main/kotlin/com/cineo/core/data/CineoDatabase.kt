package com.cineo.core.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.cineo.core.model.LanguagePreference
import com.cineo.core.model.MediaKind
import com.cineo.core.model.MetadataEnrichment
import com.cineo.core.model.PlaylistAccount
import com.cineo.core.model.StreamingService
import com.cineo.core.model.TitleCleaner
import com.cineo.core.model.VodCategory
import com.cineo.core.model.VodEpisode
import com.cineo.core.model.VodItem
import com.cineo.core.model.VodSourceOption
import com.cineo.core.model.WatchProgress
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Compact relational SQLite storage (v4) for massive Xtream catalogs (50,000-150,000+ titles).
 * Uses WAL mode, FTS4 full-text search index, typed indexed columns, targeted enrichment lookup,
 * compiled batch inserts, language priority ordering, and lazy pagination.
 */
class CineoDatabase(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        // WAL mode lets search/browse reads run concurrently with streaming Xtream sync writes.
        runCatching { db.enableWriteAheadLogging() }
        runCatching { db.execSQL("PRAGMA synchronous = NORMAL") }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE playlists (id TEXT PRIMARY KEY, payload TEXT NOT NULL)")
        db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY, playlist_id TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, clean_name TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_cat_playlist ON categories(playlist_id, kind)")
        createVodTable(db)
        createFtsTable(db)
        db.execSQL("CREATE TABLE episodes (id TEXT PRIMARY KEY, series_item_id TEXT NOT NULL, season_num INTEGER NOT NULL, ep_num INTEGER NOT NULL, payload TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_ep_series ON episodes(series_item_id)")
        db.execSQL("CREATE TABLE watch_progress (media_key TEXT PRIMARY KEY, item_id TEXT NOT NULL, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
        createProgressIndex(db)
        db.execSQL("CREATE TABLE watchlist (merge_key TEXT PRIMARY KEY, added_at INTEGER NOT NULL)")
        db.execSQL("CREATE TABLE enrichments (merge_key TEXT PRIMARY KEY, updated_at INTEGER NOT NULL, payload TEXT NOT NULL)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("DROP TABLE IF EXISTS categories")
            db.execSQL("DROP TABLE IF EXISTS vod_items")
            db.execSQL("CREATE TABLE categories (id TEXT PRIMARY KEY, playlist_id TEXT NOT NULL, kind TEXT NOT NULL, name TEXT NOT NULL, clean_name TEXT NOT NULL)")
            db.execSQL("CREATE INDEX idx_cat_playlist ON categories(playlist_id, kind)")
            createVodTable(db)
        } else if (oldVersion < 3) {
            runCatching { db.execSQL("ALTER TABLE vod_items ADD COLUMN lang_code TEXT NOT NULL DEFAULT 'OTHER'") }
            runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_vod_lang ON vod_items(lang_code)") }
        }
        if (oldVersion < 4) {
            runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_vod_kind_lang_added ON vod_items(kind, lang_code, added_at DESC)") }
            runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_vod_kind_lang_rating ON vod_items(kind, lang_code, rating DESC)") }
            runCatching { db.execSQL("CREATE INDEX IF NOT EXISTS idx_vod_cat_kind ON vod_items(kind, cat_name)") }
            runCatching {
                createFtsTable(db)
                rebuildFtsIndex(db)
            }
        }
        if (oldVersion < 5) createProgressIndex(db)
    }

    private fun createProgressIndex(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX idx_progress_item_time ON watch_progress(item_id, updated_at DESC)")
    }

    private fun createFtsTable(db: SQLiteDatabase) {
        // FTS4 is supported on all Android API 24+ SQLite builds (unlike FTS5 which can be absent on older OEM TV boxes).
        db.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS vod_fts USING fts4(
                content='vod_items',
                clean_title,
                raw_title,
                genres,
                cast_csv
            )
            """.trimIndent(),
        )
    }

    fun rebuildFtsIndex(db: SQLiteDatabase = writableDatabase) {
        runCatching {
            db.execSQL("INSERT INTO vod_fts(vod_fts) VALUES('rebuild')")
        }
    }

    private fun createVodTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE vod_items (
                id TEXT PRIMARY KEY,
                remote_id TEXT NOT NULL,
                playlist_id TEXT NOT NULL,
                playlist_name TEXT NOT NULL,
                kind TEXT NOT NULL,
                raw_title TEXT NOT NULL,
                clean_title TEXT NOT NULL,
                clean_title_lc TEXT NOT NULL,
                year INTEGER,
                cat_id TEXT NOT NULL,
                cat_name TEXT NOT NULL,
                poster_url TEXT,
                backdrop_url TEXT,
                rating REAL,
                rating_source TEXT,
                genres TEXT NOT NULL,
                overview TEXT NOT NULL,
                cast_csv TEXT NOT NULL,
                director TEXT NOT NULL,
                duration_min INTEGER,
                content_rating TEXT NOT NULL,
                trailer_url TEXT,
                quality_tag TEXT NOT NULL,
                lang_code TEXT NOT NULL DEFAULT 'OTHER',
                ext TEXT NOT NULL,
                stream_url TEXT NOT NULL,
                added_at INTEGER NOT NULL,
                is_new INTEGER NOT NULL,
                season_count INTEGER NOT NULL,
                metadata_source TEXT NOT NULL,
                accent_hex INTEGER NOT NULL,
                secondary_accent_hex INTEGER NOT NULL,
                merge_key TEXT NOT NULL
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_vod_playlist_kind ON vod_items(playlist_id, kind)")
        db.execSQL("CREATE INDEX idx_vod_kind_rating ON vod_items(kind, rating DESC)")
        db.execSQL("CREATE INDEX idx_vod_kind_added ON vod_items(kind, added_at DESC)")
        db.execSQL("CREATE INDEX idx_vod_merge ON vod_items(merge_key)")
        db.execSQL("CREATE INDEX idx_vod_title ON vod_items(clean_title_lc)")
        db.execSQL("CREATE INDEX idx_vod_cat ON vod_items(cat_name)")
        db.execSQL("CREATE INDEX idx_vod_lang ON vod_items(lang_code)")
        db.execSQL("CREATE INDEX idx_vod_kind_lang_added ON vod_items(kind, lang_code, added_at DESC)")
        db.execSQL("CREATE INDEX idx_vod_kind_lang_rating ON vod_items(kind, lang_code, rating DESC)")
        db.execSQL("CREATE INDEX idx_vod_cat_kind ON vod_items(kind, cat_name)")
    }

    fun getPlaylists(): List<PlaylistAccount> = readJsonList("SELECT payload FROM playlists") { json.decodeFromString(it) }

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
            db.delete("playlists", "id = ?", arrayOf(playlistId))
            db.delete("categories", "playlist_id = ?", arrayOf(playlistId))
            db.delete("vod_items", "playlist_id = ?", arrayOf(playlistId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        rebuildFtsIndex(db)
    }

    fun clearPlaylistKind(playlistId: String, kind: MediaKind) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("categories", "playlist_id = ? AND kind = ?", arrayOf(playlistId, kind.name))
            db.delete("vod_items", "playlist_id = ? AND kind = ?", arrayOf(playlistId, kind.name))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun clearPlaylistCatalog(account: PlaylistAccount) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            upsertPlaylist(account)
            db.delete("categories", "playlist_id = ?", arrayOf(account.id))
            db.delete("vod_items", "playlist_id = ?", arrayOf(account.id))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun insertCategoriesBatch(categories: List<VodCategory>) {
        if (categories.isEmpty()) return
        val db = writableDatabase
        val stmt = db.compileStatement(
            "INSERT OR REPLACE INTO categories (id, playlist_id, kind, name, clean_name) VALUES (?, ?, ?, ?, ?)",
        )
        db.beginTransaction()
        try {
            categories.forEach { cat ->
                stmt.clearBindings()
                stmt.bindString(1, cat.id)
                stmt.bindString(2, cat.playlistId)
                stmt.bindString(3, cat.kind.name)
                stmt.bindString(4, cat.name)
                stmt.bindString(5, cat.cleanName)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            stmt.close()
        }
    }

    fun insertVodItemsBatch(items: List<VodItem>) {
        if (items.isEmpty()) return
        val db = writableDatabase
        val stmt = db.compileStatement(
            """
            INSERT OR REPLACE INTO vod_items (
                id, remote_id, playlist_id, playlist_name, kind, raw_title, clean_title, clean_title_lc,
                year, cat_id, cat_name, poster_url, backdrop_url, rating, rating_source, genres,
                overview, cast_csv, director, duration_min, content_rating, trailer_url, quality_tag,
                lang_code, ext, stream_url, added_at, is_new, season_count, metadata_source, accent_hex,
                secondary_accent_hex, merge_key
            ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """.trimIndent(),
        )
        db.beginTransaction()
        try {
            items.forEach { item ->
                val detectedLang = if (item.languageCode != "OTHER") item.languageCode else TitleCleaner.detectLanguage(item.rawTitle, item.categoryName)
                stmt.clearBindings()
                stmt.bindString(1, item.id)
                stmt.bindString(2, item.remoteId)
                stmt.bindString(3, item.playlistId)
                stmt.bindString(4, item.playlistName)
                stmt.bindString(5, item.kind.name)
                stmt.bindString(6, item.rawTitle)
                stmt.bindString(7, item.cleanTitle)
                stmt.bindString(8, item.cleanTitle.lowercase())
                if (item.year != null) stmt.bindLong(9, item.year!!.toLong()) else stmt.bindNull(9)
                stmt.bindString(10, item.categoryId)
                stmt.bindString(11, item.categoryName)
                if (item.posterUrl != null) stmt.bindString(12, item.posterUrl!!) else stmt.bindNull(12)
                if (item.backdropUrl != null) stmt.bindString(13, item.backdropUrl!!) else stmt.bindNull(13)
                if (item.rating != null) stmt.bindDouble(14, item.rating!!) else stmt.bindNull(14)
                if (item.ratingSource != null) stmt.bindString(15, item.ratingSource!!) else stmt.bindNull(15)
                stmt.bindString(16, item.genres.joinToString("\u001F"))
                stmt.bindString(17, item.overview)
                stmt.bindString(18, item.cast.joinToString("\u001F"))
                stmt.bindString(19, item.director)
                if (item.durationMinutes != null) stmt.bindLong(20, item.durationMinutes!!.toLong()) else stmt.bindNull(20)
                stmt.bindString(21, item.contentRating)
                if (item.trailerUrl != null) stmt.bindString(22, item.trailerUrl!!) else stmt.bindNull(22)
                stmt.bindString(23, item.qualityTag)
                stmt.bindString(24, detectedLang)
                stmt.bindString(25, item.containerExtension)
                stmt.bindString(26, item.streamUrl)
                stmt.bindLong(27, item.addedAt)
                stmt.bindLong(28, if (item.isNew) 1L else 0L)
                stmt.bindLong(29, item.seasonCount.toLong())
                stmt.bindString(30, item.metadataSource)
                stmt.bindLong(31, item.accentHex)
                stmt.bindLong(32, item.secondaryAccentHex)
                stmt.bindString(33, item.mergeKey)
                stmt.executeInsert()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            stmt.close()
        }
    }

    fun replacePlaylistCatalog(
        account: PlaylistAccount,
        categories: List<VodCategory>,
        items: List<VodItem>,
    ) {
        clearPlaylistCatalog(account)
        insertCategoriesBatch(categories)
        insertVodItemsBatch(items)
        rebuildFtsIndex()
    }

    fun upsertVodItem(item: VodItem) {
        insertVodItemsBatch(listOf(item))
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
        val list = mutableListOf<VodCategory>()
        runCatching {
            readableDatabase.rawQuery(
                "SELECT id, playlist_id, kind, name, clean_name FROM categories$where LIMIT 300",
                args.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    list.add(
                        VodCategory(
                            id = c.getString(0),
                            playlistId = c.getString(1),
                            kind = MediaKind.valueOf(c.getString(2)),
                            name = c.getString(3),
                            cleanName = c.getString(4),
                        ),
                    )
                }
            }
        }
        return list
    }

    fun countItems(playlistId: String? = null, kind: MediaKind? = null): Int {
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
        return runCatching {
            readableDatabase.rawQuery("SELECT COUNT(*) FROM vod_items$where", args.toTypedArray()).use { c ->
                if (c.moveToFirst()) c.getInt(0) else 0
            }
        }.getOrDefault(0)
    }

    fun getVodItems(
        playlistId: String? = null,
        kind: MediaKind? = null,
        categoryName: String? = null,
        searchQuery: String? = null,
        languagePreference: LanguagePreference = LanguagePreference.EN_THEN_ES,
        orderBy: String = "added_at DESC",
        limit: Int = 250,
        offset: Int = 0,
        hiddenCategories: Set<String> = emptySet(),
        hideAdult: Boolean = false,
    ): List<VodItem> {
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
        if (!categoryName.isNullOrBlank() && categoryName != "All") {
            clauses.add("LOWER(cat_name) = ?")
            args.add(categoryName.lowercase())
        }
        if (hiddenCategories.isNotEmpty()) {
            val capped = hiddenCategories.take(60)
            val placeholders = capped.joinToString(",") { "?" }
            clauses.add("LOWER(cat_name) NOT IN ($placeholders)")
            args.addAll(capped.map { it.lowercase() })
        }
        if (hideAdult) {
            clauses.add("LOWER(cat_name) NOT LIKE '%xxx%' AND LOWER(cat_name) NOT LIKE '%adult%' AND LOWER(cat_name) NOT LIKE '%18+%' AND LOWER(cat_name) NOT LIKE '%porn%' AND LOWER(cat_name) NOT LIKE '%erotic%'")
        }
        val ftsMatch = buildFtsMatchQuery(searchQuery)
        if (ftsMatch != null) {
            clauses.add("rowid IN (SELECT docid FROM vod_fts WHERE vod_fts MATCH ?)")
            args.add(ftsMatch)
        } else if (!searchQuery.isNullOrBlank()) {
            val like = "%${searchQuery.trim().lowercase()}%"
            clauses.add("(clean_title_lc LIKE ? OR LOWER(raw_title) LIKE ? OR LOWER(genres) LIKE ? OR LOWER(cast_csv) LIKE ?)")
            args.add(like); args.add(like); args.add(like); args.add(like)
        }
        if (languagePreference.filterOnly && languagePreference.order.isNotEmpty()) {
            val placeholders = languagePreference.order.joinToString(",") { "?" }
            clauses.add("lang_code IN ($placeholders)")
            args.addAll(languagePreference.order)
        }
        val langOrderSql = if (languagePreference.order.isNotEmpty()) {
            val whenParts = languagePreference.order.mapIndexed { idx, code -> "WHEN '$code' THEN $idx" }.joinToString(" ")
            "CASE lang_code $whenParts WHEN 'OTHER' THEN ${languagePreference.order.size} ELSE ${languagePreference.order.size + 1} END ASC, "
        } else {
            ""
        }
        val where = if (clauses.isEmpty()) "" else " WHERE ${clauses.joinToString(" AND ")}"
        val offsetSql = if (offset > 0) " OFFSET $offset" else ""
        val sql = "SELECT $VOD_COLUMNS FROM vod_items$where ORDER BY $langOrderSql$orderBy LIMIT $limit$offsetSql"
        val items = queryItems(sql, args.toTypedArray())
        // Fallback to LIKE only if FTS returned nothing (e.g., index pending rebuild or mid-word query).
        if (items.isEmpty() && ftsMatch != null && !searchQuery.isNullOrBlank()) {
            val likeClauses = clauses.filterNot { it.startsWith("rowid IN") }.toMutableList()
            val likeArgs = args.filterNot { it == ftsMatch }.toMutableList()
            val like = "%${searchQuery.trim().lowercase()}%"
            likeClauses.add("(clean_title_lc LIKE ? OR LOWER(raw_title) LIKE ? OR LOWER(genres) LIKE ? OR LOWER(cast_csv) LIKE ?)")
            likeArgs.add(like); likeArgs.add(like); likeArgs.add(like); likeArgs.add(like)
            val likeWhere = " WHERE ${likeClauses.joinToString(" AND ")}"
            return queryItems("SELECT $VOD_COLUMNS FROM vod_items$likeWhere ORDER BY $langOrderSql$orderBy LIMIT $limit$offsetSql", likeArgs.toTypedArray())
        }
        return items
    }

    private fun buildFtsMatchQuery(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val tokens = raw.trim()
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .map { it.trim().lowercase() }
            .filter { it.length >= 2 }
        if (tokens.isEmpty()) return null
        return tokens.joinToString(" ") { "$it*" }
    }

    fun backfillLanguageCodesIfNeeded() {
        val pending = mutableListOf<Triple<String, String, String>>()
        runCatching {
            readableDatabase.rawQuery(
                "SELECT id, raw_title, cat_name FROM vod_items WHERE lang_code = 'OTHER' LIMIT 2000",
                null,
            ).use { c ->
                while (c.moveToNext()) pending.add(Triple(c.getString(0), c.getString(1), c.getString(2)))
            }
        }
        val updates = pending.mapNotNull { (id, raw, cat) ->
            val code = TitleCleaner.detectLanguage(raw, cat)
            if (code != "OTHER") id to code else null
        }
        if (updates.isEmpty()) return
        val db = writableDatabase
        val stmt = db.compileStatement("UPDATE vod_items SET lang_code = ? WHERE id = ?")
        db.beginTransaction()
        try {
            updates.forEach { (id, code) ->
                stmt.clearBindings()
                stmt.bindString(1, code)
                stmt.bindString(2, id)
                stmt.executeUpdateDelete()
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
            stmt.close()
        }
    }

    fun getVodItemById(id: String): VodItem? =
        queryItems("SELECT $VOD_COLUMNS FROM vod_items WHERE id = ? LIMIT 1", arrayOf(id)).firstOrNull()

    fun getVodItemsByIds(ids: Collection<String>): List<VodItem> {
        if (ids.isEmpty()) return emptyList()
        val placeholders = ids.joinToString(",") { "?" }
        return queryItems("SELECT $VOD_COLUMNS FROM vod_items WHERE id IN ($placeholders)", ids.toTypedArray())
    }

    fun getVodItemsByMergeKeys(keys: Collection<String>): List<VodItem> {
        if (keys.isEmpty()) return emptyList()
        val capped = keys.take(200)
        val placeholders = capped.joinToString(",") { "?" }
        return queryItems("SELECT $VOD_COLUMNS FROM vod_items WHERE merge_key IN ($placeholders)", capped.toTypedArray())
    }

    fun getSourcesForMergeKey(
        mergeKey: String,
        languagePreference: LanguagePreference = LanguagePreference.EN_THEN_ES,
    ): List<VodSourceOption> {
        val list = mutableListOf<VodSourceOption>()
        runCatching {
            readableDatabase.rawQuery(
                "SELECT playlist_id, playlist_name, remote_id, ext, stream_url, quality_tag, lang_code, raw_title FROM vod_items WHERE merge_key = ? LIMIT 30",
                arrayOf(mergeKey),
            ).use { c ->
                while (c.moveToNext()) {
                    list.add(
                        VodSourceOption(
                            playlistId = c.getString(0),
                            playlistName = c.getString(1),
                            streamId = c.getString(2),
                            containerExtension = c.getString(3),
                            streamUrl = c.getString(4),
                            qualityLabel = c.getString(5).ifBlank { "HD" },
                            languageCode = c.getString(6),
                            rawTitle = c.getString(7),
                        ),
                    )
                }
            }
        }
        return list
            .distinctBy { it.playlistId + ":" + it.streamId }
            .sortedWith(
                compareBy<VodSourceOption> { src ->
                    val idx = languagePreference.order.indexOf(src.languageCode)
                    when {
                        idx >= 0 -> idx
                        src.languageCode == "OTHER" -> languagePreference.order.size
                        else -> languagePreference.order.size + 1
                    }
                }.thenByDescending { TitleCleaner.qualityScore(it.qualityLabel) },
            )
    }

    fun countSourcesForMergeKeys(mergeKeys: Collection<String>): Map<String, Int> {
        if (mergeKeys.isEmpty()) return emptyMap()
        val result = mutableMapOf<String, Int>()
        val capped = mergeKeys.take(250)
        val placeholders = capped.joinToString(",") { "?" }
        runCatching {
            readableDatabase.rawQuery(
                "SELECT merge_key, COUNT(*) FROM vod_items WHERE merge_key IN ($placeholders) GROUP BY merge_key",
                capped.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) result[c.getString(0)] = c.getInt(1)
            }
        }
        return result
    }

    private fun queryItems(sql: String, args: Array<String>?): List<VodItem> {
        val list = mutableListOf<VodItem>()
        runCatching {
            readableDatabase.rawQuery(sql, args).use { c ->
                while (c.moveToNext()) list.add(cursorToVodItem(c))
            }
        }
        return list
    }

    private fun cursorToVodItem(c: Cursor): VodItem = VodItem(
        id = c.getString(0),
        remoteId = c.getString(1),
        playlistId = c.getString(2),
        playlistName = c.getString(3),
        kind = MediaKind.valueOf(c.getString(4)),
        rawTitle = c.getString(5),
        cleanTitle = c.getString(6),
        year = if (c.isNull(7)) null else c.getInt(7),
        categoryId = c.getString(8),
        categoryName = c.getString(9),
        posterUrl = if (c.isNull(10)) null else c.getString(10),
        backdropUrl = if (c.isNull(11)) null else c.getString(11),
        rating = if (c.isNull(12)) null else c.getDouble(12),
        ratingSource = if (c.isNull(13)) null else c.getString(13),
        genres = c.getString(14).takeIf { it.isNotBlank() }?.split('\u001F').orEmpty(),
        overview = c.getString(15),
        cast = c.getString(16).takeIf { it.isNotBlank() }?.split('\u001F').orEmpty(),
        director = c.getString(17),
        durationMinutes = if (c.isNull(18)) null else c.getInt(18),
        contentRating = c.getString(19),
        trailerUrl = if (c.isNull(20)) null else c.getString(20),
        qualityTag = c.getString(21),
        languageCode = c.getString(22),
        containerExtension = c.getString(23),
        streamUrl = c.getString(24),
        addedAt = c.getLong(25),
        isNew = c.getInt(26) == 1,
        seasonCount = c.getInt(27),
        metadataSource = c.getString(28),
        accentHex = c.getLong(29),
        secondaryAccentHex = c.getLong(30),
        canonicalMergeKey = c.getString(31),
    )

    fun getEpisodes(seriesItemId: String): List<VodEpisode> =
        readJsonList(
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

    fun getVodItemsByService(
        service: StreamingService,
        playlistId: String? = null,
        tmdbMatchedTitles: Set<String> = emptySet(),
        languagePreference: LanguagePreference = LanguagePreference.EN_THEN_ES,
        limit: Int = 200,
        hiddenCategories: Set<String> = emptySet(),
        hideAdult: Boolean = false,
    ): List<VodItem> {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<String>()
        if (playlistId != null) {
            clauses.add("playlist_id = ?")
            args.add(playlistId)
        }
        if (hiddenCategories.isNotEmpty()) {
            val capped = hiddenCategories.take(60)
            clauses.add("LOWER(cat_name) NOT IN (${capped.joinToString(",") { "?" }})")
            args.addAll(capped.map { it.lowercase() })
        }
        if (hideAdult) {
            clauses.add("LOWER(cat_name) NOT LIKE '%xxx%' AND LOWER(cat_name) NOT LIKE '%adult%' AND LOWER(cat_name) NOT LIKE '%18+%' AND LOWER(cat_name) NOT LIKE '%porn%' AND LOWER(cat_name) NOT LIKE '%erotic%'")
        }
        val orParts = mutableListOf<String>()
        service.keywords.forEach { kw ->
            val like = "%${kw.lowercase()}%"
            orParts.add("LOWER(cat_name) LIKE ?")
            args.add(like)
            orParts.add("LOWER(raw_title) LIKE ?")
            args.add(like)
        }
        if (tmdbMatchedTitles.isNotEmpty()) {
            val cappedTitles = tmdbMatchedTitles.take(120)
            orParts.add("clean_title_lc IN (${cappedTitles.joinToString(",") { "?" }})")
            args.addAll(cappedTitles.map { it.lowercase() })
        }
        if (orParts.isNotEmpty()) clauses.add("(${orParts.joinToString(" OR ")})")
        val langOrderSql = if (languagePreference.order.isNotEmpty()) {
            val whenParts = languagePreference.order.mapIndexed { idx, code -> "WHEN '$code' THEN $idx" }.joinToString(" ")
            "CASE lang_code $whenParts WHEN 'OTHER' THEN ${languagePreference.order.size} ELSE ${languagePreference.order.size + 1} END ASC, "
        } else ""
        val where = if (clauses.isEmpty()) "" else " WHERE ${clauses.joinToString(" AND ")}"
        return queryItems("SELECT $VOD_COLUMNS FROM vod_items$where ORDER BY ${langOrderSql}COALESCE(rating, 0) DESC, added_at DESC LIMIT $limit", args.toTypedArray())
    }

    fun getVodItemsByCleanTitles(
        titles: Collection<String>,
        playlistId: String? = null,
        limit: Int = 100,
    ): List<VodItem> {
        if (titles.isEmpty()) return emptyList()
        val capped = titles.map { it.lowercase() }.distinct().take(120)
        val args = mutableListOf<String>()
        val clauses = mutableListOf("clean_title_lc IN (${capped.joinToString(",") { "?" }})")
        args.addAll(capped)
        if (playlistId != null) {
            clauses.add("playlist_id = ?")
            args.add(playlistId)
        }
        return queryItems("SELECT $VOD_COLUMNS FROM vod_items WHERE ${clauses.joinToString(" AND ")} LIMIT $limit", args.toTypedArray())
    }

    fun getProgressList(): List<WatchProgress> =
        readJsonList("SELECT payload FROM watch_progress ORDER BY updated_at DESC") { json.decodeFromString(it) }

    fun getLatestProgress(itemIds: List<String>): Map<String, WatchProgress> {
        val latest = mutableMapOf<String, WatchProgress>()
        // Stay below the SQLite bind limit on older Android devices.
        for (batch in itemIds.chunked(900)) {
            val placeholders = batch.joinToString(",") { "?" }
            val sql = "SELECT item_id, payload FROM watch_progress WHERE item_id IN ($placeholders) " +
                "ORDER BY item_id, updated_at DESC"
            readableDatabase.rawQuery(sql, batch.toTypedArray()).use { cursor ->
                while (cursor.moveToNext()) {
                    val id = cursor.getString(0)
                    if (id in latest) continue
                    // A corrupt episode should not hide an older valid entry.
                    val progress = runCatching { json.decodeFromString<WatchProgress>(cursor.getString(1)) }
                        .getOrNull() ?: continue
                    latest[id] = progress
                }
            }
        }
        return latest
    }

    fun deleteProgress(mediaKey: String) {
        writableDatabase.delete("watch_progress", "media_key = ?", arrayOf(mediaKey))
    }

    fun clearItemProgress(itemId: String) {
        writableDatabase.delete("watch_progress", "item_id = ?", arrayOf(itemId))
    }

    fun countEnrichments(): Int = runCatching {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM enrichments", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }.getOrDefault(0)

    fun countCategories(): Int = runCatching {
        readableDatabase.rawQuery("SELECT COUNT(*) FROM categories", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }.getOrDefault(0)

    fun databaseSizeBytes(context: Context): Long = runCatching {
        val main = context.getDatabasePath(DB_NAME)
        val wal = java.io.File("${main.absolutePath}-wal")
        (if (main.exists()) main.length() else 0L) + (if (wal.exists()) wal.length() else 0L)
    }.getOrDefault(0L)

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
        runCatching {
            readableDatabase.rawQuery("SELECT merge_key FROM watchlist ORDER BY added_at DESC", null).use { cursor ->
                while (cursor.moveToNext()) result.add(cursor.getString(0))
            }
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
        runCatching {
            readableDatabase.rawQuery("SELECT payload FROM enrichments WHERE merge_key = ?", arrayOf(mergeKey)).use { cursor ->
                return if (cursor.moveToFirst()) runCatching { json.decodeFromString<MetadataEnrichment>(cursor.getString(0)) }.getOrNull() else null
            }
        }
        return null
    }

    fun getEnrichmentsForMergeKeys(mergeKeys: Collection<String>): Map<String, MetadataEnrichment> {
        if (mergeKeys.isEmpty()) return emptyMap()
        val map = mutableMapOf<String, MetadataEnrichment>()
        // Chunk by 400 to stay well under SQLite's 999 bind parameter limit.
        mergeKeys.distinct().chunked(400).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            runCatching {
                readableDatabase.rawQuery(
                    "SELECT merge_key, payload FROM enrichments WHERE merge_key IN ($placeholders)",
                    chunk.toTypedArray(),
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        val key = cursor.getString(0)
                        runCatching { json.decodeFromString<MetadataEnrichment>(cursor.getString(1)) }.getOrNull()?.let {
                            map[key] = it
                        }
                    }
                }
            }
        }
        return map
    }

    fun getAllEnrichments(): Map<String, MetadataEnrichment> {
        val map = mutableMapOf<String, MetadataEnrichment>()
        runCatching {
            readableDatabase.rawQuery("SELECT merge_key, payload FROM enrichments", null).use { cursor ->
                while (cursor.moveToNext()) {
                    val key = cursor.getString(0)
                    runCatching { json.decodeFromString<MetadataEnrichment>(cursor.getString(1)) }.getOrNull()?.let {
                        map[key] = it
                    }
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

    private inline fun <T> readJsonList(sql: String, args: Array<String>? = null, decode: (String) -> T): List<T> {
        val list = mutableListOf<T>()
        runCatching {
            readableDatabase.rawQuery(sql, args).use { cursor ->
                while (cursor.moveToNext()) {
                    runCatching { decode(cursor.getString(0)) }.getOrNull()?.let(list::add)
                }
            }
        }
        return list
    }

    companion object {
        private const val DB_NAME = "cineo_vod.db"
        private const val DB_VERSION = 5
        private const val VOD_COLUMNS =
            "id, remote_id, playlist_id, playlist_name, kind, raw_title, clean_title, year, cat_id, cat_name, " +
                "poster_url, backdrop_url, rating, rating_source, genres, overview, cast_csv, director, " +
                "duration_min, content_rating, trailer_url, quality_tag, lang_code, ext, stream_url, added_at, is_new, " +
                "season_count, metadata_source, accent_hex, secondary_accent_hex, merge_key"
    }
}
