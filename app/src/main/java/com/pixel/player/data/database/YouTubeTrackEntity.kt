package com.pixel.player.data.database

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import kotlinx.coroutines.flow.Flow
import org.json.JSONArray
import org.json.JSONObject

/**
 * What YouTube Music said about a song that was queued, played or saved. Playing alone doesn't
 * bring a song into the library, so this is all the history, the statistics and a restored queue
 * have to show it by. It outlives the song's row in `songs`, until nothing names the song any more: see
 * [YouTubeTrackDao.deleteUnreferenced].
 *
 * [songId] is [YouTubeIds.songId] of [videoId], the id the song has in `songs` once it is saved.
 */
@Entity(tableName = "youtube_tracks")
data class YouTubeTrackEntity(
    @PrimaryKey @ColumnInfo(name = "song_id") val songId: Long,
    @ColumnInfo(name = "video_id") val videoId: String,
    @ColumnInfo(name = "title") val title: String,
    /** The credited artists in order, as `[{"name": …, "id": …}]` with the browse id where there is one. */
    @ColumnInfo(name = "artists_json") val artistsJson: String,
    @ColumnInfo(name = "album_title") val albumTitle: String?,
    @ColumnInfo(name = "album_browse_id") val albumBrowseId: String?,
    /** Null until the page of the album told. */
    @ColumnInfo(name = "album_artist") val albumArtist: String?,
    /** 0 while nobody has told. */
    @ColumnInfo(name = "duration") val duration: Long,
    @ColumnInfo(name = "thumbnail_url") val thumbnailUrl: String?,
    @ColumnInfo(name = "is_explicit") val isExplicit: Boolean,
    @ColumnInfo(name = "is_video") val isVideo: Boolean,
    @ColumnInfo(name = "track_number") val trackNumber: Int,
    /** About when the song was played or saved last, to the day. */
    @ColumnInfo(name = "remembered_at") val rememberedAt: Long
)

fun YouTubeTrack.toEntity(rememberedAt: Long) = YouTubeTrackEntity(
    songId = YouTubeIds.songId(videoId),
    videoId = videoId,
    title = title,
    artistsJson = JSONArray().apply {
        artists.forEach { artist ->
            put(JSONObject().put("name", artist.name).apply { artist.browseId?.let { put("id", it) } })
        }
    }.toString(),
    albumTitle = album?.title,
    albumBrowseId = album?.browseId,
    albumArtist = album?.artist,
    duration = durationMs,
    thumbnailUrl = thumbnailUrl,
    isExplicit = isExplicit,
    isVideo = isVideo,
    trackNumber = trackNumber,
    rememberedAt = rememberedAt
)

fun YouTubeTrackEntity.toTrack(): YouTubeTrack {
    val artists = JSONArray(artistsJson)
    return YouTubeTrack(
        videoId = videoId,
        title = title,
        artists = List(artists.length()) { index ->
            val artist = artists.getJSONObject(index)
            YouTubeArtistRef(artist.getString("name"), artist.optString("id").ifEmpty { null })
        },
        album = if (albumTitle != null && albumBrowseId != null) {
            YouTubeAlbumRef(albumTitle, albumBrowseId, albumArtist)
        } else {
            null
        },
        durationMs = duration,
        thumbnailUrl = thumbnailUrl,
        isExplicit = isExplicit,
        isVideo = isVideo,
        trackNumber = trackNumber
    )
}

/** A track that is saved, with what its row in `songs` says. */
data class SavedYouTubeTrack(
    @Embedded val track: YouTubeTrackEntity,
    @ColumnInfo(name = "saved_album_id") val albumId: Long,
    @ColumnInfo(name = "saved_date_added") val dateAdded: Long
)

/** The songs of YouTube Music themselves are ordinary rows in `songs`, see [MusicDao]. */
@Dao
interface YouTubeTrackDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(tracks: List<YouTubeTrackEntity>)

    @Query("SELECT * FROM youtube_tracks WHERE song_id IN (:songIds)")
    suspend fun getTracks(songIds: List<Long>): List<YouTubeTrackEntity>

    @Query("SELECT * FROM youtube_tracks WHERE song_id IN (:songIds)")
    fun observeTracks(songIds: List<Long>): Flow<List<YouTubeTrackEntity>>

    /** The songs in the library that came from an album. CROSS JOIN keeps SQLite from starting at the tracks. */
    @Query("""
        SELECT youtube_tracks.*, songs.album_id AS saved_album_id, songs.date_added AS saved_date_added
        FROM songs CROSS JOIN youtube_tracks ON youtube_tracks.song_id = songs.id
        WHERE songs.source_type = 7 AND youtube_tracks.album_browse_id IS NOT NULL
    """)
    suspend fun getSavedTracksWithAlbum(): List<SavedYouTubeTrack>

    /** [getSavedTracksWithAlbum] for the albums with these browse ids. */
    @Query("""
        SELECT youtube_tracks.*, songs.album_id AS saved_album_id, songs.date_added AS saved_date_added
        FROM songs CROSS JOIN youtube_tracks ON youtube_tracks.song_id = songs.id
        WHERE songs.source_type = 7 AND youtube_tracks.album_browse_id IN (:browseIds)
    """)
    suspend fun getSavedTracksOfAlbums(browseIds: List<String>): List<SavedYouTubeTrack>

    @Query("""
        SELECT youtube_tracks.*, songs.album_id AS saved_album_id, songs.date_added AS saved_date_added
        FROM songs CROSS JOIN youtube_tracks ON youtube_tracks.song_id = songs.id
        WHERE songs.id IN (:songIds)
    """)
    suspend fun getSavedTracks(songIds: List<Long>): List<SavedYouTubeTrack>

    /** Those of [songIds] that a like, a playlist, a bookmark or a download names. */
    @Query("""
        SELECT song_id FROM youtube_tracks
        WHERE song_id IN (:songIds) AND (
            song_id IN (SELECT songId FROM favorites WHERE isFavorite = 1)
            OR CAST(song_id AS TEXT) IN (SELECT song_id FROM playlist_songs)
            OR CAST(song_id AS TEXT) IN (SELECT song_id FROM audio_bookmarks)
            OR CAST(song_id AS TEXT) IN (SELECT song_id FROM offline_tracks)
        )
    """)
    suspend fun getUsedIds(songIds: List<Long>): List<Long>

    @Query("SELECT COUNT(*) FROM youtube_tracks")
    suspend fun count(): Int

    /**
     * The songs, oldest first, that aren't in the library and that no playlist, like, bookmark or
     * download names. With [keepPlayed] neither does the history or the play counts.
     */
    @Query("""
        SELECT song_id FROM youtube_tracks
        WHERE song_id NOT IN (SELECT id FROM songs)
            AND song_id NOT IN (SELECT songId FROM favorites WHERE isFavorite = 1)
            AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM playlist_songs)
            AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM audio_bookmarks)
            AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM offline_tracks)
            AND (:keepPlayed = 0 OR (
                CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM song_engagements)
                AND CAST(song_id AS TEXT) NOT IN (SELECT song_id FROM playback_events)
            ))
        ORDER BY remembered_at, song_id
    """)
    suspend fun getUnreferencedIds(keepPlayed: Boolean): List<Long>

    @Query("DELETE FROM youtube_tracks WHERE song_id IN (:songIds)")
    suspend fun deleteTracks(songIds: List<Long>)

    /** Deletes up to [limit] of the [getUnreferencedIds] that aren't among [queuedIds]. */
    @Transaction
    suspend fun deleteUnreferenced(queuedIds: Set<Long>, keepPlayed: Boolean, limit: Int = Int.MAX_VALUE) {
        getUnreferencedIds(keepPlayed).filter { it !in queuedIds }.take(limit)
            // Under SQLite's limit of 999 bound values.
            .chunked(900).forEach { deleteTracks(it) }
    }
}
