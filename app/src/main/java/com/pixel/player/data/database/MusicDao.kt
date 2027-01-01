package com.pixel.player.data.database

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.RoomWarnings
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SimpleSQLiteQuery
import androidx.sqlite.db.SupportSQLiteQuery
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.youtube.library.RecordingTitle
import com.pixel.player.utils.AudioMeta
import com.pixel.player.utils.foldText
import kotlinx.coroutines.flow.Flow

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
    songs.mb_artist_id AS mb_artist_id,
    songs.is_explicit AS is_explicit,
    songs.cue_start_ms AS cue_start_ms,
    songs.cue_end_ms AS cue_end_ms
"""

private const val SONG_LIST_PROJECTION = """
    id, title, artist_name, artist_id, album_artist, album_artist_id, album_name, album_id,
    content_uri_string, album_art_uri_string, duration, genre, file_path,
    parent_directory_path, is_favorite, NULL AS lyrics, track_number, disc_number,
    year, date_added, mime_type, bitrate, sample_rate, artists_json, source_type,
    media_store_date_added, media_store_date_modified, title_user_edited,
    artist_user_edited, album_user_edited, genre_user_edited,
    mb_recording_id, mb_release_id, mb_artist_id, is_explicit, cue_start_ms, cue_end_ms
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
    ORDER BY songs.title_folded, songs.id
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

/** An album with files on the device that may be the one some songs of YouTube Music are from. */
data class LocalAlbumMatch(
    val id: Long,
    val title: String,
    val titleKey: String,
    val artistName: String,
    val albumArtist: String?,
    val localSongCount: Int,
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

/** Songs of one primary artist that carry the same artist credit, letter case included. */
data class ArtistCreditRow(
    val artistId: Long,
    val name: String,
    val songCount: Int
)

/** Songs per distinct raw genre value; one value can still hold several genres. */
data class GenreSongCountRow(
    val genre: String?,
    val songCount: Int
)

// The queries for lists leave out columns no list reads, such as the folded names.
@Suppress(RoomWarnings.QUERY_MISMATCH)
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

    @Query("SELECT DISTINCT artist_id FROM song_artist_cross_ref WHERE song_id IN (:songIds)")
    suspend fun getArtistIdsForSongs(songIds: List<Long>): List<Long>

    @Query("SELECT id FROM artists")
    suspend fun getAllArtistIds(): List<Long>

    @Query("UPDATE artists SET name = :name, name_folded = :nameFolded WHERE id = :artistId")
    suspend fun updateArtistName(artistId: Long, name: String, nameFolded: String = foldText(name))

    @Query("""
        SELECT artist_id AS artistId, artist_name AS name, COUNT(*) AS songCount
        FROM songs
        WHERE artist_id IN (:artistIds)
        GROUP BY artist_id, artist_name COLLATE BINARY
    """)
    suspend fun getArtistCredits(artistIds: List<Long>): List<ArtistCreditRow>

    /**
     * Songs can spell one artist differently ("The Weeknd", "THE WEEKND"). The artist shows the
     * spelling most of its songs use, so a single odd tag doesn't rename it and corrected tags do.
     * With equal counts the spelling with more lowercase letters wins, whatever was written last.
     */
    suspend fun refreshArtistNames(artistIds: List<Long>) {
        artistIds.chunked(ARTIST_ID_BATCH_SIZE).forEach { chunk ->
            val storedNames = getArtistsByIds(chunk).associate { it.id to it.name }
            getArtistCredits(chunk)
                // A credit such as "A feat. B" belongs to A but doesn't spell A's name.
                .filter { ArtistIds.forName(it.name) == it.artistId }
                .groupBy { it.artistId }
                .forEach { (artistId, credits) ->
                    val name = credits
                        .maxWith(
                            compareBy<ArtistCreditRow>(
                                { it.songCount },
                                { it.name.count(Char::isLowerCase) },
                                { it.name }
                            )
                        )
                        .name.trim()
                    if (name != storedNames[artistId]) updateArtistName(artistId, name)
                }
        }
    }

    /**
     * Inserts [songs] or updates their rows. A sync reads the library long before it writes it
     * back, so what the user can change in between is taken from the database here: the like comes
     * from the favorites table, whatever [SongEntity.isFavorite] says, and stored MusicBrainz ids
     * stay unless the song brings its own. A server song without a year keeps the one its match
     * filled in. Songs that had left the library count as back in it.
     */
    @Transaction
    suspend fun insertSongs(songs: List<SongEntity>) {
        songs.chunked(SONG_INSERT_BATCH_SIZE).forEach { chunk ->
            val ids = chunk.map { it.id }
            val storedIds = getStoredMusicBrainzIds(ids).associateBy { it.songId }
            val rows = if (storedIds.isEmpty()) chunk else chunk.map { song ->
                val stored = storedIds[song.id] ?: return@map song
                val year = if (song.year > 0 || song.sourceType == SourceType.LOCAL) song.year else stored.year
                if (song.mbRecordingId != null) {
                    if (year == song.year) song else song.copy(year = year)
                } else {
                    song.copy(
                        year = year,
                        mbRecordingId = stored.recordingId,
                        mbReleaseId = stored.releaseId,
                        mbArtistId = stored.artistId
                    )
                }
            }
            val insertResults = insertSongsIgnoreConflicts(rows)
            val songsToUpdate = rows.filterIndexed { index, _ -> insertResults[index] == -1L }
            if (songsToUpdate.isNotEmpty()) updateSongs(songsToUpdate)
            refreshFavoriteFlags(ids)
            deleteRemovedSongs(ids)
            deleteHiddenArtists(ids.map(Long::toString))
        }
    }

    /** The MusicBrainz ids of the songs among [songIds] that have them, in the library or removed. */
    @Query("""
        SELECT id AS songId, mb_recording_id AS recordingId, mb_release_id AS releaseId, mb_artist_id AS artistId, year
        FROM songs WHERE id IN (:songIds) AND mb_recording_id IS NOT NULL
        UNION ALL
        SELECT song_id, mb_recording_id, mb_release_id, mb_artist_id, 0
        FROM removed_songs WHERE song_id IN (:songIds) AND mb_recording_id IS NOT NULL
    """)
    suspend fun getStoredMusicBrainzIds(songIds: List<Long>): List<SongMusicBrainzIds>

    @Query("""
        UPDATE songs
        SET is_favorite = EXISTS (
            SELECT 1 FROM favorites WHERE favorites.songId = songs.id AND favorites.isFavorite = 1
        )
        WHERE id IN (:songIds) AND is_favorite != EXISTS (
            SELECT 1 FROM favorites WHERE favorites.songId = songs.id AND favorites.isFavorite = 1
        )
    """)
    suspend fun refreshFavoriteFlags(songIds: List<Long>)

    @Query("DELETE FROM removed_songs WHERE song_id IN (:songIds)")
    suspend fun deleteRemovedSongs(songIds: List<Long>)

    /** The songs the user hid, see [RemovedSongEntity.hiddenAt]. */
    @Query("SELECT song_id FROM removed_songs WHERE hidden_at IS NOT NULL")
    suspend fun getHiddenSongIds(): List<Long>

    /**
     * The songs a scan must not store. It can have listed a file before the user hid the song. Only
     * local songs, which have positive ids, can be hidden.
     */
    suspend fun hiddenSongIdsFor(songs: List<SongEntity>): Set<Long> =
        if (songs.any { it.id > 0L }) getHiddenSongIds().toHashSet() else emptySet()

    @Query("DELETE FROM removed_songs")
    suspend fun deleteAllRemovedSongs()

    /**
     * Notes the artists of [songIds], which are about to leave the library, under [account] or,
     * without one, under each song's id. See [HiddenArtistEntity].
     */
    @Query("""
        INSERT OR IGNORE INTO hidden_artists (owner, artist_id)
        SELECT COALESCE(:account, CAST(song_id AS TEXT)), artist_id
        FROM song_artist_cross_ref WHERE song_id IN (:songIds)
        UNION
        SELECT COALESCE(:account, CAST(id AS TEXT)), artist_id FROM songs WHERE id IN (:songIds)
        UNION
        SELECT COALESCE(:account, CAST(id AS TEXT)), album_artist_id FROM songs WHERE id IN (:songIds)
    """)
    suspend fun recordHiddenArtists(songIds: List<Long>, account: String?)

    @Query("SELECT * FROM hidden_artists WHERE owner IN (:owners)")
    suspend fun getHiddenArtists(owners: List<String>): List<HiddenArtistEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertHiddenArtists(artists: List<HiddenArtistEntity>)

    @Query("DELETE FROM hidden_artists WHERE owner IN (:owners)")
    suspend fun deleteHiddenArtists(owners: List<String>)

    /** Forgets the artists of hidden local songs. Their custom images stay. */
    @Query("DELETE FROM hidden_artists WHERE instr(owner, '://') = 0")
    suspend fun deleteHiddenArtistsOfLocalSongs()

    /** Keeps the artists of hidden local songs with the songs when they get [newIds], by old id. */
    @Transaction
    suspend fun moveHiddenSongArtists(newIds: Map<Long, Long>) {
        val newOwners = newIds.entries.associate { (oldId, newId) -> oldId.toString() to newId.toString() }
        val chunks = newOwners.keys.chunked(ARTIST_ID_BATCH_SIZE)
        // Read everything first: a new id can be another song's old one.
        val moved = chunks.flatMap { getHiddenArtists(it) }
            .map { it.copy(owner = newOwners.getValue(it.owner)) }
        chunks.forEach { deleteHiddenArtists(it) }
        insertHiddenArtists(moved)
    }

    /** [releaseHiddenArtists] for local songs that won't return under the ids [songIds]. */
    suspend fun releaseHiddenSongs(songIds: Collection<Long>) = releaseHiddenArtists(songIds.map(Long::toString))

    /**
     * Forgets the hidden artists of [owners], whose songs are back or gone for good, and drops the
     * custom images of those that no song credits any more, in the library or hidden.
     */
    @Transaction
    suspend fun releaseHiddenArtists(owners: List<String>) {
        val artistIds = HashSet<Long>()
        owners.chunked(ARTIST_ID_BATCH_SIZE).forEach { chunk ->
            getHiddenArtists(chunk).mapTo(artistIds) { it.artistId }
            deleteHiddenArtists(chunk)
        }
        if (artistIds.isEmpty()) return
        artistIds.chunked(ARTIST_ID_BATCH_SIZE).forEach { clearCustomImagesOfUnusedArtists(it) }
        deleteOrphanedArtists()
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

    @Query("SELECT id FROM songs WHERE source_type = 0 AND cue_start_ms IS NULL")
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

    @Query("DELETE FROM lyrics_lookups WHERE songId IN (:songIds)")
    suspend fun deleteLyricsLookupsBySongIds(songIds: List<Long>)

    @Query("DELETE FROM lyrics_lookups WHERE songId IN (SELECT id FROM songs WHERE source_type = 0)")
    suspend fun deleteLocalLyricsLookups()

    @Query("""
        UPDATE artists
        SET track_count = (
            SELECT COUNT(*)
            FROM song_artist_cross_ref
            WHERE song_artist_cross_ref.artist_id = artists.id
        )
    """)
    suspend fun refreshArtistTrackCounts()

    @Query("""
        UPDATE artists
        SET track_count = (
            SELECT COUNT(*)
            FROM song_artist_cross_ref
            WHERE song_artist_cross_ref.artist_id = artists.id
        )
        WHERE id IN (:artistIds)
    """)
    suspend fun refreshArtistTrackCountsByIds(artistIds: List<Long>)

    @Query("""
        UPDATE albums
        SET song_count = (
            SELECT COUNT(*)
            FROM songs
            WHERE songs.album_id = albums.id
        )
    """)
    suspend fun refreshAlbumSongCounts()

    @Query("""
        UPDATE albums
        SET song_count = (
            SELECT COUNT(*)
            FROM songs
            WHERE songs.album_id = albums.id
        )
        WHERE id IN (:albumIds)
    """)
    suspend fun refreshAlbumSongCountsByIds(albumIds: List<Long>)

    @RawQuery
    suspend fun runPragma(query: SupportSQLiteQuery): Int

    @Query("SELECT id FROM songs WHERE source_type = 5")
    suspend fun getAllNavidromeSongIds(): List<Long>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type = 5")
    suspend fun getNavidromeSongCount(): Int

    @Query("SELECT id FROM songs WHERE source_type = 6")
    suspend fun getAllJellyfinSongIds(): List<Long>

    @Transaction
    @Query("SELECT * FROM songs WHERE source_type = 6")
    suspend fun getAllJellyfinSongs(): List<SongEntity>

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

    @Transaction
    @Query("""
        SELECT * FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongsWithUriPrefix(uriPrefix: String): List<SongEntity>

    @Query("""
        SELECT COUNT(*) FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongCountWithUriPrefix(uriPrefix: String): Int

    @Query("""
        SELECT EXISTS (
            SELECT 1 FROM songs
            WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
        )
    """)
    fun hasNavidromeSongsWithUriPrefix(uriPrefix: String): Flow<Boolean>

    @Query("""
        SELECT id, content_uri_string AS contentUriString FROM songs
        WHERE source_type = 5 AND substr(content_uri_string, 1, length(:uriPrefix)) = :uriPrefix
    """)
    suspend fun getNavidromeSongUriMappingsWithUriPrefix(uriPrefix: String): List<SongIdUriMapping>

    /**
     * Takes [songIds] out of the library but keeps their likes and lyrics, for an account that is
     * switched off or files that are hidden: the songs come back under the same ids. Artists left
     * without songs keep their custom image, see [HiddenArtistEntity]; [account] is the start of
     * the song URIs when these are the songs of a server account.
     */
    @Transaction
    suspend fun hideSongsKeepingUserData(songIds: List<Long>, account: String? = null) {
        if (songIds.isEmpty()) return
        val artistIds = LinkedHashSet<Long>()
        songIds.chunked(HIDDEN_SONG_BATCH_SIZE).forEach { chunk ->
            artistIds += getArtistIdsForSongs(chunk)
            recordHiddenArtists(chunk, account)
            deleteCrossRefsBySongIds(chunk)
            deleteSongsByIds(chunk)
        }
        deleteOrphanedAlbums()
        deleteOrphanedArtists()
        refreshArtistNames(artistIds.toList())
        refreshAlbumSongCounts()
        refreshArtistTrackCounts()
    }

    @Query("SELECT id, content_uri_string AS contentUriString FROM songs WHERE source_type = 6")
    suspend fun getAllJellyfinSongUriMappings(): List<SongIdUriMapping>

    @Query("SELECT content_uri_string FROM songs WHERE id = :songId AND source_type = 6 LIMIT 1")
    suspend fun getJellyfinContentUriBySongId(songId: Long): String?

    @Query("SELECT COUNT(*) FROM songs WHERE source_type = 6")
    suspend fun getJellyfinSongCount(): Int

    /** The songs saved from YouTube Music. */
    @Query("SELECT id FROM songs WHERE source_type = 7")
    fun observeYouTubeSongIds(): Flow<List<Long>>

    /** Fills in the length of a saved song that was unknown when it was saved. */
    @Query("UPDATE songs SET duration = :duration WHERE id = :songId AND source_type = 7 AND duration <= 0")
    suspend fun fillYouTubeSongDuration(songId: Long, duration: Long)

    /** Those of [songIds] that are in the library. */
    @Query("SELECT id FROM songs WHERE id IN (:songIds)")
    suspend fun getStoredSongIds(songIds: List<Long>): List<Long>

    /** Songs on the device whose title has one of [titleKeys], see [SongEntity.titleKey]. */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE title_key IN (:titleKeys) AND source_type = 0
        AND """ + IN_INCLUDED_FOLDER + """
    """)
    suspend fun getLocalSongsByTitleKeys(titleKeys: List<String>): List<SongEntity>

    /** [getLocalSongsByTitleKeys], again whenever songs change. */
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE title_key IN (:titleKeys) AND source_type = 0
        AND """ + IN_INCLUDED_FOLDER + """
    """)
    fun observeLocalSongsByTitleKeys(titleKeys: List<String>): Flow<List<SongEntity>>

    /** The albums with files on the device whose title has one of [titleKeys], see [AlbumEntity.titleKey]. */
    @Query("""
        SELECT albums.id AS id, albums.title AS title, albums.title_key AS titleKey,
            albums.artist_name AS artistName, albums.album_artist AS albumArtist,
            (SELECT COUNT(*) FROM songs WHERE songs.album_id = albums.id AND songs.source_type = 0) AS localSongCount
        FROM albums
        WHERE albums.title_key IN (:titleKeys)
            AND EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id AND songs.source_type = 0)
    """)
    suspend fun getLocalAlbumsByTitleKeys(titleKeys: List<String>): List<LocalAlbumMatch>

    @Query("UPDATE songs SET album_id = :albumId, album_name = :title, album_name_folded = :titleFolded WHERE id IN (:songIds)")
    suspend fun moveSongsToAlbum(
        songIds: List<Long>,
        albumId: Long,
        title: String,
        titleFolded: String = foldText(title)
    )

    /** Those of [albumIds] that have other songs than saved ones of YouTube Music, which only follow those. */
    @Query("SELECT DISTINCT album_id FROM songs WHERE album_id IN (:albumIds) AND source_type != 7")
    suspend fun getAlbumIdsOfOwnSongs(albumIds: List<Long>): List<Long>

    /**
     * Deletes [songIds] for good, with their likes and lyrics, and the custom images of the
     * artists that only these songs had.
     */
    @Transaction
    suspend fun deleteSongsAndRelatedData(songIds: List<Long>) {
        if (songIds.isEmpty()) return
        val artistIds = LinkedHashSet<Long>()
        val artistsWithCustomImage = HashSet<Long>()
        songIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            artistIds += getArtistIdsForSongs(chunk)
            artistsWithCustomImage += getCustomImageArtistIdsOfSongs(chunk)
            deleteCrossRefsBySongIds(chunk)
            deleteFavoritesBySongIds(chunk)
            deleteLyricsBySongIds(chunk)
            deleteLyricsLookupsBySongIds(chunk)
            deleteRemovedSongs(chunk)
            deleteSongsByIds(chunk)
        }
        deleteOrphanedAlbums()
        artistsWithCustomImage.chunked(ARTIST_ID_BATCH_SIZE).forEach { chunk ->
            clearCustomImagesOfUnusedArtists(chunk)
        }
        releaseHiddenSongs(songIds)
        deleteOrphanedArtists()
        refreshArtistNames(artistIds.toList())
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
        val hiddenIds = hiddenSongIdsFor(songs)
        val shownSongs = if (hiddenIds.isEmpty()) songs else songs.filter { it.id !in hiddenIds }
        val shownCrossRefs = if (hiddenIds.isEmpty()) crossRefs else crossRefs.filter { it.songId !in hiddenIds }
        val touchedArtistIds = LinkedHashSet<Long>()
        if (deletedSongIds.isNotEmpty()) {
            deletedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
                touchedArtistIds += getArtistIdsForSongs(chunk)
                deleteCrossRefsBySongIds(chunk)
                deleteFavoritesBySongIds(chunk)
                deleteLyricsBySongIds(chunk)
                deleteLyricsLookupsBySongIds(chunk)
                deleteSongsByIds(chunk)
            }
        }

        insertArtists(artists)
        insertAlbums(albums)

        shownSongs.chunked(SONG_BATCH_SIZE).forEach { chunk ->
            insertSongs(chunk)
        }

        val updatedSongIds = shownSongs.map { it.id }
        artists.mapTo(touchedArtistIds) { it.id }
        shownCrossRefs.mapTo(touchedArtistIds) { it.artistId }
        updatedSongIds.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            // An artist these songs no longer credit needs a new count as well.
            touchedArtistIds += getArtistIdsForSongs(chunk)
            deleteCrossRefsBySongIds(chunk)
        }
        shownCrossRefs.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }

        deleteOrphanedAlbums()
        deleteOrphanedArtists()
        refreshArtistNames(touchedArtistIds.toList())
        if (deletedSongIds.isEmpty()) {
            val touchedAlbumIds = albums.map { it.id }.distinct()
            if (touchedAlbumIds.isNotEmpty()) {
                touchedAlbumIds.chunked(ARTIST_ID_BATCH_SIZE).forEach { chunk ->
                    refreshAlbumSongCountsByIds(chunk)
                }
            }
            touchedArtistIds.chunked(ARTIST_ID_BATCH_SIZE).forEach { chunk ->
                refreshArtistTrackCountsByIds(chunk)
            }
        } else {
            refreshAlbumSongCounts()
            refreshArtistTrackCounts()
        }
    }

    // Song-list reads that can return more rows than one CursorWindow holds carry @Transaction.
    // Outside a transaction every window refill re-runs the query on a fresh snapshot, so a sync
    // deleting songs in between leaves the cursor short and crashes with
    // "Couldn't read row N from CursorWindow" (#272, #369).
    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
        ORDER BY title_folded, id
    """)
    fun getSongs(): Flow<List<SongEntity>>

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

    @Query("SELECT file_path FROM songs WHERE id = :songId LIMIT 1")
    suspend fun getSongFilePathOnce(songId: Long): String?

    /** The song that is the file at [path]; a CUE track is only a part of its file. */
    @Query(
        "SELECT " + SONG_DETAIL_PROJECTION + """
        FROM songs
        LEFT JOIN lyrics AS song_lyrics ON song_lyrics.songId = songs.id
        WHERE songs.file_path = :path AND songs.cue_start_ms IS NULL
        LIMIT 1
        """
    )
    suspend fun getSongByPath(path: String): SongEntity?

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE id IN (:songIds)
        AND """ + IN_INCLUDED_FOLDER + """
    """)
    fun getSongsByIds(
        songIds: List<Long>
    ): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE album_id = :albumId
        ORDER BY
            CASE WHEN COALESCE(disc_number, 0) <= 0 THEN 1 ELSE disc_number END ASC,
            CASE WHEN track_number > 0 THEN 0 ELSE 1 END ASC,
            CASE WHEN track_number > 0 THEN track_number END ASC,
            title_folded ASC,
            id ASC
    """)
    fun getSongsByAlbumId(albumId: Long): Flow<List<SongEntity>>

    @Transaction
    @Query("SELECT " + SONG_LIST_PROJECTION + " FROM songs WHERE artist_id = :artistId ORDER BY title_folded, id")
    fun getSongsByArtistId(artistId: Long): Flow<List<SongEntity>>

    @Query("SELECT COUNT(*) FROM songs")
    fun getSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type != 0")
    fun getCloudSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM songs WHERE source_type = 0")
    fun getLocalSongCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM offline_tracks WHERE state = 'complete'")
    fun getDownloadedSongCount(): Flow<Int>

    /**
     * Changes with every download that is finished or removed. The lists of downloaded songs follow
     * this instead of the table, which every running download writes to twice a second.
     */
    @Query("SELECT COUNT(*) || ':' || COALESCE(MAX(updated_at), 0) FROM offline_tracks WHERE state = 'complete'")
    fun observeFinishedDownloads(): Flow<String>

    @Query("SELECT COUNT(*) FROM songs")
    suspend fun getSongCountOnce(): Int

    @Transaction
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

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
        ORDER BY title_folded, artist_name_folded, id
        LIMIT 1
    """)
    suspend fun getFirstPlayableSong(): SongEntity?

    // A whole-library read spans several CursorWindows, so it runs in a transaction (#272).
    // Lyrics are left out: a single long lyric can outgrow a CursorWindow, and the whole
    // library would hold every lyric in memory. Callers that need them load the song by id.
    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
    """)
    fun getAllSongs(): Flow<List<SongEntity>>

    // Existence check over the same songs as getAllSongs, without materializing the whole library.
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM songs
            WHERE """ + IN_INCLUDED_FOLDER + """
        )
    """)
    fun hasAnySong(): Flow<Boolean>

    @Query("""
        SELECT COUNT(DISTINCT album_art_uri_string)
        FROM songs
        WHERE album_art_uri_string != ''
        AND """ + IN_INCLUDED_FOLDER + """
    """)
    fun getDistinctAlbumArtCount(): Flow<Int>

    @Transaction
    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE id IN (
            SELECT MIN(id)
            FROM songs
            WHERE album_art_uri_string IS NOT NULL
            AND album_art_uri_string != ''
            AND """ + IN_INCLUDED_FOLDER + """
            GROUP BY album_art_uri_string
        )
        ORDER BY title_folded, artist_name_folded, id
    """)
    suspend fun getDistinctAlbumArtSongs(): List<SongEntity>

    @Query("""
        SELECT """ + SONG_LIST_PROJECTION + """
        FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
        ORDER BY date_added DESC, id DESC
        LIMIT :limit
    """)
    fun getHomeMixPreviewSongs(
        limit: Int
    ): Flow<List<SongEntity>>

    @Transaction
    @Query("""
        SELECT id, parent_directory_path, title, album_art_uri_string FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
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
        ORDER BY parent_directory_path, title_folded
    """)
    fun getFolderSongs(
        filterMode: Int
    ): Flow<List<FolderSongRow>>

    /**
     * Whether the folder at [path] has songs, or with [includeSubfolders] one below it; '0' is the
     * character after '/'.
     */
    @Query("""
        SELECT EXISTS(
            SELECT 1 FROM songs
            WHERE (
                parent_directory_path = :path
                OR (
                    :includeSubfolders
                    AND parent_directory_path > :path || '/' AND parent_directory_path < :path || '0'
                )
            )
            AND """ + IN_INCLUDED_FOLDER + """
        )
    """)
    suspend fun hasSongsInFolder(path: String, includeSubfolders: Boolean): Boolean

    @RawQuery
    suspend fun getSongIdsSortedRaw(query: SupportSQLiteQuery): List<Long>

    suspend fun getSongIdsSorted(
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null
    ): List<Long> = getSongIdsSortedRaw(
        LibraryQueryBuilder.buildSongIdsSortedQuery(
            sortOrder = sortOrder,
            filterMode = filterMode,
            secondarySortOrder = secondarySortOrder
        )
    )

    @RawQuery
    suspend fun getFavoriteSongIdsSortedRaw(query: SupportSQLiteQuery): List<Long>

    suspend fun getFavoriteSongIdsSorted(
        sortOrder: String,
        filterMode: Int
    ): List<Long> = getFavoriteSongIdsSortedRaw(
        LibraryQueryBuilder.buildFavoriteSongsQuery(
            selectClause = "songs.id",
            sortOrder = sortOrder,
            filterMode = filterMode
        )
    )

    /**
     * Returns a PagingSource for songs backed by static index-friendly SQL built by
     * [LibraryQueryBuilder], eliminating `ORDER BY CASE WHEN` temp B-tree sorts.
     */
    @RawQuery(observedEntities = [SongEntity::class, ExcludedFolderEntity::class])
    fun getSongsPaginatedRaw(query: SupportSQLiteQuery): PagingSource<Int, SongEntity>

    fun getSongsPaginated(
        sortOrder: String,
        filterMode: Int,
        secondarySortOrder: String? = null,
        hasFewSongs: Boolean = false
    ): PagingSource<Int, SongEntity> = getSongsPaginatedRaw(
        LibraryQueryBuilder.buildSongsQuery(
            sortOrder = sortOrder,
            filterMode = filterMode,
            secondarySortOrder = secondarySortOrder,
            hasFewSongs = hasFewSongs
        )
    )

    @RawQuery
    suspend fun getSongsPageRaw(query: SupportSQLiteQuery): List<SongEntity>

    @RawQuery
    suspend fun countSongsRaw(query: SupportSQLiteQuery): Int

    suspend fun getSongsPage(
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int,
        secondarySortOrder: String? = null
    ): List<SongEntity> = getSongsPageRaw(
        LibraryQueryBuilder.buildSongsQuery(
            sortOrder = sortOrder,
            filterMode = filterMode,
            secondarySortOrder = secondarySortOrder,
            limit = limit,
            offset = offset
        )
    )

    /**
     * Returns a PagingSource for favorite songs backed by static SQL so SQLite can use
     * `index_favorites_isFavorite_timestamp_songId` directly.
     */
    @RawQuery(observedEntities = [SongEntity::class, FavoritesEntity::class, ExcludedFolderEntity::class])
    fun getFavoriteSongsPaginatedRaw(query: SupportSQLiteQuery): PagingSource<Int, SongEntity>

    fun getFavoriteSongsPaginated(
        sortOrder: String,
        filterMode: Int
    ): PagingSource<Int, SongEntity> = getFavoriteSongsPaginatedRaw(
        LibraryQueryBuilder.buildFavoriteSongsQuery(
            sortOrder = sortOrder,
            filterMode = filterMode
        )
    )

    suspend fun getFavoriteSongsPage(
        sortOrder: String,
        filterMode: Int,
        limit: Int,
        offset: Int
    ): List<SongEntity> = getSongsPageRaw(
        LibraryQueryBuilder.buildFavoriteSongsQuery(
            sortOrder = sortOrder,
            filterMode = filterMode,
            limit = limit,
            offset = offset
        )
    )

    /**
     * Returns the count of favorite songs (reactive).
     */
    @Query("""
        SELECT COUNT(*) FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE """ + IN_INCLUDED_FOLDER + """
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
        filterMode: Int
    ): Flow<Int>

    /** [getFavoriteSongCount] for downloaded songs, on its own because it also follows the downloads. */
    @Query("""
        SELECT COUNT(*) FROM songs
        INNER JOIN favorites ON songs.id = favorites.songId AND favorites.isFavorite = 1
        WHERE """ + IN_INCLUDED_FOLDER + """
        AND songs.content_uri_string IN (SELECT source_uri FROM offline_tracks WHERE state = 'complete')
    """)
    fun getDownloadedFavoriteSongCount(): Flow<Int>

    /**
     * Songs with every word of [text] in their title or artist, or with [text] itself inside their
     * title or one of their artists. The title [text] comes first, then titles that start with it,
     * then those with a word that does, then other titles with it, and last the songs found by their
     * artist. [text] is folded and not empty; `instr` takes % and _ as they are.
     */
    fun searchSongs(
        text: String,
        filterMode: Int,
        favoritesOnly: Boolean,
        limit: Int
    ): Flow<List<SongEntity>> =
        searchSongs(
            text = text,
            matchQuery = SearchQueryBuilder.songMatchQuery(text),
            titleMatchQuery = SearchQueryBuilder.songTitleMatchQuery(text),
            wordStartPattern = SearchQueryBuilder.wordStartPattern(text),
            filterMode = filterMode,
            favoritesOnly = favoritesOnly,
            limit = limit
        )

    @Query("SELECT " + SONG_LIST_PROJECTION_QUALIFIED + """
        FROM songs
        WHERE songs.id IN (
            SELECT rowid FROM songs_fts WHERE songs_fts MATCH :matchQuery
            UNION ALL
            SELECT id FROM songs WHERE instr(title_folded, :text) > 0 OR instr(artist_name_folded, :text) > 0
            UNION ALL
            SELECT song_id FROM song_artist_cross_ref
            WHERE artist_id IN (SELECT id FROM artists WHERE instr(name_folded, :text) > 0)
        )
        AND """ + IN_INCLUDED_FOLDER + """
        AND (:filterMode = 0 OR (:filterMode = 1) = (songs.source_type = 0))
        AND (:favoritesOnly = 0 OR songs.id IN (SELECT songId FROM favorites WHERE isFavorite = 1))
        ORDER BY
            CASE
                WHEN songs.title_folded = :text THEN 0
                WHEN instr(songs.title_folded, :text) = 1 THEN 1
                WHEN songs.title_folded GLOB :wordStartPattern THEN 2
                WHEN instr(songs.title_folded, :text) > 0 THEN 3
                WHEN songs.id IN (SELECT rowid FROM songs_fts WHERE songs_fts MATCH :titleMatchQuery) THEN 3
                ELSE 4
            END,
            songs.title_folded,
            songs.id
        LIMIT :limit
    """)
    fun searchSongs(
        text: String,
        matchQuery: String,
        titleMatchQuery: String,
        wordStartPattern: String,
        filterMode: Int,
        favoritesOnly: Boolean,
        limit: Int
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT songs.id, COALESCE(NULLIF(lyrics.content, ''), songs.lyrics) AS content
        FROM songs
        LEFT JOIN lyrics ON lyrics.songId = songs.id
        WHERE songs.id > :afterId
        AND """ + IN_INCLUDED_FOLDER + """
        AND COALESCE(NULLIF(lyrics.content, ''), NULLIF(songs.lyrics, '')) IS NOT NULL
        ORDER BY songs.id
        LIMIT :limit
    """)
    suspend fun getSongLyricSearchBatch(
        afterId: Long,
        limit: Int
    ): List<SongLyricSearchRow>

    @RawQuery(observedEntities = [AlbumEntity::class, SongEntity::class, ExcludedFolderEntity::class])
    fun getAlbumsPaginatedRaw(query: SupportSQLiteQuery): PagingSource<Int, AlbumEntity>

    fun getAlbumsPaginated(
        filterMode: Int,
        sortOrder: String,
        minTracks: Int
    ): PagingSource<Int, AlbumEntity> = getAlbumsPaginatedRaw(
        LibraryQueryBuilder.buildAlbumsQuery(
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks
        )
    )

    @RawQuery
    suspend fun getAlbumsPageRaw(query: SupportSQLiteQuery): List<AlbumEntity>

    suspend fun getAlbumsPage(
        filterMode: Int,
        sortOrder: String,
        minTracks: Int,
        limit: Int,
        offset: Int
    ): List<AlbumEntity> = getAlbumsPageRaw(
        LibraryQueryBuilder.buildAlbumsQuery(
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks,
            limit = limit,
            offset = offset
        )
    )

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

    /** The albums among [albumIds] that have a song outside the excluded folders. */
    @Query("""
        SELECT * FROM albums
        WHERE id IN (:albumIds)
        AND EXISTS (
            SELECT 1 FROM songs
            WHERE songs.album_id = albums.id
            AND """ + IN_INCLUDED_FOLDER + """
        )
    """)
    fun observeAlbumsByIds(albumIds: List<Long>): Flow<List<AlbumEntity>>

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
        ORDER BY albums.title_folded, albums.id
    """)
    fun getAlbumsByArtistId(artistId: Long): Flow<List<AlbumEntity>>

    @RawQuery(observedEntities = [AlbumEntity::class, SongEntity::class, ExcludedFolderEntity::class])
    fun searchAlbumsRaw(query: SupportSQLiteQuery): Flow<List<AlbumEntity>>

    /** Albums whose title and artist match the folded [text], see [SearchQueryBuilder]. */
    fun searchAlbums(
        text: String,
        minTracks: Int,
        filterMode: Int
    ): Flow<List<AlbumEntity>> =
        searchAlbumsRaw(SearchQueryBuilder.buildAlbumsQuery(text, minTracks, filterMode))

    @Query("""
        SELECT DISTINCT artists.* FROM artists
        INNER JOIN songs ON artists.id = songs.artist_id
        WHERE """ + IN_INCLUDED_FOLDER + """
        ORDER BY artists.name_folded, artists.id
    """)
    fun getArtists(): Flow<List<ArtistEntity>>

    @RawQuery(
        observedEntities = [
            ArtistEntity::class, SongEntity::class, SongArtistCrossRef::class, ExcludedFolderEntity::class
        ]
    )
    fun getArtistsPaginatedRaw(query: SupportSQLiteQuery): PagingSource<Int, ArtistEntity>

    fun getArtistsPaginated(
        filterMode: Int,
        sortOrder: String,
        minTracks: Int = 1
    ): PagingSource<Int, ArtistEntity> = getArtistsPaginatedRaw(
        LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = false,
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks
        )
    )

    /**
     * Album-artist variant of [getArtistsPaginated], used when "Group by Album Artist" is on.
     */
    fun getArtistsPaginatedByAlbumArtist(
        filterMode: Int,
        sortOrder: String,
        minTracks: Int = 1
    ): PagingSource<Int, ArtistEntity> = getArtistsPaginatedRaw(
        LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = true,
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks
        )
    )

    @RawQuery
    suspend fun getArtistsPageRaw(query: SupportSQLiteQuery): List<ArtistEntity>

    suspend fun getArtistsPage(
        filterMode: Int,
        sortOrder: String,
        limit: Int,
        offset: Int,
        minTracks: Int = 1
    ): List<ArtistEntity> = getArtistsPageRaw(
        LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = false,
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks,
            limit = limit,
            offset = offset
        )
    )

    suspend fun getArtistsPageByAlbumArtist(
        filterMode: Int,
        sortOrder: String,
        limit: Int,
        offset: Int,
        minTracks: Int = 1
    ): List<ArtistEntity> = getArtistsPageRaw(
        LibraryQueryBuilder.buildArtistsQuery(
            byAlbumArtist = true,
            filterMode = filterMode,
            sortOrder = sortOrder,
            minTracks = minTracks,
            limit = limit,
            offset = offset
        )
    )

    /**
     * Unfiltered list of all artists (including those only reachable via cross-refs).
     */
    @Query("SELECT * FROM artists ORDER BY name_folded, id")
    fun getAllArtistsRaw(): Flow<List<ArtistEntity>>

    @Query("SELECT * FROM artists WHERE id = :artistId")
    fun getArtistById(artistId: Long): Flow<ArtistEntity?>

    @Query("SELECT * FROM artists WHERE id IN (:artistIds)")
    fun observeArtistsByIds(artistIds: List<Long>): Flow<List<ArtistEntity>>

    /**
     * The artist an album is credited to. Songs hold the id behind the album artist tag, of which
     * the album shows the most common one; albums.artist_id belongs to the display artist, which an
     * album without that tag shows instead.
     */
    @Query("""
        SELECT artists.* FROM artists
        WHERE artists.id = (
            SELECT CASE
                WHEN TRIM(COALESCE(albums.album_artist, '')) = '' THEN albums.artist_id
                ELSE (
                    SELECT songs.album_artist_id FROM songs
                    WHERE songs.album_id = albums.id
                    AND TRIM(COALESCE(songs.album_artist, '')) != ''
                    GROUP BY songs.album_artist_id
                    ORDER BY COUNT(*) DESC, songs.album_artist_id
                    LIMIT 1
                )
            END
            FROM albums
            WHERE albums.id = :albumId
        )
    """)
    fun getAlbumArtist(albumId: Long): Flow<ArtistEntity?>

    @Query("SELECT COUNT(*) FROM artists")
    fun getArtistCount(): Flow<Int>

    @Query("""
        SELECT DISTINCT artists.* FROM artists
        INNER JOIN songs ON artists.id = songs.artist_id
        WHERE """ + IN_INCLUDED_FOLDER + """
        ORDER BY artists.name_folded, artists.id
    """)
    suspend fun getAllArtistsList(): List<ArtistEntity>

    /**
     * Unfiltered list of all artists (one-shot).
     */
    @Query("SELECT * FROM artists ORDER BY name_folded, id")
    suspend fun getAllArtistsListRaw(): List<ArtistEntity>

    @RawQuery(
        observedEntities = [
            ArtistEntity::class, SongEntity::class, SongArtistCrossRef::class, ExcludedFolderEntity::class
        ]
    )
    fun searchArtistsRaw(query: SupportSQLiteQuery): Flow<List<ArtistEntity>>

    /**
     * Artists whose name matches the folded [text], see [SearchQueryBuilder], with at least
     * [minTracks] songs. With [groupByAlbumArtist] the songs of their albums count too, as they do
     * in the library then, so no artist listed there is missing here.
     */
    fun searchArtists(
        text: String,
        minTracks: Int,
        groupByAlbumArtist: Boolean,
        filterMode: Int
    ): Flow<List<ArtistEntity>> =
        searchArtistsRaw(SearchQueryBuilder.buildArtistsQuery(text, minTracks, groupByAlbumArtist, filterMode))

    @Query("SELECT image_url FROM artists WHERE id = :artistId")
    suspend fun getArtistImageUrl(artistId: Long): String?

    @Query("UPDATE artists SET image_url = :imageUrl WHERE id = :artistId")
    suspend fun updateArtistImageUrl(artistId: Long, imageUrl: String?)

    @Query("SELECT id FROM artists WHERE id = :artistId")
    suspend fun getStoredArtistId(artistId: Long): Long?

    /** The library's artist called [name] in any letter case, or null when it has none. */
    suspend fun getArtistIdByName(name: String): Long? = getStoredArtistId(ArtistIds.forName(name))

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
        WHERE """ + IN_INCLUDED_FOLDER + """
        AND (genre LIKE :pattern OR instr(genre, char(0)) > 0)
        ORDER BY title_folded, id
    """)
    fun getSongsWithGenreLike(
        pattern: String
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
        WHERE """ + IN_INCLUDED_FOLDER + """
        AND (
            genre IS NULL
            OR TRIM(genre, :noGenreCharacters) = ''
            OR genre LIKE '%unknown%'
            OR instr(genre, char(0)) > 0
        )
        ORDER BY title_folded, id
    """)
    fun getUnknownGenreSongCandidates(
        noGenreCharacters: String
    ): Flow<List<SongEntity>>

    @Query("""
        SELECT genre AS genre, COUNT(*) AS songCount FROM songs
        WHERE """ + IN_INCLUDED_FOLDER + """
        GROUP BY genre
    """)
    fun getGenreSongCounts(): Flow<List<GenreSongCountRow>>

    @Query("SELECT DISTINCT album_art_uri_string FROM songs WHERE album_art_uri_string IS NOT NULL")
    fun getAllUniqueAlbumArtUrisFromSongs(): Flow<List<String>>

    /**
     * An album of local songs shows the artwork of one of them. Once that song is gone, takes the
     * artwork of a remaining one. Server albums have covers of their own and are left alone.
     */
    @Query("""
        UPDATE albums
        SET album_art_uri_string = (
            SELECT songs.album_art_uri_string
            FROM songs
            WHERE songs.album_id = albums.id
              AND songs.source_type = 0
              AND songs.album_art_uri_string IS NOT NULL
            ORDER BY songs.id
            LIMIT 1
        )
        WHERE album_art_uri_string IS NOT NULL
          AND NOT EXISTS (
              SELECT 1 FROM songs WHERE songs.album_art_uri_string = albums.album_art_uri_string
          )
          AND EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id AND songs.source_type = 0)
    """)
    suspend fun replaceMissingLocalAlbumCovers()

    @Query("DELETE FROM albums WHERE NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_id = albums.id)")
    suspend fun deleteOrphanedAlbums()

    /**
     * An artist is only orphaned when nothing references it: not the cross-ref table, not
     * songs.artist_id, and not songs.album_artist_id. The songs.artist_id check is load-bearing
     * — the songs FK is declared ON DELETE SET NULL but the column is NOT NULL, so deleting an
     * artist a song still points at would abort with a constraint error instead of nulling. The
     * album_artist_id check keeps album-artist-only rows (e.g. "Various Artists", which never
     * appear as a track artist and so have no cross-ref) alive for the "Group by Album Artist" tab.
     *
     * An artist with a custom image is kept without songs too: the songs may only be hidden, and
     * the user's choice of image can't be recreated. Artist lists join songs, so it isn't shown.
     */
    @Query("""
        DELETE FROM artists
        WHERE custom_image_uri IS NULL
          AND NOT EXISTS (SELECT 1 FROM song_artist_cross_ref WHERE song_artist_cross_ref.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_artist_id = artists.id)
    """)
    suspend fun deleteOrphanedArtists()

    @Query("""
        SELECT id FROM artists
        WHERE custom_image_uri IS NOT NULL AND id IN (
            SELECT artist_id FROM song_artist_cross_ref WHERE song_id IN (:songIds)
            UNION SELECT artist_id FROM songs WHERE id IN (:songIds)
            UNION SELECT album_artist_id FROM songs WHERE id IN (:songIds)
        )
    """)
    suspend fun getCustomImageArtistIdsOfSongs(songIds: List<Long>): List<Long>

    /** Lets [deleteOrphanedArtists] delete the artists among [artistIds] that no song needs, hidden ones included. */
    @Query("""
        UPDATE artists SET custom_image_uri = NULL
        WHERE id IN (:artistIds)
          AND custom_image_uri IS NOT NULL
          AND NOT EXISTS (SELECT 1 FROM song_artist_cross_ref WHERE song_artist_cross_ref.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM songs WHERE songs.album_artist_id = artists.id)
          AND NOT EXISTS (SELECT 1 FROM hidden_artists WHERE hidden_artists.artist_id = artists.id)
    """)
    suspend fun clearCustomImagesOfUnusedArtists(artistIds: List<Long>)

    @Query("SELECT custom_image_uri FROM artists WHERE custom_image_uri IS NOT NULL")
    suspend fun getCustomArtistImageUris(): List<String>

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

    /**
     * Stores the fields of a tag edit; a null one keeps its value, and an empty text or a 0 clears
     * it. Only a name that really changed is marked as edited, so the next scan still picks up the
     * other ones from the file.
     */
    @Query("""
        UPDATE songs
        SET title = COALESCE(:title, title),
            title_folded = COALESCE(:titleFolded, title_folded),
            title_key = COALESCE(:titleKey, title_key),
            artist_name = COALESCE(:artist, artist_name),
            artist_name_folded = COALESCE(:artistFolded, artist_name_folded),
            album_name = COALESCE(:album, album_name),
            album_name_folded = COALESCE(:albumFolded, album_name_folded),
            album_artist = CASE WHEN :albumArtist IS NULL THEN album_artist ELSE NULLIF(:albumArtist, '') END,
            genre = CASE WHEN :genre IS NULL THEN genre ELSE NULLIF(:genre, '') END,
            track_number = COALESCE(:trackNumber, track_number),
            disc_number = CASE WHEN :discNumber IS NULL THEN disc_number ELSE NULLIF(:discNumber, 0) END,
            title_user_edited = title_user_edited OR title <> COALESCE(:title, title) COLLATE BINARY,
            artist_user_edited = artist_user_edited OR artist_name <> COALESCE(:artist, artist_name) COLLATE BINARY,
            album_user_edited = album_user_edited OR album_name <> COALESCE(:album, album_name) COLLATE BINARY,
            genre_user_edited = genre_user_edited OR (:genre IS NOT NULL AND genre IS NOT NULLIF(:genre, ''))
        WHERE id = :songId
    """)
    suspend fun updateSongMetadata(
        songId: Long,
        title: String?,
        artist: String?,
        album: String?,
        albumArtist: String?,
        genre: String?,
        trackNumber: Int?,
        discNumber: Int?,
        titleFolded: String? = title?.let(::foldText),
        titleKey: String? = title?.let(RecordingTitle::keyOf),
        artistFolded: String? = artist?.let(::foldText),
        albumFolded: String? = album?.let(::foldText)
    )

    /** Without an album artist tag, a song groups under its own artist; see `primaryAlbumArtistName`. */
    @Query(
        """
        UPDATE songs
        SET album_artist_id = CASE
                WHEN album_artist_id = artist_id
                    AND LOWER(TRIM(COALESCE(album_artist, ''))) IN ('', '<unknown>') THEN :artistId
                ELSE album_artist_id
            END,
            artist_id = :artistId,
            artists_json = :artistsJson
        WHERE id = :songId
        """
    )
    suspend fun updateSongArtists(songId: Long, artistId: Long, artistsJson: String)

    /**
     * [updateSongMetadata], and links the song to [artistRefs] when its artist changed. With null
     * refs the links stay, which keeps further artists that only the file's own fields name.
     */
    @Transaction
    suspend fun updateSongMetadataAndArtistLinks(
        songId: Long,
        title: String?,
        artist: String?,
        artistRefs: List<ArtistRef>?,
        album: String?,
        albumArtist: String?,
        genre: String?,
        trackNumber: Int?,
        discNumber: Int?
    ) {
        updateSongMetadata(
            songId = songId,
            title = title,
            artist = artist,
            album = album,
            albumArtist = albumArtist,
            genre = genre,
            trackNumber = trackNumber,
            discNumber = discNumber
        )
        if (title != null || artist != null) {
            // A bookmark finds its song again by these names once the file gets a new id.
            getSongByIdOnce(songId)?.let { updateBookmarkSongNames(songId.toString(), it.title, it.artistName) }
        }
        if (!artistRefs.isNullOrEmpty()) linkSongToArtists(songId, artistRefs)
    }

    /** Replaces the artists [songId] is linked to by [artistRefs], which must not be empty. */
    @Transaction
    suspend fun linkSongToArtists(songId: Long, artistRefs: List<ArtistRef>) {
        val touchedArtistIds = LinkedHashSet(getArtistIdsForSongs(listOf(songId)))
        artistRefs.mapTo(touchedArtistIds) { it.id }
        insertArtistsIgnoreConflicts(artistRefs.map { ArtistEntity(id = it.id, name = it.name, trackCount = 0) })
        updateSongArtists(
            songId = songId,
            artistId = (artistRefs.firstOrNull { it.isPrimary } ?: artistRefs.first()).id,
            artistsJson = serializeArtistRefs(artistRefs)
        )
        deleteCrossRefsForSong(songId)
        insertSongArtistCrossRefs(
            artistRefs.distinctBy { it.id }
                .map { SongArtistCrossRef(songId = songId, artistId = it.id, isPrimary = it.isPrimary) }
        )
        deleteOrphanedArtists()
        refreshArtistNames(touchedArtistIds.toList())
        refreshArtistTrackCountsByIds(touchedArtistIds.toList())
    }

    @Query("UPDATE audio_bookmarks SET song_title = :title, artist_name = :artist WHERE song_id = :songId")
    suspend fun updateBookmarkSongNames(songId: String, title: String, artist: String)

    @Query("UPDATE audio_bookmarks SET album_art_uri = :albumArtUri WHERE song_id = :songId")
    suspend fun updateBookmarkAlbumArt(songId: String, albumArtUri: String?)

    @Query("UPDATE songs SET album_art_uri_string = :albumArtUri WHERE id = :songId")
    suspend fun setSongAlbumArt(songId: Long, albumArtUri: String?)

    @Transaction
    suspend fun updateSongAlbumArt(songId: Long, albumArtUri: String?) {
        setSongAlbumArt(songId, albumArtUri)
        updateBookmarkAlbumArt(songId.toString(), albumArtUri)
    }

    /**
     * [applyMusicBrainzMatch], and links the song to [artistRefs], the artists of the match, when it
     * had no artist before.
     */
    @Transaction
    suspend fun applyMusicBrainzMatchAndArtistLinks(
        songId: Long,
        title: String,
        artist: String,
        artistRefs: List<ArtistRef>,
        album: String,
        year: Int,
        recordingId: String,
        releaseId: String?,
        artistId: String?
    ) {
        val previousArtist = getSongByIdOnce(songId)?.artistName ?: return
        applyMusicBrainzMatch(songId, title, artist, album, year, recordingId, releaseId, artistId)
        val song = getSongByIdOnce(songId) ?: return
        updateBookmarkSongNames(songId.toString(), song.title, song.artistName)
        if (song.artistName != previousArtist) linkSongToArtists(songId, artistRefs)
    }

    /**
     * Stores canonical MusicBrainz identifiers and fills only metadata that is currently absent.
     * Existing user/library names are deliberately preserved; choosing a match must not silently
     * regroup albums or artists in the local library. An empty [album] means the recording is on no
     * release and leaves the album as it is.
     */
    @Query(
        """
        UPDATE songs
        SET title = CASE
                WHEN TRIM(title) = '' OR LOWER(title) = 'unknown title' THEN :title
                ELSE title
            END,
            title_folded = CASE
                WHEN TRIM(title) = '' OR LOWER(title) = 'unknown title' THEN :titleFolded
                ELSE title_folded
            END,
            title_key = CASE
                WHEN TRIM(title) = '' OR LOWER(title) = 'unknown title' THEN :titleKey
                ELSE title_key
            END,
            artist_name = CASE
                WHEN LOWER(TRIM(artist_name)) IN ('', '<unknown>', 'unknown', 'unknown artist') THEN :artist
                ELSE artist_name
            END,
            artist_name_folded = CASE
                WHEN LOWER(TRIM(artist_name)) IN ('', '<unknown>', 'unknown', 'unknown artist') THEN :artistFolded
                ELSE artist_name_folded
            END,
            album_name = CASE
                WHEN :album <> ''
                    AND LOWER(TRIM(album_name)) IN ('', '<unknown>', 'unknown', 'unknown album') THEN :album
                ELSE album_name
            END,
            album_name_folded = CASE
                WHEN :album <> ''
                    AND LOWER(TRIM(album_name)) IN ('', '<unknown>', 'unknown', 'unknown album') THEN :albumFolded
                ELSE album_name_folded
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
        artistId: String?,
        titleFolded: String = foldText(title),
        titleKey: String = RecordingTitle.keyOf(title),
        artistFolded: String = foldText(artist),
        albumFolded: String = foldText(album)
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

    /**
     * The local songs and those the user hid. A backup names both, and what it has for a hidden song
     * is stored under the song's id like anything else, so the song has it when it is shown again.
     */
    @Transaction
    @Query("""
        SELECT id, title, artist_name, album_name, duration, file_path FROM songs WHERE source_type = 0
        UNION ALL
        SELECT song_id, title, artist_name, album_name, duration, file_path FROM removed_songs
        WHERE hidden_at IS NOT NULL AND deleted_at IS NULL
    """)
    suspend fun getAllLocalSongSummaries(): List<SongSummary>

    /** Local songs that left the library while their likes, playlist entries and plays are kept. */
    @Query("SELECT song_id AS id, title, artist_name, album_name, duration, file_path FROM removed_songs")
    suspend fun getRemovedSongSummaries(): List<SongSummary>

    @Query("SELECT album_art_uri_string FROM songs WHERE id=:id")
    suspend fun getAlbumArtUriById(id: Long) : String?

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
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name_folded, artists.id
    """)
    fun getArtistsForSong(songId: Long): Flow<List<ArtistEntity>>

    /**
     * Get all artists for a specific song (one-shot).
     */
    @Query("""
        SELECT artists.* FROM artists
        INNER JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        WHERE song_artist_cross_ref.song_id = :songId
        ORDER BY song_artist_cross_ref.is_primary DESC, artists.name_folded, artists.id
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

    @Query("SELECT * FROM song_artist_cross_ref WHERE song_id IN (:songIds)")
    suspend fun getCrossRefsForSongs(songIds: List<Long>): List<SongArtistCrossRef>

    @Query("SELECT * FROM albums WHERE id IN (:albumIds)")
    suspend fun getAlbumsByIds(albumIds: List<Long>): List<AlbumEntity>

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
               COUNT(song_artist_cross_ref.song_id) AS track_count
        FROM artists
        LEFT JOIN song_artist_cross_ref ON artists.id = song_artist_cross_ref.artist_id
        GROUP BY artists.id
        ORDER BY artists.name_folded, artists.id
    """)
    fun getArtistsWithSongCounts(): Flow<List<ArtistEntity>>

    /**
     * Get all artists with the counts of their songs in included folders.
     */
    @Query("""
        SELECT artists.id, artists.name, artists.image_url, artists.custom_image_uri,
               COUNT(songs.id) AS track_count
        FROM songs
        INNER JOIN song_artist_cross_ref ON song_artist_cross_ref.song_id = songs.id
        INNER JOIN artists ON artists.id = song_artist_cross_ref.artist_id
        WHERE """ + IN_INCLUDED_FOLDER + """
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
        ORDER BY artists.name_folded, artists.id
    """)
    fun getArtistsWithSongCountsFiltered(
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
        songs.chunked(SONG_BATCH_SIZE).forEach { chunk ->
            insertSongs(chunk)
        }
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
        val hiddenIds = hiddenSongIdsFor(songs)
        deleteLocalSongArtistCrossRefs()
        deleteLocalFavorites()
        deleteLocalLyrics()
        deleteLocalLyricsLookups()
        clearLocalSongs()
        deleteOrphanedAlbums()
        deleteOrphanedArtists()

        insertArtists(artists)
        insertAlbums(albums)
        songs.filter { it.id !in hiddenIds }.chunked(SONG_BATCH_SIZE).forEach { chunk ->
            insertSongs(chunk)
        }
        crossRefs.filter { it.songId !in hiddenIds }.chunked(CROSS_REF_BATCH_SIZE).forEach { chunk ->
            insertSongArtistCrossRefs(chunk)
        }
        refreshArtistNames(getAllArtistIds())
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

        /** Songs per [recordHiddenArtists], which binds each id and the account three times. */
        private const val HIDDEN_SONG_BATCH_SIZE = 300

        /** Safe bind-variable chunk size for single-column IN (...) clauses on API 30+. */
        const val ARTIST_ID_BATCH_SIZE = 900

        /**
         * Batch size for song inserts during incremental sync.
         * Allows database reads to interleave with writes for better UX.
         */
        const val SONG_BATCH_SIZE = 500

        /** Song ids per [insertSongs] step: two IN (...) lists of them stay under the variable limit. */
        private const val SONG_INSERT_BATCH_SIZE = SQLITE_MAX_VARIABLE_NUMBER / 2
    }
}

/** The MusicBrainz ids stored for a song. They come from one match and only make sense together. */
data class SongMusicBrainzIds(
    val songId: Long,
    val recordingId: String,
    val releaseId: String?,
    val artistId: String?,
    val year: Int
)

data class SongIdUriMapping(
    val id: Long,
    val contentUriString: String
)
