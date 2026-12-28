package com.pixel.player.data.worker

import android.content.Context
import android.provider.MediaStore
import coil.imageLoader
import com.pixel.player.data.cue.isCueSongId
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.toSong
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SongIdMove
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.model.newIdOf
import com.pixel.player.data.model.withNewSongIds
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.MediaItemBuilder
import dagger.Lazy
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Makes what is stored outside the database follow local songs that got new ids. [LocalSongStore]
 * notes the moves together with its own changes, and they stay noted until everything here has
 * followed, so a sync that is stopped in between is made up for by the next one.
 */
@Singleton
class SongIdMoves @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: PixelPlayerDatabase,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val mixPreferences: Lazy<MixPreferences>,
    private val playbackStatsRepository: Lazy<PlaybackStatsRepository>
) {
    private val dao = database.localSongDao()
    private val mutex = Mutex()
    private val _applied = MutableSharedFlow<List<SongIdMoveBatch>>()

    /** Moves the settings already follow; for the mixes, which hold songs in memory. */
    val applied: SharedFlow<List<SongIdMoveBatch>> = _applied.asSharedFlow()

    /**
     * Gives the songs in the playing queue their new ids and returns once they have them. Set by
     * the playback service while it runs.
     */
    @Volatile
    var playingQueueMover: (suspend (List<SongIdMoveBatch>) -> Unit)? = null

    /**
     * Drops the covers cached under ids that name other files now. Has to run before a scan reads
     * those files, because it takes a song without a cover from this cache as well.
     */
    suspend fun clearCachedCovers() {
        val moves = dao.getSongIdMoves()
        if (moves.isEmpty()) return
        moves.flatMapTo(HashSet()) { listOf(it.oldId, it.newId) }
            .forEach { AlbumArtUtils.clearCacheForSong(context, it) }
        context.imageLoader.memoryCache?.clear()
        AlbumArtUtils.notifyArtworkCacheInvalidated()
    }

    /** Applies every move that is still noted. Runs after the scan, which adds the songs under their new ids. */
    suspend fun apply() {
        mutex.withLock {
            val moves = dao.getSongIdMoves()
            if (moves.isEmpty()) return
            val batches = moves.groupBy { it.batch }.map { (key, songs) ->
                SongIdMoveBatch(
                    key = key,
                    moves = songs.map {
                        SongIdMove(it.oldId.toString(), it.newId.toString(), it.title, it.duration)
                    }
                )
            }
            userPreferencesRepository.moveSongIds(batches)
            mixPreferences.get().moveSongIds(batches)
            // The playing queue goes first: it saves itself, and must not bring the old ids back.
            playingQueueMover?.invoke(batches)
            moveSavedQueue(batches)
            // Again, for a playback service that started meanwhile and read the saved queue before.
            playingQueueMover?.invoke(batches)
            _applied.emit(batches)
            playbackStatsRepository.get().reloadHistory()
            dao.deleteSongIdMovesUpTo(moves.last().id)
        }
    }

    /** Songs that settings outside the database still name. */
    suspend fun songIdsInSettings(): Set<Long> =
        (userPreferencesRepository.getLyricsSyncOffsets().keys + mixPreferences.get().mixExclusions().songIds)
            .mapNotNullTo(HashSet()) { it.toLongOrNull() }

    private suspend fun moveSavedQueue(batches: List<SongIdMoveBatch>) {
        val saved = userPreferencesRepository.getPlaybackQueueSnapshotOnce() ?: return
        val newIds = saved.items.mapNotNullTo(HashSet()) { item ->
            batches.newIdOf(item.mediaId, item.title, item.durationMs).takeIf { it != item.mediaId }
        }
        if (newIds.isEmpty()) return
        val songs = newIds.mapNotNull { it.toLongOrNull() }.chunked(IDS_PER_QUERY)
            .flatMap { database.musicDao().getSongsByIdsForSync(it) }
            .map { it.toSong() }
            .associateBy { it.id }
        userPreferencesRepository.updatePlaybackQueueSnapshot { snapshot ->
            snapshot.withNewSongIds(batches) { item, newId ->
                val song = songs[newId]
                item.copy(
                    mediaId = newId,
                    uri = song?.let { MediaItemBuilder.playbackUri(it).toString() } ?: withMediaId(item.uri, newId),
                    artworkUri = song?.albumArtUriString,
                    filePath = song?.path ?: item.filePath
                )
            }
        }
    }

    private companion object {
        const val IDS_PER_QUERY = 900
    }
}

/** This song under its new id: as it is in [library], by id, or else only with the id replaced. */
internal fun Song.withNewId(newId: String, library: Map<String, Song>): Song =
    library[newId] ?: copy(id = newId, contentUriString = withMediaId(contentUriString, newId))

/**
 * A MediaStore [uri] for [songId]. A file URI names its file whatever the song's id, and stays. So
 * does the one of a CUE track, which names the album image.
 */
internal fun withMediaId(uri: String, songId: String): String {
    if (songId.toLongOrNull()?.let(::isCueSongId) == true) return uri
    val mediaUri = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString()
    return if (uri.startsWith("$mediaUri/")) "$mediaUri/$songId" else uri
}
