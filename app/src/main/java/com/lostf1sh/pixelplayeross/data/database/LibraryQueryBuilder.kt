package com.lostf1sh.pixelplayeross.data.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/**
 * Builds static, index-friendly SQL queries for library listing, pagination, and ID sorting.
 *
 * Room's compile-time `@Query` blocks with `ORDER BY CASE WHEN :sortOrder = ...` and
 * `WHERE (:applyDirectoryFilter = 0 OR ...)` prevent SQLite from proving which column or
 * predicate is active at prepare time, forcing full-table scans and temp B-tree sorts on every
 * Paging page load. Generating exact whitelisted SQL per active sort/filter lets SQLite use
 * `COLLATE NOCASE` composite indexes directly.
 */
internal object LibraryQueryBuilder {

    private const val SONG_LIST_PROJECTION = """
        id, title, artist_name, artist_id, album_artist, album_artist_id, album_name, album_id,
        content_uri_string, album_art_uri_string, duration, genre, file_path,
        parent_directory_path, is_favorite, NULL AS lyrics, track_number, disc_number,
        year, date_added, mime_type, bitrate, sample_rate, artists_json, source_type,
        media_store_date_added, media_store_date_modified, title_user_edited,
        artist_user_edited, album_user_edited, genre_user_edited,
        mb_recording_id, mb_release_id, mb_artist_id
    """

    private const val SONG_LIST_PROJECTION_QUALIFIED = """
        songs.id AS id, songs.title AS title, songs.artist_name AS artist_name, songs.artist_id AS artist_id,
        songs.album_artist AS album_artist, songs.album_artist_id AS album_artist_id, songs.album_name AS album_name,
        songs.album_id AS album_id, songs.content_uri_string AS content_uri_string,
        songs.album_art_uri_string AS album_art_uri_string, songs.duration AS duration, songs.genre AS genre,
        songs.file_path AS file_path, songs.parent_directory_path AS parent_directory_path,
        songs.is_favorite AS is_favorite, NULL AS lyrics, songs.track_number AS track_number,
        songs.disc_number AS disc_number, songs.year AS year, songs.date_added AS date_added,
        songs.mime_type AS mime_type, songs.bitrate AS bitrate, songs.sample_rate AS sample_rate,
        songs.artists_json AS artists_json, songs.source_type AS source_type,
        songs.media_store_date_added AS media_store_date_added,
        songs.media_store_date_modified AS media_store_date_modified,
        songs.title_user_edited AS title_user_edited, songs.artist_user_edited AS artist_user_edited,
        songs.album_user_edited AS album_user_edited, songs.genre_user_edited AS genre_user_edited,
        songs.mb_recording_id AS mb_recording_id, songs.mb_release_id AS mb_release_id,
        songs.mb_artist_id AS mb_artist_id
    """

    private const val ALBUM_AGGREGATE_SELECT = """
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            COUNT(songs.id) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year
        FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
    """

    private const val ARTIST_AGGREGATE_SELECT = """
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               COUNT(songs.id) AS track_count
        FROM songs
    """

    private const val TRACK_ARTIST_JOIN = """
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
    """

    private const val ALBUM_ARTIST_JOIN = """
        INNER JOIN artists ON artists.id = songs.album_artist_id
    """

    fun buildSongsQuery(
        selectClause: String = SONG_LIST_PROJECTION,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size + 2)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(selectClause).append(" FROM songs")
        appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        sql.append(" ORDER BY ").append(songOrderByClause(sortOrder, secondarySortOrder))
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun buildSongIdsSortedQuery(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null
    ): SupportSQLiteQuery = buildSongsQuery(
        selectClause = "id",
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter,
        sortOrder = sortOrder,
        filterMode = filterMode,
        secondarySortOrder = secondarySortOrder
    )

    fun buildFavoriteSongsQuery(
        selectClause: String = SONG_LIST_PROJECTION_QUALIFIED,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(selectClause)
            .append(" FROM songs INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1")
        appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "songs.",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        sql.append(" ORDER BY ").append(favoriteSongOrderByClause(sortOrder))
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun buildAlbumsQuery(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size + 3)
        val sql = StringBuilder(640)
        sql.append(ALBUM_AGGREGATE_SELECT)
        appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "songs.",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        sql.append(
            " GROUP BY albums.id, albums.title, albums.artist_name, albums.artist_id, " +
                "albums.album_artist, albums.album_art_uri_string, albums.date_added, albums.year"
        )
        if (minTracks > 1) {
            sql.append(" HAVING COUNT(songs.id) >= ?")
            args.add(minTracks)
        }
        sql.append(" ORDER BY ").append(albumOrderByClause(sortOrder))
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun buildArtistsQuery(
        byAlbumArtist: Boolean,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size + 3)
        val sql = StringBuilder(512)
        sql.append(ARTIST_AGGREGATE_SELECT)
        sql.append(if (byAlbumArtist) ALBUM_ARTIST_JOIN else TRACK_ARTIST_JOIN)
        appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "songs.",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        sql.append(" GROUP BY artists.id")
        if (minTracks > 1) {
            sql.append(" HAVING COUNT(songs.id) >= ?")
            args.add(minTracks)
        }
        sql.append(" ORDER BY ").append(artistOrderByClause(sortOrder))
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    enum class KeysetSortSpec(
        val sortKey: String,
        val columnExpr: String,
        val descending: Boolean
    ) {
        // The column is already NOCASE. Repeating COLLATE here turns the row-value seek into a
        // scan of the whole index.
        TITLE_AZ("song_title_az", "title", false),
        TITLE_ZA("song_title_za", "title", true),
        DATE_ADDED_DESC("song_date_added", "date_added", true),
        DATE_ADDED_ASC("song_date_added_asc", "date_added", false),
        DURATION_DESC("song_duration", "duration", true),
        DURATION_ASC("song_duration_asc", "duration", false);

        fun extractValue(entity: SongEntity): Any = when (this) {
            TITLE_AZ, TITLE_ZA -> entity.title
            DATE_ADDED_DESC, DATE_ADDED_ASC -> entity.dateAdded
            DURATION_DESC, DURATION_ASC -> entity.duration
        }

        companion object {
            fun resolveOrNull(sortOrder: String, secondarySortOrder: String?): KeysetSortSpec? {
                if (!secondarySortOrder.isNullOrBlank()) return null
                return entries.firstOrNull { it.sortKey == sortOrder }
            }
        }
    }

    fun buildSongsCountQuery(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size)
        val sql = StringBuilder(256)
        sql.append("SELECT COUNT(*) FROM songs")
        appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    /**
     * Builds an O(log N) keyset B-tree seek page query (`(col, id) > (?, ?)` or `< (?, ?)`)
     * matching the composite index for [spec], completely eliminating `OFFSET` scans during
     * sequential Paging 3 scroll.
     */
    fun buildSongsKeysetPageQuery(
        spec: KeysetSortSpec,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        anchorSortValue: Any,
        anchorSongId: Long,
        forward: Boolean,
        limit: Int
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(allowedParentDirs.size + 3)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(SONG_LIST_PROJECTION).append(" FROM songs")
        val hasWhere = appendSongFilters(
            sql = sql,
            args = args,
            tablePrefix = "",
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            filterMode = filterMode
        )
        // Forward on ASC seeks `>` with ASC; forward on DESC seeks `<` with DESC.
        // Backward (Prepend) flips both the comparison and ORDER BY, and caller reverses the page.
        val queryDescending = if (forward) spec.descending else !spec.descending
        val comparator = if (queryDescending) "<" else ">"
        val direction = if (queryDescending) "DESC" else "ASC"

        sql.append(if (hasWhere) " AND " else " WHERE ")
            .append('(').append(spec.columnExpr).append(", id) ")
            .append(comparator)
            .append(" (?, ?)")
        args.add(anchorSortValue)
        args.add(anchorSongId)

        sql.append(" ORDER BY ")
            .append(spec.columnExpr).append(' ').append(direction)
            .append(", id ").append(direction)
            .append(" LIMIT ?")
        args.add(limit)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    private fun appendSongFilters(
        sql: StringBuilder,
        args: MutableList<Any>,
        tablePrefix: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): Boolean {
        var hasWhere = false
        if (applyDirectoryFilter) {
            sql.append(" WHERE ")
            hasWhere = true
            if (allowedParentDirs.isEmpty()) {
                sql.append(tablePrefix).append("id < 0")
            } else {
                sql.append("(").append(tablePrefix).append("id < 0 OR ")
                    .append(tablePrefix).append("parent_directory_path IN (")
                for (i in allowedParentDirs.indices) {
                    if (i > 0) sql.append(',')
                    sql.append('?')
                    args.add(allowedParentDirs[i])
                }
                sql.append("))")
            }
        }

        val sourcePredicate = when (filterMode) {
            1 -> "${tablePrefix}source_type = 0"
            2 -> "${tablePrefix}source_type != 0"
            else -> null
        }
        if (sourcePredicate != null) {
            sql.append(if (hasWhere) " AND " else " WHERE ").append(sourcePredicate)
            hasWhere = true
        }
        return hasWhere
    }

    private fun appendLimitOffset(
        sql: StringBuilder,
        args: MutableList<Any>,
        limit: Int?,
        offset: Int?
    ) {
        if (limit != null) {
            sql.append(" LIMIT ?")
            args.add(limit)
            if (offset != null) {
                sql.append(" OFFSET ?")
                args.add(offset)
            }
        }
    }

    internal fun songOrderByClause(sortOrder: String, secondarySortOrder: String?): String {
        val parts = ArrayList<String>(6)
        val primaryExpr = songSortExpression(sortOrder)
        if (primaryExpr != null) parts.add(primaryExpr)

        val secondaryExpr = secondarySortOrder
            ?.takeIf { it.isNotBlank() && it != sortOrder }
            ?.let(::songSortExpression)
        if (secondaryExpr != null) parts.add(secondaryExpr)

        val isAlbumSort = sortOrder == "song_album" || sortOrder == "song_album_desc"
        val isSecondaryAlbumSort = secondarySortOrder == "song_album" || secondarySortOrder == "song_album_desc"
        if (isSecondaryAlbumSort) {
            parts.add("album_id ASC")
        }
        if (isAlbumSort || isSecondaryAlbumSort) {
            parts.add("CASE WHEN COALESCE(disc_number, 0) <= 0 THEN 1 ELSE disc_number END ASC")
            parts.add("CASE WHEN track_number > 0 THEN 0 ELSE 1 END ASC")
            parts.add("CASE WHEN track_number > 0 THEN track_number END ASC")
        }

        // Index-friendly tie-breakers: when sorting purely by an indexed column without a
        // secondary sort, match the composite index column order and direction so SQLite
        // scans the B-tree directly with zero TEMP B-TREE FOR ORDER BY.
        if (secondarySortOrder.isNullOrBlank()) {
            when (sortOrder) {
                "song_title_az" -> return "title COLLATE NOCASE ASC, id ASC"
                "song_title_za" -> return "title COLLATE NOCASE DESC, id DESC"
                "song_date_added" -> return "date_added DESC, id DESC"
                "song_date_added_asc" -> return "date_added ASC, id ASC"
                "song_duration" -> return "duration DESC, id DESC"
                "song_duration_asc" -> return "duration ASC, id ASC"
            }
        }

        if (sortOrder != "song_title_az" && sortOrder != "song_title_za" &&
            secondarySortOrder != "song_title_az" && secondarySortOrder != "song_title_za"
        ) {
            parts.add("title COLLATE NOCASE ASC")
        }
        parts.add("id ASC")
        return parts.joinToString(", ")
    }

    private fun songSortExpression(sortOrder: String): String? = when (sortOrder) {
        "song_default_order" -> "track_number ASC"
        "song_title_az" -> "title COLLATE NOCASE ASC"
        "song_title_za" -> "title COLLATE NOCASE DESC"
        "song_artist" -> "artist_name COLLATE NOCASE ASC"
        "song_artist_desc" -> "artist_name COLLATE NOCASE DESC"
        "song_album" -> "album_name COLLATE NOCASE ASC"
        "song_album_desc" -> "album_name COLLATE NOCASE DESC"
        "song_date_added" -> "date_added DESC"
        "song_date_added_asc" -> "date_added ASC"
        "song_date_modified" -> "CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END DESC"
        "song_date_modified_asc" -> "CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END ASC"
        "song_duration" -> "duration DESC"
        "song_duration_asc" -> "duration ASC"
        else -> null
    }

    internal fun favoriteSongOrderByClause(sortOrder: String): String = when (sortOrder) {
        "liked_title_az" -> "songs.title COLLATE NOCASE ASC, songs.id ASC"
        "liked_title_za" -> "songs.title COLLATE NOCASE DESC, songs.id ASC"
        "liked_artist" -> "songs.artist_name COLLATE NOCASE ASC, songs.title COLLATE NOCASE ASC, songs.id ASC"
        "liked_artist_desc" -> "songs.artist_name COLLATE NOCASE DESC, songs.title COLLATE NOCASE ASC, songs.id ASC"
        "liked_album" ->
            "songs.album_name COLLATE NOCASE ASC, " +
                "CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN songs.track_number END ASC, " +
                "songs.title COLLATE NOCASE ASC, songs.id ASC"
        "liked_album_desc" ->
            "songs.album_name COLLATE NOCASE DESC, " +
                "CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN songs.track_number END ASC, " +
                "songs.title COLLATE NOCASE ASC, songs.id ASC"
        "liked_date_liked" -> "favorites.timestamp DESC, favorites.songId DESC"
        "liked_date_liked_asc" -> "favorites.timestamp ASC, favorites.songId ASC"
        else -> "songs.title COLLATE NOCASE ASC, songs.id ASC"
    }

    internal fun albumOrderByClause(sortOrder: String): String = when (sortOrder) {
        "album_title_az" -> "albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_title_za" -> "albums.title COLLATE NOCASE DESC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_artist" -> "COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) COLLATE NOCASE ASC, albums.title COLLATE NOCASE ASC, albums.id ASC"
        "album_artist_desc" -> "COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) COLLATE NOCASE DESC, albums.title COLLATE NOCASE ASC, albums.id ASC"
        "album_release_year" -> "albums.year DESC, albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_release_year_asc" -> "albums.year ASC, albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_date_added" -> "albums.date_added DESC, albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_size_asc" -> "COUNT(songs.id) ASC, albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        "album_size_desc" -> "COUNT(songs.id) DESC, albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
        else -> "albums.title COLLATE NOCASE ASC, albums.artist_name COLLATE NOCASE ASC, albums.id ASC"
    }

    internal fun artistOrderByClause(sortOrder: String): String = when (sortOrder) {
        "artist_name_az" -> "artists.name COLLATE NOCASE ASC, artists.id ASC"
        "artist_name_za" -> "artists.name COLLATE NOCASE DESC, artists.id ASC"
        "artist_num_songs_desc" -> "COUNT(songs.id) DESC, artists.name COLLATE NOCASE ASC, artists.id ASC"
        "artist_num_songs_asc" -> "COUNT(songs.id) ASC, artists.name COLLATE NOCASE ASC, artists.id ASC"
        else -> "artists.name COLLATE NOCASE ASC, artists.id ASC"
    }
}
