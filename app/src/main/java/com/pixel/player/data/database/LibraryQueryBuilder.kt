package com.pixel.player.data.database

import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery

/**
 * Builds static, index-friendly SQL queries for library listing, pagination, and ID sorting.
 *
 * Room's compile-time `@Query` blocks with `ORDER BY CASE WHEN :sortOrder = ...` and
 * `WHERE (:filterMode = 0 OR ...)` prevent SQLite from proving which column or
 * predicate is active at prepare time, forcing full-table scans and temp B-tree sorts on every
 * Paging page load. Generating exact whitelisted SQL per active sort/filter lets SQLite read
 * the rows from the index of that sort. Names are sorted by their `*_folded` columns, see
 * [SongEntity.titleFolded].
 *
 * The lists name that index with `INDEXED BY`. Left alone, SQLite takes an index on `source_type`
 * for a storage filter, or no index where one covers only the first part of the order, and then
 * sorts the whole library again for every page. Only where a storage filter leaves at most
 * [FEW_SONGS] is that the faster way: the sort index would be read to its end to find them.
 */
internal object LibraryQueryBuilder {

    /** About where sorting the songs a filter leaves costs as much as finding a page of them in sort order. */
    const val FEW_SONGS = 1_000

    /** Every streamed type by its number, so that an index on it can also look up the address. */
    private const val IS_DOWNLOADED =
        "songs.source_type IN (${SourceType.NAVIDROME}, ${SourceType.JELLYFIN}, ${SourceType.YOUTUBE}) " +
            "AND songs.content_uri_string IN (SELECT source_uri FROM offline_tracks WHERE state = 'complete')"

    private const val SONG_LIST_PROJECTION = """
        id, title, artist_name, artist_id, album_artist, album_artist_id, album_name, album_id,
        content_uri_string, album_art_uri_string, duration, genre, file_path,
        parent_directory_path, is_favorite, NULL AS lyrics, track_number, disc_number,
        year, date_added, mime_type, bitrate, sample_rate, artists_json, source_type,
        media_store_date_added, media_store_date_modified, title_user_edited,
        artist_user_edited, album_user_edited, genre_user_edited,
        mb_recording_id, mb_release_id, mb_artist_id, is_explicit, title_folded,
        cue_start_ms, cue_end_ms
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
        songs.mb_artist_id AS mb_artist_id, songs.is_explicit AS is_explicit,
        songs.cue_start_ms AS cue_start_ms, songs.cue_end_ms AS cue_end_ms
    """

    private const val ALBUM_COLUMNS = """
        albums.id AS id, albums.title AS title, albums.artist_name AS artist_name,
        albums.artist_id AS artist_id, albums.album_artist AS album_artist,
        albums.album_art_uri_string AS album_art_uri_string, albums.date_added AS date_added,
        albums.year AS year
    """

    private const val ARTIST_COLUMNS = """
        artists.id AS id, artists.name AS name, artists.image_url AS image_url,
        artists.custom_image_uri AS custom_image_uri
    """

    /**
     * The rows that tie songs to the albums or artists of a list: one row of [table] per song,
     * with the id of the album or artist in [ownerId].
     */
    private enum class SongLinks(val table: String, val ownerId: String) {
        ALBUM("songs", "songs.album_id"),
        ALBUM_ARTIST("songs", "songs.album_artist_id"),
        TRACK_ARTIST("song_artist_cross_ref", "song_artist_cross_ref.artist_id");

        /** Which of the rows count. Track artists only read `songs` when something is filtered. */
        fun condition(filterMode: Int): String {
            if (this != TRACK_ARTIST) return songFilters(filterMode)
            val songCounts = "EXISTS (SELECT 1 FROM songs WHERE songs.id = song_artist_cross_ref.song_id " +
                "AND ${songFilters(filterMode)})"
            return if (filterMode == 0) "(NOT EXISTS (SELECT 1 FROM excluded_folders) OR $songCounts)" else songCounts
        }
    }

    fun buildSongsQuery(
        selectClause: String = SONG_LIST_PROJECTION,
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null,
        limit: Int? = null,
        offset: Int? = null,
        hasFewSongs: Boolean = false
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(2)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(selectClause).append(" FROM songs")
        songListIndex(sortOrder, filterMode, hasFewSongs)?.let { sql.append(" INDEXED BY ").append(it) }
        sql.append(" WHERE ").append(songFilters(filterMode))
        sql.append(" ORDER BY ").append(songOrderByClause(sortOrder, secondarySortOrder))
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun buildSongIdsSortedQuery(
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null
    ): SupportSQLiteQuery = buildSongsQuery(
        selectClause = "id",
        sortOrder = sortOrder,
        filterMode = filterMode,
        secondarySortOrder = secondarySortOrder
    )

    fun buildFavoriteSongsQuery(
        selectClause: String = SONG_LIST_PROJECTION_QUALIFIED,
        sortOrder: String,
        filterMode: Int,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(2)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(selectClause)
            .append(" FROM songs INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1")
            .append(" WHERE ").append(songFilters(filterMode))
        sql.append(" ORDER BY ").append(favoriteSongOrderByClause(sortOrder))
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    fun buildAlbumsQuery(
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery = buildSongCountListQuery(
        table = "albums",
        columns = ALBUM_COLUMNS,
        countColumn = "song_count",
        links = SongLinks.ALBUM,
        filterMode = filterMode,
        sortIndex = albumSortIndex(sortOrder),
        orderBy = albumOrderByClause(sortOrder),
        minTracks = minTracks,
        limit = limit,
        offset = offset
    )

    fun buildArtistsQuery(
        byAlbumArtist: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int? = null,
        offset: Int? = null
    ): SupportSQLiteQuery = buildSongCountListQuery(
        table = "artists",
        columns = ARTIST_COLUMNS,
        countColumn = "track_count",
        links = if (byAlbumArtist) SongLinks.ALBUM_ARTIST else SongLinks.TRACK_ARTIST,
        filterMode = filterMode,
        sortIndex = artistSortIndex(sortOrder),
        orderBy = artistOrderByClause(sortOrder),
        minTracks = minTracks,
        limit = limit,
        offset = offset
    )

    /**
     * Lists the rows of [table] that have songs, with how many. The songs are counted for the rows
     * of the page only, so a page costs the same in a library of any size. Without a [sortIndex]
     * the list is sorted by that count, which needs the count of every row first.
     *
     * The stored `song_count` and `track_count` can't be used: they ignore the filters.
     */
    private fun buildSongCountListQuery(
        table: String,
        columns: String,
        countColumn: String,
        links: SongLinks,
        filterMode: Int,
        sortIndex: String?,
        orderBy: String,
        minTracks: Int,
        limit: Int?,
        offset: Int?
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(3)
        val sql = StringBuilder(1024)
        val condition = links.condition(filterMode)
        if (sortIndex == null) {
            sql.append("SELECT ").append(columns).append(", COUNT(*) AS ").append(countColumn)
                .append(" FROM ").append(links.table)
                .append(" CROSS JOIN ").append(table).append(" ON ").append(table).append(".id = ").append(links.ownerId)
                .append(" WHERE ").append(condition)
                .append(" GROUP BY ").append(links.ownerId)
            if (minTracks > 1) {
                sql.append(" HAVING COUNT(*) >= ?")
                args.add(minTracks)
            }
        } else {
            val songsOfRow = "FROM ${links.table} WHERE ${links.ownerId} = $table.id AND $condition"
            sql.append("SELECT ").append(columns)
                .append(", (SELECT COUNT(*) ").append(songsOfRow).append(") AS ").append(countColumn)
                .append(" FROM ").append(table).append(" INDEXED BY ").append(sortIndex)
                .append(" WHERE ")
            if (minTracks > 1) {
                sql.append("(SELECT COUNT(*) ").append(songsOfRow).append(") >= ?")
                args.add(minTracks)
            } else {
                sql.append("EXISTS (SELECT 1 ").append(songsOfRow).append(')')
            }
        }
        sql.append(" ORDER BY ").append(orderBy)
        appendLimitOffset(sql, args, limit, offset)
        return SimpleSQLiteQuery(sql.toString(), args.toTypedArray())
    }

    enum class KeysetSortSpec(
        val sortKey: String,
        val columnExpr: String,
        val descending: Boolean
    ) {
        TITLE_AZ("song_title_az", "title_folded", false),
        TITLE_ZA("song_title_za", "title_folded", true),
        DATE_ADDED_DESC("song_date_added", "date_added", true),
        DATE_ADDED_ASC("song_date_added_asc", "date_added", false),
        DURATION_DESC("song_duration", "duration", true),
        DURATION_ASC("song_duration_asc", "duration", false);

        fun extractValue(entity: SongEntity): Any = when (this) {
            TITLE_AZ, TITLE_ZA -> entity.titleFolded.orEmpty()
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

    fun buildSongsCountQuery(filterMode: Int): SupportSQLiteQuery {
        return SimpleSQLiteQuery("SELECT COUNT(*) FROM songs WHERE ${songFilters(filterMode)}")
    }

    /**
     * Builds an O(log N) keyset B-tree seek page query (`(col, id) > (?, ?)` or `< (?, ?)`)
     * matching the composite index for [spec], completely eliminating `OFFSET` scans during
     * sequential Paging 3 scroll.
     */
    fun buildSongsKeysetPageQuery(
        spec: KeysetSortSpec,
        filterMode: Int,
        anchorSortValue: Any,
        anchorSongId: Long,
        forward: Boolean,
        limit: Int,
        hasFewSongs: Boolean = false
    ): SupportSQLiteQuery {
        val args = ArrayList<Any>(3)
        val sql = StringBuilder(512)
        sql.append("SELECT ").append(SONG_LIST_PROJECTION).append(" FROM songs")
            .append(" INDEXED BY ").append(songListIndex(spec.sortKey, filterMode, hasFewSongs))
            .append(" WHERE ").append(songFilters(filterMode))
        // Forward on ASC seeks `>` with ASC; forward on DESC seeks `<` with DESC.
        // Backward (Prepend) flips both the comparison and ORDER BY, and caller reverses the page.
        val queryDescending = if (forward) spec.descending else !spec.descending
        val comparator = if (queryDescending) "<" else ">"
        val direction = if (queryDescending) "DESC" else "ASC"

        sql.append(" AND (").append(spec.columnExpr).append(", id) ")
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

    fun songFilters(filterMode: Int): String = when (filterMode) {
        1 -> "$IN_INCLUDED_FOLDER AND songs.source_type = 0"
        // Every streamed type is positive; an index can look up a range but not "!= 0".
        2 -> "$IN_INCLUDED_FOLDER AND songs.source_type > 0"
        3 -> "$IN_INCLUDED_FOLDER AND $IS_DOWNLOADED"
        else -> IN_INCLUDED_FOLDER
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

    /** The index a list of songs is read from. [hasFewSongs] says that [filterMode] leaves at most [FEW_SONGS]. */
    private fun songListIndex(sortOrder: String, filterMode: Int, hasFewSongs: Boolean): String? =
        when {
            !hasFewSongs || filterMode == 0 -> songSortIndex(sortOrder)
            // Finds each download by its address instead of going through all songs of the servers.
            filterMode == 3 -> "index_songs_source_type_content_uri_string"
            else -> "index_songs_source_type_album_id"
        }

    /** The index that starts with the column [sortOrder] sorts by, null when there is none. */
    private fun songSortIndex(sortOrder: String): String? = when (sortOrder) {
        "song_title_az", "song_title_za" -> "index_songs_title_folded_id"
        "song_artist", "song_artist_desc" -> "index_songs_artist_name_folded_title_folded_id"
        "song_album", "song_album_desc" -> "index_songs_album_name_folded_id"
        "song_date_added", "song_date_added_asc" -> "index_songs_date_added_id"
        "song_duration", "song_duration_asc" -> "index_songs_duration_id"
        else -> null
    }

    /** The index that starts with the column [sortOrder] sorts by, null when sorting by song count. */
    private fun albumSortIndex(sortOrder: String): String? = when (sortOrder) {
        "album_artist", "album_artist_desc" -> "index_albums_album_artist_folded_title_folded_id"
        "album_release_year", "album_release_year_asc" -> "index_albums_year"
        "album_date_added" -> "index_albums_date_added"
        "album_size_asc", "album_size_desc" -> null
        else -> "index_albums_title_folded_artist_name_folded_id"
    }

    /** The index that starts with the column [sortOrder] sorts by, null when sorting by song count. */
    private fun artistSortIndex(sortOrder: String): String? = when (sortOrder) {
        "artist_num_songs_desc", "artist_num_songs_asc" -> null
        else -> "index_artists_name_folded_id"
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
                "song_title_az" -> return "title_folded ASC, id ASC"
                "song_title_za" -> return "title_folded DESC, id DESC"
                "song_date_added" -> return "date_added DESC, id DESC"
                "song_date_added_asc" -> return "date_added ASC, id ASC"
                "song_duration" -> return "duration DESC, id DESC"
                "song_duration_asc" -> return "duration ASC, id ASC"
            }
        }

        if (sortOrder != "song_title_az" && sortOrder != "song_title_za" &&
            secondarySortOrder != "song_title_az" && secondarySortOrder != "song_title_za"
        ) {
            parts.add("title_folded ASC")
        }
        parts.add("id ASC")
        return parts.joinToString(", ")
    }

    private fun songSortExpression(sortOrder: String): String? = when (sortOrder) {
        "song_default_order" -> "track_number ASC"
        "song_title_az" -> "title_folded ASC"
        "song_title_za" -> "title_folded DESC"
        "song_artist" -> "artist_name_folded ASC"
        "song_artist_desc" -> "artist_name_folded DESC"
        "song_album" -> "album_name_folded ASC"
        "song_album_desc" -> "album_name_folded DESC"
        "song_date_added" -> "date_added DESC"
        "song_date_added_asc" -> "date_added ASC"
        "song_date_modified" -> "CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END DESC"
        "song_date_modified_asc" -> "CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END ASC"
        "song_duration" -> "duration DESC"
        "song_duration_asc" -> "duration ASC"
        else -> null
    }

    internal fun favoriteSongOrderByClause(sortOrder: String): String = when (sortOrder) {
        "liked_title_az" -> "songs.title_folded ASC, songs.id ASC"
        "liked_title_za" -> "songs.title_folded DESC, songs.id ASC"
        "liked_artist" -> "songs.artist_name_folded ASC, songs.title_folded ASC, songs.id ASC"
        "liked_artist_desc" -> "songs.artist_name_folded DESC, songs.title_folded ASC, songs.id ASC"
        "liked_album" ->
            "songs.album_name_folded ASC, " +
                "CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN songs.track_number END ASC, " +
                "songs.title_folded ASC, songs.id ASC"
        "liked_album_desc" ->
            "songs.album_name_folded DESC, " +
                "CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END ASC, " +
                "CASE WHEN songs.track_number > 0 THEN songs.track_number END ASC, " +
                "songs.title_folded ASC, songs.id ASC"
        "liked_date_liked" -> "favorites.timestamp DESC, favorites.songId DESC"
        "liked_date_liked_asc" -> "favorites.timestamp ASC, favorites.songId ASC"
        "liked_custom_order" -> "favorites.customPosition ASC, favorites.timestamp DESC, favorites.songId DESC"
        else -> "songs.title_folded ASC, songs.id ASC"
    }

    internal fun albumOrderByClause(sortOrder: String): String = when (sortOrder) {
        "album_title_az" -> "albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        "album_title_za" -> "albums.title_folded DESC, albums.artist_name_folded DESC, albums.id DESC"
        "album_artist" -> "albums.album_artist_folded ASC, albums.title_folded ASC, albums.id ASC"
        "album_artist_desc" -> "albums.album_artist_folded DESC, albums.title_folded ASC, albums.id ASC"
        "album_release_year" -> "albums.year DESC, albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        "album_release_year_asc" -> "albums.year ASC, albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        "album_date_added" -> "albums.date_added DESC, albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        "album_size_asc" -> "COUNT(*) ASC, albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        "album_size_desc" -> "COUNT(*) DESC, albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
        else -> "albums.title_folded ASC, albums.artist_name_folded ASC, albums.id ASC"
    }

    internal fun artistOrderByClause(sortOrder: String): String = when (sortOrder) {
        "artist_name_az" -> "artists.name_folded ASC, artists.id ASC"
        "artist_name_za" -> "artists.name_folded DESC, artists.id DESC"
        "artist_num_songs_desc" -> "COUNT(*) DESC, artists.name_folded ASC, artists.id ASC"
        "artist_num_songs_asc" -> "COUNT(*) ASC, artists.name_folded ASC, artists.id ASC"
        else -> "artists.name_folded ASC, artists.id ASC"
    }
}
