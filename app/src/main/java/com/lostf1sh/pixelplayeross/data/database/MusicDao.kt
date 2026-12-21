package com.lostf1sh.pixelplayeross.data.database

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import com.lostf1sh.pixelplayeross.utils.AudioMeta
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map

private val SONG_SEARCH_QUERY_TOKEN_REGEX = Regex("""[\p{L}\p{N}]+""")
private const val EMPTY_SONG_SEARCH_MATCH_QUERY = "pixelplayeremptyquery*"
private const val SONG_SEARCH_LIKE_PREDICATE = """
    (title LIKE '%' || :query || '%' OR artist_name LIKE '%' || :query || '%'
     OR songs.id IN (
        SELECT song_artist_cross_ref.song_id
        FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE artists.name LIKE '%' || :query || '%'
     ))
"""

private fun buildSongSearchMatchQuery(query: String): String {
    val tokens = SONG_SEARCH_QUERY_TOKEN_REGEX
        .findAll(query)
        .map { it.value.trim() }
        .filter { it.isNotEmpty() }
        .take(6)
        .toList()

    if (tokens.isEmpty()) return EMPTY_SONG_SEARCH_MATCH_QUERY

    return tokens.joinToString(separator = " AND ") { "${it}*" }
}

private const val SONG_DETAIL_PROJECTION = """
    songs.id AS id,
    songs.title AS title,
    songs.artist_name AS artist_name,
    songs.artist_id AS artist_id,
    songs.album_artist AS album_artist,
    songs.album_artist_id AS album_artist_id,
    songs.album_name AS album_name,
    songs.album_id AS album_id,
    songs.content_uri_string AS content_uri_string,
    songs.album_art_uri_string AS album_art_uri_string,
    songs.duration AS duration,
    songs.genre AS genre,
    songs.file_path AS file_path,
    songs.parent_directory_path AS parent_directory_path,
    songs.is_favorite AS is_favorite,
    COALESCE(song_lyrics.content, songs.lyrics) AS lyrics,
    songs.track_number AS track_number,
    songs.disc_number AS disc_number,
    songs.year AS year,
    songs.date_added AS date_added,
    songs.mime_type AS mime_type,
    songs.bitrate AS bitrate,
    songs.sample_rate AS sample_rate,
    songs.artists_json AS artists_json,
    songs.source_type AS source_type,
    songs.media_store_date_added AS media_store_date_added,
    songs.media_store_date_modified AS media_store_date_modified,
    songs.title_user_edited AS title_user_edited,
    songs.artist_user_edited AS artist_user_edited,
    songs.album_user_edited AS album_user_edited,
    songs.genre_user_edited AS genre_user_edited,
    songs.mb_recording_id AS mb_recording_id,
    songs.mb_release_id AS mb_release_id,
    songs.mb_artist_id AS mb_artist_id
"""

private const val SONG_LIST_PROJECTION = """
    id, title, artist_name, artist_id, album_artist, album_artist_id, album_name, album_id,
    content_uri_string, album_art_uri_string, duration, genre, file_path,
    parent_directory_path, is_favorite, NULL AS lyrics, track_number, disc_number,
    year, date_added, mime_type, bitrate, sample_rate, artists_json, source_type,
    media_store_date_added, media_store_date_modified, title_user_edited,
    artist_user_edited, album_user_edited, genre_user_edited,
    mb_recording_id, mb_release_id, mb_artist_id
"""

private const val ARTIST_SONGS_QUERY = """
    SELECT """ + SONG_LIST_PROJECTION + """
    FROM (
        SELECT id AS song_id FROM songs WHERE artist_id = :artistId
        UNION
        SELECT id AS song_id FROM songs WHERE album_artist_id = :artistId
        UNION
        SELECT song_id FROM song_artist_cross_ref WHERE artist_id = :artistId
    ) AS artist_songs
    CROSS JOIN songs ON songs.id = artist_songs.song_id
    ORDER BY songs.title ASC
"""

/**
 * date_added in milliseconds for ordering. Local songs store MediaStore DATE_ADDED, which the
 * platform sets to the time the file was first indexed, times 1000. A DATE_ADDED written in
 * milliseconds or microseconds by an app or an OEM media provider would then sort thousands of
 * years ahead and pin old songs at the top of "Recently added", so such values are scaled back.
 * DATE_MODIFIED is no substitute: tag editors, including ours, rewrite it on every edit.
 */
private const val SONG_DATE_ADDED_MS = """
    (CASE
        WHEN date_added >= 100000000000000000 THEN date_added / 1000000
        WHEN date_added >= 100000000000000 THEN date_added / 1000
        ELSE date_added
    END)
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

private const val LIBRARY_SONG_ORDER = """
    CASE WHEN :sortOrder = 'song_default_order' THEN track_number END ASC,
    CASE WHEN :sortOrder = 'song_title_az' THEN title END COLLATE NOCASE ASC,
    CASE WHEN :sortOrder = 'song_title_za' THEN title END COLLATE NOCASE DESC,
    CASE WHEN :sortOrder = 'song_artist' THEN artist_name END COLLATE NOCASE ASC,
    CASE WHEN :sortOrder = 'song_artist_desc' THEN artist_name END COLLATE NOCASE DESC,
    CASE WHEN :sortOrder = 'song_album' THEN album_name END COLLATE NOCASE ASC,
    CASE WHEN :sortOrder = 'song_album_desc' THEN album_name END COLLATE NOCASE DESC,
    CASE WHEN :sortOrder = 'song_date_added' THEN """ + SONG_DATE_ADDED_MS + """ END DESC,
    CASE WHEN :sortOrder = 'song_date_added_asc' THEN """ + SONG_DATE_ADDED_MS + """ END ASC,
    CASE WHEN :sortOrder = 'song_date_modified' THEN CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END END DESC,
    CASE WHEN :sortOrder = 'song_date_modified_asc' THEN CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END END ASC,
    CASE WHEN :sortOrder = 'song_duration' THEN duration END DESC,
    CASE WHEN :sortOrder = 'song_duration_asc' THEN duration END ASC,
    CASE WHEN :secondarySortOrder = 'song_title_az' THEN title END COLLATE NOCASE ASC,
    CASE WHEN :secondarySortOrder = 'song_title_za' THEN title END COLLATE NOCASE DESC,
    CASE WHEN :secondarySortOrder = 'song_artist' THEN artist_name END COLLATE NOCASE ASC,
    CASE WHEN :secondarySortOrder = 'song_artist_desc' THEN artist_name END COLLATE NOCASE DESC,
    CASE WHEN :secondarySortOrder = 'song_album' THEN album_name END COLLATE NOCASE ASC,
    CASE WHEN :secondarySortOrder = 'song_album_desc' THEN album_name END COLLATE NOCASE DESC,
    CASE WHEN :secondarySortOrder = 'song_date_added' THEN """ + SONG_DATE_ADDED_MS + """ END DESC,
    CASE WHEN :secondarySortOrder = 'song_date_added_asc' THEN """ + SONG_DATE_ADDED_MS + """ END ASC,
    CASE WHEN :secondarySortOrder = 'song_date_modified' THEN CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END END DESC,
    CASE WHEN :secondarySortOrder = 'song_date_modified_asc' THEN CASE WHEN media_store_date_modified > 0 THEN media_store_date_modified ELSE date_added / 1000 END END ASC,
    CASE WHEN :secondarySortOrder = 'song_duration' THEN duration END DESC,
    CASE WHEN :secondarySortOrder = 'song_duration_asc' THEN duration END ASC,
    CASE WHEN :secondarySortOrder IN ('song_album', 'song_album_desc') THEN album_id END ASC,
    CASE WHEN (:sortOrder IN ('song_album', 'song_album_desc') OR :secondarySortOrder IN ('song_album', 'song_album_desc'))
        THEN CASE WHEN COALESCE(disc_number, 0) <= 0 THEN 1 ELSE disc_number END END ASC,
    CASE WHEN (:sortOrder IN ('song_album', 'song_album_desc') OR :secondarySortOrder IN ('song_album', 'song_album_desc'))
        THEN CASE WHEN track_number > 0 THEN 0 ELSE 1 END END ASC,
    CASE WHEN (:sortOrder IN ('song_album', 'song_album_desc') OR :secondarySortOrder IN ('song_album', 'song_album_desc')) AND track_number > 0
        THEN track_number END ASC,
    title COLLATE NOCASE ASC,
    id ASC
"""

private const val LIBRARY_ARTISTS_SELECT = """
    SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
           COUNT(DISTINCT songs.id) AS track_count
    FROM songs
"""

private const val TRACK_ARTIST_JOIN = """
    INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
    INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
"""

private const val ALBUM_ARTIST_JOIN = """
    INNER JOIN artists ON artists.id = songs.album_artist_id
"""

private const val LIBRARY_ARTISTS_FILTER_AND_ORDER = """
    WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
    AND (
        :filterMode = 0
        OR (
            :filterMode = 1
            AND songs.source_type = 0
        )
        OR (
            :filterMode = 2
            AND songs.source_type != 0
        )
    )
    GROUP BY artists.id
    HAVING COUNT(DISTINCT songs.id) >= :minTracks
    ORDER BY
        CASE WHEN :sortOrder = 'artist_name_az' THEN artists.name END COLLATE NOCASE ASC,
        CASE WHEN :sortOrder = 'artist_name_za' THEN artists.name END COLLATE NOCASE DESC,
        CASE WHEN :sortOrder = 'artist_num_songs_desc' THEN COUNT(DISTINCT songs.id) END DESC,
        CASE WHEN :sortOrder = 'artist_num_songs_asc' THEN COUNT(DISTINCT songs.id) END ASC,
        artists.name COLLATE NOCASE ASC,
        artists.id ASC
"""

data class DeviceCapabilitySongRow(
    val filePath: String,
    val contentUriString: String,
    val mimeType: String?,
    val duration: Long,
    val bitrate: Int?,
    val sampleRate: Int?,
    val sourceType: Int
)

data class SongLyricSearchRow(val id: Long, val content: String)

data class LocalAlbumGroupingSource(
    val albumId: Long,
    val albumName: String,
    val albumArtist: String?,
    val parentDirectoryPath: String?,
)

/**
 * Single-pass audio aggregates for the diagnostic performance report.
 * Computed in one SQL pass so it stays cheap even on large libraries —
 * we never materialize every row. File-size figures are *estimated* from
 * bitrate × duration because raw byte sizes are not stored in the DB; this
 * avoids per-file filesystem stat calls just to build a report.
 */
data class LibraryAudioStatsRow(
    val totalCount: Int,
    val localCount: Int,
    val cloudCount: Int,
    val hiResCount: Int,
    val ultraHiResCount: Int,
    val likelyExpensiveCount: Int,
    val maxBitrate: Int?,
    val minSampleRate: Int?,
    val maxSampleRate: Int?,
    val estMinBytes: Long?,
    val estAvgBytes: Double?,
    val estMaxBytes: Long?
)

data class MimeTypeCountRow(
    val mimeType: String?,
    val count: Int
)

/** Songs per distinct raw genre value; one value can still hold several genres. */
data class GenreSongCountRow(
    val genre: String?,
    val songCount: Int
)

@Dao
interface MusicDao {

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongsIgnoreConflicts(songs: List<SongEntity>): List<Long>

    @Update
    suspend fun updateSongs(songs: List<SongEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAlbumsIgnoreConflicts(albums: List<AlbumEntity>): List<Long>

    @Update
    suspend fun updateAlbums(albums: List<AlbumEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertArtistsIgnoreConflicts(artists: List<ArtistEntity>): List<Long>

    @Update
    suspend fun updateArtists(artists: List<ArtistEntity>)

    @Query("SELECT * FROM artists WHERE id IN (:artistIds)")
    suspend fun getArtistsByIds(artistIds: List<Long>): List<ArtistEntity>

    @Transaction
    suspend fun insertSongs(songs: List<SongEntity>) {
        if (songs.isEmpty()) return
        val insertResults = insertSongsIgnoreConflicts(songs)
        val songsToUpdate = mutableListOf<SongEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) songsToUpdate.add(songs[index])
        }
        if (songsToUpdate.isNotEmpty()) {
            updateSongs(songsToUpdate)
        }
    }

    @Transaction
    suspend fun insertAlbums(albums: List<AlbumEntity>) {
        if (albums.isEmpty()) return
        val insertResults = insertAlbumsIgnoreConflicts(albums)
        val albumsToUpdate = mutableListOf<AlbumEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) albumsToUpdate.add(albums[index])
        }
        if (albumsToUpdate.isNotEmpty()) {
            updateAlbums(albumsToUpdate)
        }
    }

    @Transaction
    suspend fun insertArtists(artists: List<ArtistEntity>) {
        if (artists.isEmpty()) return
        val insertResults = insertArtistsIgnoreConflicts(artists)
        val artistsToUpdate = mutableListOf<ArtistEntity>()
        insertResults.forEachIndexed { index, rowId ->
            if (rowId == -1L) artistsToUpdate.add(artists[index])
        }
        if (artistsToUpdate.isNotEmpty()) {
            val existingById = artistsToUpdate
                .map { it.id }
                .chunked(ARTIST_ID_BATCH_SIZE)
                .flatMap { chunk -> getArtistsByIds(chunk) }
                .associateBy { it.id }
            val mergedArtists = artistsToUpdate.map { incoming ->
                val existing = existingById[incoming.id]
                if (existing == null) {
                    incoming
                } else {
                    incoming.copy(
                        imageUrl = incoming.imageUrl ?: existing.imageUrl,
                        customImageUri = incoming.customImageUri ?: existing.customImageUri
                    )
                }
            }
            updateArtists(mergedArtists)
        }
    }



    @Transaction
    suspend fun insertMusicData(songs: List<SongEntity>, albums: List<AlbumEntity>, artists: List<ArtistEntity>) {
        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
    }

    @Transaction
    suspend fun clearAllMusicData() {
        clearAllSongs()
        clearAllAlbums()
        clearAllArtists()
    }

    @Query("DELETE FROM songs")
    suspend fun clearAllSongs()

    @Query("DELETE FROM songs WHERE source_type = 0")
    suspend fun clearLocalSongs()

    @Query("DELETE FROM albums")
    suspend fun clearAllAlbums()

    @Query("DELETE FROM artists")
    suspend fun clearAllArtists()

    @Query("SELECT id FROM songs")
    suspend fun getAllSongIds(): List<Long>

    @Query("SELECT id FROM songs WHERE source_type = 0")
    suspend fun getAllMediaStoreSongIds(): List<Long>

    @Query("DELETE FROM songs WHERE id IN (:songIds)")
    suspend fun deleteSongsByIds(songIds: List<Long>)

    @Query("DELETE FROM song_artist_cross_ref WHERE song_id IN (:songIds)")
    suspend fun deleteCrossRefsBySongIds(songIds: List<Long>)

    @Query("DELETE FROM song_artist_cross_ref WHERE song_id IN (SELECT id FROM songs WHERE source_type = 0)")
    suspend fun deleteLocalSongArtistCrossRefs()

    @Query("DELETE FROM favorites WHERE songId IN (:songIds)")
    suspend fun deleteFavoritesBySongIds(songIds: List<Long>)

    @Query("DELETE FROM favorites WHERE songId IN (SELECT id FROM songs WHERE source_type = 0)")
    suspend fun deleteLocalFavorites()

    @Query("DELETE FROM lyrics WHERE songId IN (:songIds)")
    suspend fun deleteLyricsBySongIds(songIds: List<Long>)

    @Query("DELETE FROM lyrics WHERE songId IN (SELECT id FROM songs WHERE source_type = 0)")
    suspend fun deleteLocalLyrics()

    @Query("""
        UPDATE artists
        SET track_count = (
            SELECT COUNT(DISTINCT song_artist_cross_ref.song_id)
            FROM song_artist_cross_ref
            WHERE song_artist_cross_ref.artist_id = artists.id
        )
    """)
    suspend fun refreshArtistTrackCounts()

    @Query("""
        UPDATE albums
        SET song_count = (
            SELECT COUNT(*)
            FROM songs
            WHERE songs.album_id = albums.id
        )
    """)
    suspend fun refreshAlbumSongCounts()

    @Query("SELECT id FROM songs WHERE source_type = 5")
    suspend fun getAllNavidromeSongIds(): List<Long>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type = 5")
    suspend fun getNavidromeSongCount(): Int

    @Query("SELECT id FROM songs WHERE source_type = 6")
    suspend fun getAllJellyfinSongIds(): List<Long>

    @Query("SELECT id, content_uri_string AS contentUriString FROM songs WHERE source_type = 5")
    suspend fun getAllNavidromeSongUriMappings(): List<SongIdUriMapping>

    @Query("SELECT content_uri_string FROM songs WHERE id = :songId AND source_type = 5 LIMIT 1")
    suspend fun getNavidromeContentUriBySongId(songId: Long): String?

    // Per-account reads of Navidrome songs: an account's songs are the ones whose URI starts
    // with its `navidrome://<accountId>/` prefix.

    @Query("""
        SELECT id FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongIdsWithUriPrefix(uriPrefix: String): List<Long>

    @Query("""
        SELECT COUNT(*) FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongCountWithUriPrefix(uriPrefix: String): Int

    @Query("""
        SELECT id, content_uri_string AS contentUriString FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongUriMappingsWithUriPrefix(uriPrefix: String): List<SongIdUriMapping>

    @Query("SELECT id, content_uri_string AS contentUriString, album_art_uri_string AS albumArtUriString FROM songs WHERE source_type = 5")
    suspend fun getAllNavidromeSongUris(): List<NavidromeSongUris>

    @Query("SELECT id, album_art_uri_string AS albumArtUriString FROM albums WHERE album_art_uri_string LIKE 'navidrome_cover://%'")
    suspend fun getNavidromeAlbumArtUris(): List<AlbumArtUri>

    @Query("UPDATE songs SET content_uri_string = :contentUri, album_art_uri_string = :albumArtUri WHERE id = :songId")
    suspend fun updateSongUris(songId: Long, contentUri: String, albumArtUri: String?)

    @Query("UPDATE albums SET album_art_uri_string = :albumArtUri WHERE id = :albumId")
    suspend fun updateAlbumArtUri(albumId: Long, albumArtUri: String)

    /** Deletes the Navidrome songs with [uriPrefix] together with their likes and lyrics. */
    @Transaction
    suspend fun clearNavidromeSongsWithUriPrefix(uriPrefix: String) {
        deleteSongsAndRelatedData(getNavidromeSongIdsWithUriPrefix(uriPrefix))
    }

    /**
     * Takes [songIds] out of the library but keeps their likes and lyrics, for an account that is
     * switched off: its songs come back under the same ids when it is switched on again.
     */
    @Transaction
    suspend fun hideSongsKeepingUserData(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            deleteCrossRefsBySongIds(chunk)
            deleteSongsByIds(chunk)
        }
        deleteOrphanedAlbums()
        deleteOrphanedArtists()
        refreshAlbumSongCounts()
        refreshArtistTrackCounts()
    }

    @Query("SELECT id, content_uri_string AS contentUriString FROM songs WHERE source_type = 6")
    suspend fun getAllJellyfinSongUriMappings(): List<SongIdUriMapping>

    @Query("SELECT content_uri_string FROM songs WHERE id = :songId AND source_type = 6 LIMIT 1")
    suspend fun getJellyfinContentUriBySongId(songId: Long): String?

    @Query("SELECT COUNT(*) FROM songs WHERE source_type = 6")
    suspend fun getJellyfinSongCount(): Int

    @Transaction
    suspend fun deleteSongsAndRelatedData(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        songIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            deleteCrossRefsBySongIds(chunk)
            deleteFavoritesBySongIds(chunk)
            deleteLyricsBySongIds(chunk)
            deleteSongsByIds(chunk)
        }
        deleteOrphanedAlbums()
        deleteOrphanedArtists()
        refreshAlbumSongCounts()
        refreshArtistTrackCounts()
    }

    @Transaction
    suspend fun clearAllNavidromeSongs() {
        val navidromeSongIds = getAllNavidromeSongIds()
        if (navidromeSongIds.isEmpty()) return
        deleteSongsAndRelatedData(navidromeSongIds)
    }

    @Transaction
    suspend fun clearAllJellyfinSongs() {
        val jellyfinSongIds = getAllJellyfinSongIds()
        if (jellyfinSongIds.isEmpty()) return
        deleteSongsAndRelatedData(jellyfinSongIds)
    }

    /**
     * Incrementally sync music data: upsert new/modified songs and remove deleted ones.
     * More efficient than clear-and-replace for large libraries with few changes.
     */
    @Transaction
    suspend fun incrementalSyncMusicData(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>,
        deletedSongIds: List<Long>
    ) {
        if (deletedSongIds.isNotEmpty()) {
            deletedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
                deleteCrossRefsBySongIds(chunk)
                deleteFavoritesBySongIds(chunk)
                deleteLyricsBySongIds(chunk)
                deleteSongsByIds(chunk)
            }
        }

        insertArtists(artists)
        insertAlbums(albums)

        songs.chunked(SONG_BATCH_SIZE).forEach { chunk ->
            insertSongs(chunk)
        }

        val updatedSongIds = songs.map { it.id }
        updatedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            deleteCrossRefsBySongIds(chunk)
        }
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }

        deleteOrphanedAlbums()
        deleteOrphanedArtists()
        refreshAlbumSongCounts()
        refreshArtistTrackCounts()
    }

    @Query("SELECT DISTINCT parent_directory_path FROM songs")
    suspend fun getDistinctParentDirectories(): List<String>

    /**
     * Reactive variant of [getDistinctParentDirectories]. Re-emits whenever the songs
     * table changes (e.g. after a sync adds songs in new folders), so cached directory
     * filters stay consistent with the actual library instead of freezing at an early,
     * possibly-empty snapshot taken before the first sync completes.
     */
    @Query("SELECT DISTINCT parent_directory_path FROM songs")
    fun getDistinctParentDirectoriesFlow(): Flow<List<String>>

    // Song-list reads that can return more rows than one CursorWindow holds carry @Transaction.
    // Outside a transaction every window refill re-runs the query on a fresh snapshot, so a sync
    // deleting songs in between leaves the cursor short and crashes with
    // "Couldn't read row N from CursorWindow" (#272, #369).
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY title ASC
    """)
    fun getSongs(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE id IN (:songIds)")
    suspend fun getSongsByIdsListSimple(songIds: List<Long>): List<SongEntity>

    @Transaction
    @Query("SELECT * FROM songs WHERE id IN (:songIds)")
    suspend fun getSongsByIdsForSync(songIds: List<Long>): List<SongEntity>

    /**
     * Resolves the unified-table song id for a given content URI. Used when the
     * currently-playing song was loaded from a non-unified source and we need the
     * matching negative-Long id to position the song inside the library list.
     */
    @Query("SELECT id FROM songs WHERE content_uri_string = :contentUri LIMIT 1")
    suspend fun getSongIdByContentUri(contentUri: String): Long?

    /** Artwork URI of the album that the song with [contentUri] belongs to, if any. */
    @Query(
        """
        SELECT albums.album_art_uri_string FROM songs
        INNER JOIN albums ON albums.id = songs.album_id
        WHERE songs.content_uri_string = :contentUri
        LIMIT 1
        """
    )
    suspend fun getAlbumArtUriByContentUri(contentUri: String): String?

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.id = :songId
        """
    )
    fun getSongById(songId: Long): Flow<SongEntity?>

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.id = :songId
        """
    )
    suspend fun getSongByIdOnce(songId: Long): SongEntity?

    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.file_path = :path
        LIMIT 1
        """
    )
    suspend fun getSongByPath(path: String): SongEntity?

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE id IN (:songIds)
        AND (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
    """)
    fun getSongsByIds(
        songIds: List<Long>,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE album_id = :albumId
        ORDER BY
            CASE WHEN COALESCE(disc_number, 0) <= 0 THEN 1 ELSE disc_number END ASC,
            CASE WHEN track_number > 0 THEN 0 ELSE 1 END ASC,
            CASE WHEN track_number > 0 THEN track_number END ASC,
            title COLLATE NOCASE ASC,
            id ASC
    """)
    fun getSongsByAlbumId(albumId: Long): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE artist_id = :artistId ORDER BY title ASC")
    fun getSongsByArtistId(artistId: Long): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
    """)
    fun searchSongsMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND """ + SONG_SEARCH_LIKE_PREDICATE + """
        ORDER BY title, id
    """)
    fun searchSongsLike(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    fun searchSongs(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>> {
        val ftsFlow = searchSongsMatch(
            matchQuery = buildSongSearchMatchQuery(query),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter
        )
        val likeFlow = searchSongsLike(
            query = query.trim(),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter
        )
        return ftsFlow.combine(likeFlow) { ftsResults, likeResults ->
            val seen = LinkedHashMap<Long, SongEntity>(ftsResults.size + likeResults.size)
            ftsResults.forEach { seen.putIfAbsent(it.id, it) }
            likeResults.forEach { seen.putIfAbsent(it.id, it) }
            seen.values.toList()
        }
    }

    @Query("SELECT COUNT(*) FROM songs")
    fun getSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type != 0")
    fun getCloudSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCountOnce(): Int

    @Query("""
        SELECT
            file_path AS filePath,
            content_uri_string AS contentUriString,
            mime_type AS mimeType,
            duration,
            bitrate,
            sample_rate AS sampleRate,
            source_type AS sourceType
        FROM songs
    """)
    suspend fun getDeviceCapabilitySongRows(): List<DeviceCapabilitySongRow>

    /**
     * Single-pass audio aggregates for the diagnostic performance report.
     * Hi-res thresholds: > 48 kHz = hi-res, >= 176.4 kHz = ultra-hi-res.
     * Estimated bytes = bitrate(bps) * duration(ms) / 8000.
     */
    @Query("""
        SELECT
            COUNT(*) AS totalCount,
            COALESCE(SUM(CASE WHEN source_type = 0 THEN 1 ELSE 0 END), 0) AS localCount,
            COALESCE(SUM(CASE WHEN source_type != 0 THEN 1 ELSE 0 END), 0) AS cloudCount,
            COALESCE(SUM(CASE WHEN sample_rate > 48000 THEN 1 ELSE 0 END), 0) AS hiResCount,
            COALESCE(SUM(CASE WHEN sample_rate >= 176400 THEN 1 ELSE 0 END), 0) AS ultraHiResCount,
            COALESCE(SUM(CASE
                WHEN sample_rate > 48000
                    OR mime_type LIKE '%flac%'
                    OR mime_type LIKE '%alac%'
                    OR mime_type LIKE '%wav%'
                    OR mime_type LIKE '%aiff%'
                    OR mime_type LIKE '%ape%'
                THEN 1 ELSE 0 END), 0) AS likelyExpensiveCount,
            MAX(bitrate) AS maxBitrate,
            MIN(NULLIF(sample_rate, 0)) AS minSampleRate,
            MAX(sample_rate) AS maxSampleRate,
            MIN(CASE WHEN bitrate > 0 AND duration > 0 THEN bitrate * duration / 8000 END) AS estMinBytes,
            AVG(CASE WHEN bitrate > 0 AND duration > 0 THEN bitrate * duration / 8000 END) AS estAvgBytes,
            MAX(CASE WHEN bitrate > 0 AND duration > 0 THEN bitrate * duration / 8000 END) AS estMaxBytes
        FROM songs
    """)
    suspend fun getLibraryAudioStats(): LibraryAudioStatsRow

    /** Per-MIME song counts for the diagnostic performance report. */
    @Query("SELECT mime_type AS mimeType, COUNT(*) AS count FROM songs GROUP BY mime_type ORDER BY count DESC")
    suspend fun getMimeTypeCounts(): List<MimeTypeCountRow>

    /**
     * Returns random songs for efficient shuffle without loading all songs into memory.
     * Uses SQLite RANDOM() for true randomness.
     */
    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY RANDOM()
        LIMIT :limit
    """)
    suspend fun getRandomSongs(
        limit: Int,
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): List<SongEntity>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY title COLLATE NOCASE ASC, artist_name COLLATE NOCASE ASC, id ASC
        LIMIT 1
    """)
    suspend fun getFirstPlayableSong(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): SongEntity?

    // A whole-library read spans several CursorWindows, so it runs in a transaction (#272).
    // Lyrics are left out: a single long lyric can outgrow a CursorWindow, and the whole
    // library would hold every lyric in memory. Callers that need them load the song by id.
    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
    """)
    fun getAllSongs(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): Flow<List<SongEntity>>

    // Existence check with the same directory filter as getAllSongs, without
    // materializing the whole library (cloud songs with negative ids pass).
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM songs
            WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        )
    """)
    fun hasAnySong(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false
    ): Flow<Boolean>

    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE id IN (
            SELECT MIN(id)
            FROM songs
            WHERE album_art_uri_string IS NOT NULL
            AND album_art_uri_string != ''
            AND (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
            GROUP BY album_art_uri_string
        )
        ORDER BY title COLLATE NOCASE ASC, artist_name COLLATE NOCASE ASC, id ASC
    """)
    fun getDistinctAlbumArtSongs(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        ORDER BY """ + SONG_DATE_ADDED_MS + """ DESC, id DESC
        LIMIT :limit
    """)
    fun getHomeMixPreviewSongs(
        limit: Int,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT id, parent_directory_path, title, album_art_uri_string FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND source_type = 0
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
        )
        ORDER BY parent_directory_path ASC, title ASC
    """)
    fun getFolderSongs(
        allowedParentDirs: List<String> = emptyList(),
        applyDirectoryFilter: Boolean = false,
        filterMode: Int
    ): Flow<List<FolderSongRow>>

    @Query("""
        SELECT id FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND source_type = 0
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
        )
        ORDER BY """ + LIBRARY_SONG_ORDER + """
    """)
    suspend fun getSongIdsSorted(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null
    ): List<Long>

    @Query("""
        SELECT songs.id FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc') AND songs.track_number > 0
                THEN songs.track_number END ASC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
    """)
    suspend fun getFavoriteSongIdsSorted(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): List<Long>

    /**
     * Returns a PagingSource for songs, enabling efficient pagination for large libraries.
     * Room auto-generates the PagingSource implementation.
     */
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND source_type = 0
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
        )
        ORDER BY """ + LIBRARY_SONG_ORDER + """
    """)
    fun getSongsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null
    ): PagingSource<Int, SongEntity>

    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND source_type = 0
            )
            OR (
                :filterMode = 2
                AND source_type != 0
            )
        )
        ORDER BY """ + LIBRARY_SONG_ORDER + """
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getSongsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int,
        secondarySortOrder: String? = null
    ): List<SongEntity>

    /**
     * Returns a PagingSource for favorite songs, enabling efficient pagination.
     * Joins songs with favorites table and supports multi-sort.
     */
    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc') AND songs.track_number > 0
                THEN songs.track_number END ASC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
    """)
    fun getFavoriteSongsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int
    ): PagingSource<Int, SongEntity>

    /**
     * Returns all favorite songs as a list (for playback queue when shuffling).
     */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        ORDER BY songs.title COLLATE NOCASE ASC
    """)
    suspend fun getFavoriteSongsList(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): List<SongEntity>

    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        ORDER BY
            CASE WHEN :sortOrder = 'liked_title_az' THEN songs.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_title_za' THEN songs.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_artist' THEN songs.artist_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_artist_desc' THEN songs.artist_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'liked_album' THEN songs.album_name END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'liked_album_desc' THEN songs.album_name END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN COALESCE(songs.disc_number, 0) <= 0 THEN 1 ELSE songs.disc_number END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc')
                THEN CASE WHEN songs.track_number > 0 THEN 0 ELSE 1 END END ASC,
            CASE WHEN :sortOrder IN ('liked_album', 'liked_album_desc') AND songs.track_number > 0
                THEN songs.track_number END ASC,
            CASE WHEN :sortOrder = 'liked_date_liked' THEN favorites.timestamp END DESC,
            CASE WHEN :sortOrder = 'liked_date_liked_asc' THEN favorites.timestamp END ASC,
            songs.title COLLATE NOCASE ASC,
            songs.id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getFavoriteSongsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int
    ): List<SongEntity>

    /**
     * Returns the count of favorite songs (reactive).
     */
    @Query("""
        SELECT COUNT(*) FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
    """)
    fun getFavoriteSongCount(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): Flow<Int>

    /**
     * Returns a PagingSource for search results, enabling efficient pagination for large result sets.
     */
    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
    """)
    fun searchSongsPaginatedMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): PagingSource<Int, SongEntity>

    fun searchSongsPaginated(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): PagingSource<Int, SongEntity> = searchSongsPaginatedMatch(
        matchQuery = buildSongSearchMatchQuery(query),
        allowedParentDirs = allowedParentDirs,
        applyDirectoryFilter = applyDirectoryFilter
    )

    /**
     * Search songs with a result limit for non-paginated contexts (FTS).
     */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        INNER JOIN songs_fts ON songs_fts.rowid = songs.id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND songs_fts MATCH :matchQuery
        ORDER BY songs.title ASC
        LIMIT :limit
    """)
    fun searchSongsLimitedMatch(
        matchQuery: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    /**
     * LIKE-based fallback search for songs that FTS tokenization may miss.
     */
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND """ + SONG_SEARCH_LIKE_PREDICATE + """
        ORDER BY title, id
        LIMIT :limit
    """)
    fun searchSongsLimitedLike(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    @OptIn(ExperimentalCoroutinesApi::class)
    fun searchSongsLimited(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): Flow<List<SongEntity>> {
        val ftsFlow = searchSongsLimitedMatch(
            matchQuery = buildSongSearchMatchQuery(query),
            allowedParentDirs = allowedParentDirs,
            applyDirectoryFilter = applyDirectoryFilter,
            limit = limit
        )
        val trimmedQuery = query.trim()
        // Only run the full-table LIKE fallback when FTS did not fill the limit; if FTS already
        // returned `limit` items, LIKE rows would be discarded anyway by `take(limit)`.
        return ftsFlow.flatMapLatest { ftsResults ->
            if (ftsResults.size >= limit) {
                flowOf(ftsResults.take(limit))
            } else {
                searchSongsLimitedLike(
                    query = trimmedQuery,
                    allowedParentDirs = allowedParentDirs,
                    applyDirectoryFilter = applyDirectoryFilter,
                    limit = limit
                ).map { likeResults ->
                    val seen = LinkedHashMap<Long, SongEntity>(ftsResults.size + likeResults.size)
                    ftsResults.forEach { seen.putIfAbsent(it.id, it) }
                    likeResults.forEach { seen.putIfAbsent(it.id, it) }
                    seen.values.toList().take(limit)
                }
            }
        }
    }

    @Query("""
        SELECT songs.id, COALESCE(NULLIF(lyrics.content, ''), songs.lyrics) AS content
        FROM songs
        LEFT JOIN lyrics ON lyrics.songId = songs.id
        WHERE songs.id > :afterId
        AND (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND COALESCE(NULLIF(lyrics.content, ''), NULLIF(songs.lyrics, '')) IS NOT NULL
        ORDER BY songs.id
        LIMIT :limit
    """)
    suspend fun getSongLyricSearchBatch(
        afterId: Long,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        limit: Int
    ): List<SongLyricSearchRow>

    @Query("""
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
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun getAlbums(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        minTracks: Int
    ): Flow<List<AlbumEntity>>

    @Query("""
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
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY
            CASE WHEN :sortOrder = 'album_title_az' THEN albums.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_title_za' THEN albums.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_artist' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_artist_desc' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_release_year' THEN albums.year END DESC,
            CASE WHEN :sortOrder = 'album_release_year_asc' THEN albums.year END ASC,
            CASE WHEN :sortOrder = 'album_date_added' THEN albums.date_added END DESC,
            CASE WHEN :sortOrder = 'album_size_asc' THEN COUNT(songs.id) END ASC,
            CASE WHEN :sortOrder = 'album_size_desc' THEN COUNT(songs.id) END DESC,
            albums.title COLLATE NOCASE ASC,
            albums.artist_name COLLATE NOCASE ASC,
            albums.id ASC
    """)
    fun getAlbumsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int
    ): PagingSource<Int, AlbumEntity>

    @Query("""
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
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY
            CASE WHEN :sortOrder = 'album_title_az' THEN albums.title END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_title_za' THEN albums.title END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_artist' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE ASC,
            CASE WHEN :sortOrder = 'album_artist_desc' THEN COALESCE(NULLIF(TRIM(albums.album_artist), ''), albums.artist_name) END COLLATE NOCASE DESC,
            CASE WHEN :sortOrder = 'album_release_year' THEN albums.year END DESC,
            CASE WHEN :sortOrder = 'album_release_year_asc' THEN albums.year END ASC,
            CASE WHEN :sortOrder = 'album_date_added' THEN albums.date_added END DESC,
            CASE WHEN :sortOrder = 'album_size_asc' THEN COUNT(songs.id) END ASC,
            CASE WHEN :sortOrder = 'album_size_desc' THEN COUNT(songs.id) END DESC,
            albums.title COLLATE NOCASE ASC,
            albums.artist_name COLLATE NOCASE ASC,
            albums.id ASC
        LIMIT :limit OFFSET :offset
    """)
    suspend fun getAlbumsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int,
        offset: Int
    ): List<AlbumEntity>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            (
                SELECT COUNT(*)
                FROM songs
                WHERE songs.album_id = albums.id
            ) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year
        FROM albums
        WHERE albums.id = :albumId
        LIMIT 1
    """)
    fun getAlbumById(albumId: Long): Flow<AlbumEntity?>

    @Query("""
        SELECT
            albums.id AS id,
            albums.title AS title,
            albums.artist_name AS artist_name,
            albums.artist_id AS artist_id,
            albums.album_artist AS album_artist,
            albums.album_art_uri_string AS album_art_uri_string,
            (
                SELECT COUNT(*)
                FROM songs
                WHERE songs.album_id = albums.id
            ) AS song_count,
            albums.date_added AS date_added,
            albums.year AS year
        FROM albums
        WHERE albums.title LIKE '%' || :query || '%'
        AND song_count >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun searchAlbums(query: String, minTracks: Int = 1): Flow<List<AlbumEntity>>

    @Query("SELECT COUNT(*) FROM albums")
    fun getAlbumCount(): Flow<Int>

    @Query("""
        SELECT albums.* FROM albums
        WHERE EXISTS (
            SELECT 1 FROM songs WHERE songs.album_id = albums.id AND songs.source_type = 0
        )
    """)
    suspend fun getLocalAlbumsForSync(): List<AlbumEntity>

    @Query("""
        SELECT DISTINCT album_id AS albumId, album_name AS albumName,
            album_artist AS albumArtist, parent_directory_path AS parentDirectoryPath
        FROM songs
        WHERE source_type = 0 AND album_id IN (:albumIds)
    """)
    suspend fun getLocalAlbumGroupingSources(albumIds: List<Long>): List<LocalAlbumGroupingSource>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE source_type = 0 AND album_id IN (:albumIds)")
    suspend fun getLocalSongsByAlbumIdsForSync(albumIds: List<Long>): List<SongEntity>

    @Query("""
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
        FROM albums
        LEFT JOIN songs ON albums.id = songs.album_id
        WHERE albums.artist_id = :artistId
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year
        ORDER BY albums.title ASC
    """)
    fun getAlbumsByArtistId(artistId: Long): Flow<List<AlbumEntity>>

    @Query("""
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
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (albums.title LIKE '%' || :query || '%' OR albums.artist_name LIKE '%' || :query || '%')
        GROUP BY
            albums.id,
            albums.title,
            albums.artist_name,
            albums.artist_id,
            albums.album_artist,
            albums.album_art_uri_string,
            albums.date_added,
            albums.year
        HAVING COUNT(songs.id) >= :minTracks
        ORDER BY albums.title ASC
    """)
    fun searchAlbums(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        minTracks: Int
    ): Flow<List<AlbumEntity>>

    @Query("""
        SELECT DISTINCT artists.* FROM artists
        INNER JOIN songs ON artists.id = songs.artist_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        ORDER BY artists.name ASC
    """)
    fun getArtists(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<ArtistEntity>>

    @Query(LIBRARY_ARTISTS_SELECT + TRACK_ARTIST_JOIN + LIBRARY_ARTISTS_FILTER_AND_ORDER)
    fun getArtistsPaginated(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int = 1
    ): PagingSource<Int, ArtistEntity>

    /**
     * Album-artist variant of [getArtistsPaginated], used when "Group by Album Artist" is on.
     * Collapses the Artists tab onto each song's effective album artist (songs.album_artist_id)
     * instead of every track-level artist, so featured/compilation artists stop cluttering the
     * list. Counts are per-album-artist; sorting and source/directory filtering mirror the
     * track-artist query so toggling the preference only swaps which query backs the tab.
     */
    @Query(LIBRARY_ARTISTS_SELECT + ALBUM_ARTIST_JOIN + LIBRARY_ARTISTS_FILTER_AND_ORDER)
    fun getArtistsPaginatedByAlbumArtist(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        minTracks: Int = 1
    ): PagingSource<Int, ArtistEntity>

    @Query(LIBRARY_ARTISTS_SELECT + TRACK_ARTIST_JOIN + LIBRARY_ARTISTS_FILTER_AND_ORDER + " LIMIT :limit OFFSET :offset")
    suspend fun getArtistsPage(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        limit: Int,
        offset: Int,
        minTracks: Int = 1
    ): List<ArtistEntity>

    @Query(LIBRARY_ARTISTS_SELECT + ALBUM_ARTIST_JOIN + LIBRARY_ARTISTS_FILTER_AND_ORDER + " LIMIT :limit OFFSET :offset")
    suspend fun getArtistsPageByAlbumArtist(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int,
        sortOrder: String,
        limit: Int,
        offset: Int,
        minTracks: Int = 1
    ): List<ArtistEntity>

    /**
     * Unfiltered list of all artists (including those only reachable via cross-refs).
     */
    @Query("SELECT * FROM artists ORDER BY name ASC")
    fun getAllArtistsRaw(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun getArtistById(artistId: Long): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE name LIKE '%' || :query || '%' ORDER BY name ASC")
    fun searchArtists(query: String): Flow<List<ArtistEntity>>

    @Query("SELECT COUNT(*) FROM artists")
    fun getArtistCount(): Flow<Int>

    @Query("""
        SELECT DISTINCT artists.* FROM artists
        INNER JOIN songs ON artists.id = songs.artist_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        ORDER BY artists.name ASC
    """)
    suspend fun getAllArtistsList(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): List<ArtistEntity>

    /**
     * Unfiltered list of all artists (one-shot).
     */
    @Query("SELECT * FROM artists ORDER BY name ASC")
    suspend fun getAllArtistsListRaw(): List<ArtistEntity>

    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               COUNT(DISTINCT songs.id) AS track_count
        FROM songs
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND artists.name LIKE '%' || :query || '%'
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun searchArtists(
        query: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<ArtistEntity>>

    @Query("SELECT image_url FROM artists WHERE id = :artistId")
    suspend fun getArtistImageUrl(artistId: Long): String?

    @Query("SELECT image_url FROM artists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getArtistImageUrlByNormalizedName(name: String): String?

    @Query("UPDATE artists SET image_url = :imageUrl WHERE id = :artistId")
    suspend fun updateArtistImageUrl(artistId: Long, imageUrl: String)

    @Query("SELECT id FROM artists WHERE name = :name LIMIT 1")
    suspend fun getArtistIdByName(name: String): Long?

    @Query("SELECT id FROM artists WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun getArtistIdByNormalizedName(name: String): Long?

    @Query("SELECT MAX(id) FROM artists")
    suspend fun getMaxArtistId(): Long?

    @Query("UPDATE artists SET custom_image_uri = :uri WHERE id = :artistId")
    suspend fun updateArtistCustomImage(artistId: Long, uri: String?)

    @Query("SELECT custom_image_uri FROM artists WHERE id = :artistId")
    suspend fun getArtistCustomImage(artistId: Long): String?

    /**
     * Resolve indexed artist IDs first, then look up their paths by primary key. CROSS JOIN
     * keeps SQLite from scanning every local song via source_type for each artist in a list.
     */
    @Query("""
        SELECT DISTINCT songs.parent_directory_path FROM (
            SELECT id AS song_id FROM songs WHERE artist_id = :artistId
            UNION
            SELECT id AS song_id FROM songs WHERE album_artist_id = :artistId
            UNION
            SELECT song_id FROM song_artist_cross_ref WHERE artist_id = :artistId
        ) AS artist_songs
        CROSS JOIN songs ON songs.id = artist_songs.song_id
        WHERE songs.source_type = 0 AND songs.parent_directory_path != ''
        ORDER BY songs.parent_directory_path
        LIMIT :limit
    """)
    suspend fun getLocalArtistDirectories(artistId: Long, limit: Int): List<String>

    /**
     * Songs whose genre value matches the LIKE [pattern]. This is only a prefilter for one genre:
     * a value can list several genres, so callers keep the rows whose split genres really contain
     * it (see GenreParser.likePattern and GenreParser.matches).
     *
     * Values holding a NUL, such as an ID3v2.4 "Rock<NUL>Pop" list, are always returned: SQLite's
     * LIKE stops reading at the first NUL, so "%Pop%" alone would miss that song.
     */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (genre LIKE :pattern OR instr(genre, char(0)) > 0)
        ORDER BY title ASC
    """)
    fun getSongsWithGenreLike(
        pattern: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    /**
     * Songs that may have no genre: no value, one made only of [noGenreCharacters] (pass
     * GenreParser.noGenreCharacters: separators, '&' and whitespace), an "unknown" placeholder,
     * or any value holding a NUL, which SQLite can neither trim nor LIKE-match past. Callers keep
     * the rows whose value splits into no genre at all.
     */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        AND (
            genre IS NULL
            OR TRIM(genre, :noGenreCharacters) = ''
            OR genre LIKE '%unknown%'
            OR instr(genre, char(0)) > 0
        )
        ORDER BY title ASC
    """)
    fun getUnknownGenreSongCandidates(
        noGenreCharacters: String,
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT genre AS genre, COUNT(*) AS songCount FROM songs
        WHERE (:applyDirectoryFilter = 0 OR id < 0 OR parent_directory_path IN (:allowedParentDirs))
        GROUP BY genre
    """)
    fun getGenreSongCounts(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean
    ): Flow<List<GenreSongCountRow>>

    @Query("SELECT DISTINCT album_art_uri_string FROM songs WHERE album_art_uri_string IS NOT NULL")
    fun getAllUniqueAlbumArtUrisFromSongs(): Flow<List<String>>

    @Query("DELETE FROM albums WHERE NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id)")
    suspend fun deleteOrphanedAlbums()

    /**
     * An artist is only orphaned when nothing references it: not the cross-ref table, not
     * songs.artist_id, and not songs.album_artist_id. The songs.artist_id check is load-bearing
     * — the songs FK is declared ON DELETE SET NULL but the column is NOT NULL, so deleting an
     * artist a song still points at would abort with a constraint error instead of nulling. The
     * album_artist_id check keeps album-artist-only rows (e.g. "Various Artists", which never
     * appear as a track artist and so have no cross-ref) alive for the "Group by Album Artist" tab.
     */
    @Query("""
        DELETE FROM artists
        WHERE NOT EXISTS (SELECT 1 FROM song_artist_cross_ref WHERE song_artist_cross_ref.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_artist_id = artists.id)
    """)
    suspend fun deleteOrphanedArtists()

    @Query("UPDATE songs SET is_favorite = :isFavorite WHERE id = :songId")
    suspend fun setFavoriteStatus(songId: Long, isFavorite: Boolean)

    @Query("SELECT is_favorite FROM songs WHERE id = :songId")
    suspend fun getFavoriteStatus(songId: Long): Boolean?

    @Transaction
    suspend fun toggleFavoriteStatus(songId: Long): Boolean {
        val currentStatus = getFavoriteStatus(songId) ?: false
        val newStatus = !currentStatus
        setFavoriteStatus(songId, newStatus)
        return newStatus
    }

    @Query("""
        UPDATE songs
        SET title = :title,
            artist_name = :artist,
            artist_id = :artistId,
            artists_json = :artistsJson,
            album_name = :album,
            genre = :genre,
            track_number = :trackNumber,
            disc_number = :discNumber,
            title_user_edited = 1,
            artist_user_edited = 1,
            album_user_edited = 1,
            genre_user_edited = 1
        WHERE id = :songId
    """)
    suspend fun updateSongMetadata(
        songId: Long,
        title: String,
        artist: String,
        artistId: Long,
        artistsJson: String?,
        album: String,
        genre: String?,
        trackNumber: Int,
        discNumber: Int?
    )

    @Transaction
    suspend fun updateSongMetadataAndArtistLinks(
        songId: Long,
        title: String,
        artist: String,
        artistId: Long,
        artistsJson: String?,
        album: String,
        genre: String?,
        trackNumber: Int,
        discNumber: Int?,
        artistsToEnsure: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        if (artistsToEnsure.isNotEmpty()) {
            insertArtistsIgnoreConflicts(artistsToEnsure)
        }

        updateSongMetadata(
            songId = songId,
            title = title,
            artist = artist,
            artistId = artistId,
            artistsJson = artistsJson,
            album = album,
            genre = genre,
            trackNumber = trackNumber,
            discNumber = discNumber
        )

        deleteCrossRefsForSong(songId)
        if (crossRefs.isNotEmpty()) {
            crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
                insertSongArtistCrossRefs(chunk)
            }
        }

        deleteOrphanedArtists()
        refreshArtistTrackCounts()
    }

    @Query("UPDATE songs SET album_art_uri_string = :albumArtUri WHERE id = :songId")
    suspend fun updateSongAlbumArt(songId: Long, albumArtUri: String?)

    /**
     * Stores canonical MusicBrainz identifiers and fills only metadata that is currently absent.
     * Existing user/library names are deliberately preserved; choosing a match must not silently
     * regroup albums or artists in the local library.
     */
    @Query(
        """
        UPDATE songs
        SET title = CASE
                WHEN TRIM(title) = '' OR LOWER(title) = 'unknown title' THEN :title
                ELSE title
            END,
            artist_name = CASE
                WHEN TRIM(artist_name) = '' OR LOWER(artist_name) = 'unknown artist' THEN :artist
                ELSE artist_name
            END,
            album_name = CASE
                WHEN TRIM(album_name) = '' OR LOWER(album_name) = 'unknown album' THEN :album
                ELSE album_name
            END,
            year = CASE WHEN year <= 0 THEN :year ELSE year END,
            mb_recording_id = :recordingId,
            mb_release_id = :releaseId,
            mb_artist_id = :artistId
        WHERE id = :songId
        """
    )
    suspend fun applyMusicBrainzMatch(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        year: Int,
        recordingId: String,
        releaseId: String?,
        artistId: String?
    )

    @Query("UPDATE songs SET lyrics = :lyrics WHERE id = :songId")
    suspend fun updateLyrics(songId: Long, lyrics: String)

    @Query("UPDATE songs SET lyrics = NULL WHERE id = :songId")
    suspend fun resetLyrics(songId: Long)

    @Query("UPDATE songs SET lyrics = NULL")
    suspend fun resetAllLyrics()

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs")
    suspend fun getAllSongsList(): List<SongEntity>

    @Query("SELECT id, title, artist_name, album_name, duration FROM songs WHERE source_type = 0")
    suspend fun getAllLocalSongSummaries(): List<SongSummary>

    @Query("SELECT album_art_uri_string FROM songs WHERE id=:id")
    suspend fun getAlbumArtUriById(id: Long) : String?

    @Query("DELETE FROM songs WHERE id=:id")
    suspend fun deleteById(id: Long)

    @Query("""
    SELECT mime_type AS mimeType,
           bitrate,
           sample_rate AS sampleRate
    FROM songs
    WHERE id = :id
    """)
    suspend fun getAudioMetadataById(id: Long): AudioMeta?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSongArtistCrossRefs(crossRefs: List<SongArtistCrossRef>)

    @Query("SELECT * FROM song_artist_cross_ref")
    fun getAllSongArtistCrossRefs(): Flow<List<SongArtistCrossRef>>

    @Query("SELECT * FROM song_artist_cross_ref")
    suspend fun getAllSongArtistCrossRefsList(): List<SongArtistCrossRef>

    @Query("DELETE FROM song_artist_cross_ref")
    suspend fun clearAllSongArtistCrossRefs()

    @Query("DELETE FROM song_artist_cross_ref WHERE song_id = :songId")
    suspend fun deleteCrossRefsForSong(songId: Long)

    @Query("DELETE FROM song_artist_cross_ref WHERE artist_id = :artistId")
    suspend fun deleteCrossRefsForArtist(artistId: Long)

    /**
     * Get all artists for a specific song using the junction table.
     */
    @Query("""
        SELECT artists.* FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name ASC
    """)
    fun getArtistsForSong(songId: Long): Flow<List<ArtistEntity>>

    /**
     * Get all artists for a specific song (one-shot).
     */
    @Query("""
        SELECT artists.* FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name ASC
    """)
    suspend fun getArtistsForSongList(songId: Long): List<ArtistEntity>

    /**
     * Get all songs for a specific artist: every song the artist takes part in, whether as a
     * track artist (junction table, or the primary [SongEntity.artistId] when no cross-ref row
     * exists) or as the effective album artist ([SongEntity.albumArtistId]).
     *
     * The union is deliberate and independent of "Group by Album Artist", which only collapses
     * the Artists tab. Filtering by album artist alone made the detail screen empty for a track
     * artist who is nobody's album artist, and hid guest tracks of an artist who is both
     * (issues #292/#299); filtering by the junction table alone made album-artist-only entries
     * such as "Various Artists" empty. UNION deduplicates songs matched through several roles.
     * Each branch resolves through an index (artist_id, album_artist_id, cross-ref artist_id)
     * and CROSS JOIN keeps SQLite from scanning every song, as in [getLocalArtistDirectories].
     * Lyrics are left out, as in [getAllSongs].
     */
    @Transaction
    @Query(ARTIST_SONGS_QUERY)
    fun getSongsForArtist(artistId: Long): Flow<List<SongEntity>>

    /**
     * Get all songs for a specific artist (one-shot). Same union as [getSongsForArtist].
     */
    @Transaction
    @Query(ARTIST_SONGS_QUERY)
    suspend fun getSongsForArtistList(artistId: Long): List<SongEntity>

    /**
     * Get the cross-references for a specific song.
     */
    @Query("SELECT * FROM song_artist_cross_ref WHERE song_id = :songId")
    suspend fun getCrossRefsForSong(songId: Long): List<SongArtistCrossRef>

    /**
     * Get the primary artist for a song.
     */
    @Query("""
        SELECT artists.id AS artist_id, artists.name FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId AND song_artist_cross_ref.is_primary = 1
        LIMIT 1
    """)
    suspend fun getPrimaryArtistForSong(songId: Long): PrimaryArtistInfo?

    /**
     * Get song count for an artist from the junction table.
     */
    @Query("SELECT COUNT(*) FROM song_artist_cross_ref WHERE artist_id = :artistId")
    suspend fun getSongCountForArtist(artistId: Long): Int

    /**
     * Get all artists with their song counts computed from the junction table.
     */
    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               COUNT(DISTINCT song_artist_cross_ref.song_id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun getArtistsWithSongCounts(): Flow<List<ArtistEntity>>

    /**
     * Get all artists with song counts, filtered by allowed directories.
     */
    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               COUNT(DISTINCT songs.id) AS track_count
        FROM songs
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE (:applyDirectoryFilter = 0 OR songs.id < 0 OR songs.parent_directory_path IN (:allowedParentDirs))
        AND (
            :filterMode = 0
            OR (
                :filterMode = 1
                AND songs.source_type = 0
            )
            OR (
                :filterMode = 2
                AND songs.source_type != 0
            )
        )
        GROUP BY artists.id
        ORDER BY artists.name ASC
    """)
    fun getArtistsWithSongCountsFiltered(
        allowedParentDirs: List<String>,
        applyDirectoryFilter: Boolean,
        filterMode: Int
    ): Flow<List<ArtistEntity>>

    /**
     * Clear all music data including cross-references.
     */
    @Transaction
    suspend fun clearAllMusicDataWithCrossRefs() {
        clearAllSongArtistCrossRefs()
        clearAllSongs()
        clearAllAlbums()
        clearAllArtists()
    }

    /**
     * Insert music data with cross-references in a single transaction.
     * Uses chunked inserts for cross-refs to avoid SQLite variable limits.
     */
    @Transaction
    suspend fun insertMusicDataWithCrossRefs(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }
    }

    @Transaction
    suspend fun rebuildLocalMusicDataWithCrossRefs(
        songs: List<SongEntity>,
        albums: List<AlbumEntity>,
        artists: List<ArtistEntity>,
        crossRefs: List<SongArtistCrossRef>
    ) {
        deleteLocalSongArtistCrossRefs()
        deleteLocalFavorites()
        deleteLocalLyrics()
        clearLocalSongs()
        deleteOrphanedAlbums()
        deleteOrphanedArtists()

        insertArtists(artists)
        insertAlbums(albums)
        insertSongs(songs)
        crossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }
        refreshAlbumSongCounts()
        refreshArtistTrackCounts()
    }

    @Transaction
    suspend fun updateArtistImageUrls(updates: Map<Long, String>) {
        if (updates.isEmpty()) return
        updates.forEach { (artistId, imageUrl) ->
            updateArtistImageUrl(artistId, imageUrl)
        }
    }

    companion object {
        /**
         * SQLite has a limit on the number of variables per statement (default 999, higher in newer versions).
         * Each SongArtistCrossRef insert uses 3 variables (songId, artistId, isPrimary).
         * The batch size is calculated so that batchSize * 3 <= SQLITE_MAX_VARIABLE_NUMBER.
         */
        private const val SQLITE_MAX_VARIABLE_NUMBER = 999
        private const val CROSS_REF_FIELDS_PER_OBJECT = 3
        val CROSS_REF_BATCH_SIZE: Int = SQLITE_MAX_VARIABLE_NUMBER / CROSS_REF_FIELDS_PER_OBJECT

        /** Safe bind-variable chunk size for single-column IN (...) clauses on API 30+. */
        const val ARTIST_ID_BATCH_SIZE = 900

        /**
         * Batch size for song inserts during incremental sync.
         * Allows database reads to interleave with writes for better UX.
         */
        const val SONG_BATCH_SIZE = 500
    }
}

data class SongIdUriMapping(
    val id: Long,
    val contentUriString: String
)

data class NavidromeSongUris(
    val id: Long,
    val contentUriString: String,
    val albumArtUriString: String?
)

data class AlbumArtUri(
    val id: Long,
    val albumArtUriString: String
)
