package com.pixel.player.data.worker

import androidx.room.withTransaction
import com.pixel.player.data.cue.isCueSongId
import com.pixel.player.data.database.LocalSongFile
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.PlaylistSongEntity
import com.pixel.player.data.database.RemovedSongEntity
import com.pixel.player.data.database.SongCover
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.database.SongIdMoveEntity
import com.pixel.player.data.database.withRejectionsOf
import com.pixel.player.data.database.mergeFavorites
import com.pixel.player.data.youtube.library.YouTubeAlbums
import com.pixel.player.utils.LocalArtworkUri
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import kotlinx.coroutines.flow.Flow
import kotlin.random.Random

/**
 * Takes local songs out of the library when their files disappear, without losing what the user
 * did with them, and hands that data to the song again when it returns, also under a new id.
 */
class LocalSongStore @Inject constructor(
    private val database: PixelPlayerDatabase,
    private val youTubeAlbums: dagger.Lazy<YouTubeAlbums>
) {
    private val dao = database.localSongDao()
    private val musicDao = database.musicDao()

    suspend fun getLibraryFiles(): List<LocalSongFile> = dao.getLibraryFiles()

    /**
     * Songs out of the library that MediaStore may still list. Hidden tracks of a CUE sheet are not
     * among them: their ids are the app's own, and their file is the image of the whole album.
     */
    suspend fun getRemovedSongs(): List<RemovedSongEntity> = dao.getRemovedSongs().filterNot { isCueSongId(it.songId) }

    /** The songs the user hid, the last hidden first, without those whose file is gone. */
    val hiddenSongs: Flow<List<RemovedSongEntity>> get() = dao.observeHiddenSongs()

    /** Every song the user hid, also those whose file is gone: they stay hidden if it returns. */
    suspend fun getAllHiddenSongs(): List<RemovedSongEntity> = dao.getAllHiddenSongs()

    suspend fun getHiddenSongIds(): Set<Long> = musicDao.getHiddenSongIds().toHashSet()

    /**
     * Takes the local songs among [songIds] out of the library until [showSongs]. Everything the
     * user did with them is kept, as for songs in excluded folders.
     */
    suspend fun hideSongs(songIds: Collection<Long>, nowMs: Long = System.currentTimeMillis()) {
        val localIds = songIds.filter { it > 0L }.distinct()
        if (localIds.isEmpty()) return
        database.withTransaction {
            localIds.inChunks {
                // Songs that already are out of the library, like those of a folder excluded since.
                dao.setHiddenAt(it, hiddenAt = nowMs)
                dao.recordRemovedSongs(it, deletedAt = null, hiddenAt = nowMs)
            }
            musicDao.hideSongsKeepingUserData(localIds)
            placeYouTubeSongs()
        }
    }

    /** Deletes songs for good, see [com.pixel.player.data.database.MusicDao.deleteSongsAndRelatedData]. */
    suspend fun deleteSongs(songIds: List<Long>) = database.withTransaction {
        musicDao.deleteSongsAndRelatedData(songIds)
        placeYouTubeSongs()
    }

    /** Lets the saved songs of YouTube Music follow the local songs of their albums, see [YouTubeAlbums.placeAll]. */
    suspend fun placeYouTubeSongs() = youTubeAlbums.get().placeAll()

    /** Lets the next scan bring hidden songs back, with everything they had. */
    suspend fun showSongs(songIds: Collection<Long>) {
        if (songIds.isEmpty()) return
        database.withTransaction {
            songIds.inChunks { dao.setHiddenAt(it, hiddenAt = null) }
        }
    }

    /**
     * Applies [changes]. The rows for songs with a new id are added by the scan that follows, and
     * what is stored about them outside the database follows with [SongIdMoves].
     */
    internal suspend fun applyChanges(
        changes: LocalSongChanges,
        nowMs: Long = System.currentTimeMillis()
    ) {
        if (changes.isEmpty) return
        database.withTransaction {
            changes.hiddenIds.inChunks { dao.recordRemovedSongs(it, deletedAt = null) }
            changes.deletedIds.inChunks {
                // Library songs get their row here, songs that were hidden already have one.
                dao.recordRemovedSongs(it, deletedAt = nowMs)
                dao.setDeletedAt(it, deletedAt = nowMs)
            }
            changes.foundIds.inChunks { dao.setDeletedAt(it, deletedAt = null) }
            musicDao.hideSongsKeepingUserData((changes.hiddenIds + changes.deletedIds).toList())

            val newIds = changes.newIds + changes.reusedIds.associateWith { parkedId() }
            val removed = readAll(newIds.keys.toList(), dao::getRemovedSongsByIds)
            newIds.keys.inChunks { musicDao.deleteRemovedSongs(it) }
            dao.insertRemovedSongs(removed.map { it.copy(songId = newIds.getValue(it.songId)) })
            musicDao.moveHiddenSongArtists(newIds)
            moveSongData(newIds)
            recordMoves(removed, newIds)
        }
    }

    /**
     * Makes the stored tracks of CUE sheets agree with those just [scanned], see
     * [findCueTrackChanges]. Runs before the scan stores them. Returns whether anything changed.
     */
    internal suspend fun reconcileCueTracks(scanned: List<RawSongData>): Boolean {
        val library = dao.getCueTracks()
        val removed = if (scanned.isEmpty()) emptyList() else dao.getRemovedCueTracks()
        val changes = findCueTrackChanges(library, removed.filter { isCueSongId(it.songId) }, scanned)
        applyChanges(changes)
        return !changes.isEmpty
    }

    /**
     * Gives the data of deleted songs to the library songs they turned into, see
     * [matchDeletedSongs]. Returns the new ids by old id. What is stored outside the database
     * follows with [SongIdMoves]. A song that the user had hidden is hidden again.
     */
    suspend fun relinkDeletedSongs(): Map<Long, Long> = database.withTransaction {
        val deleted = dao.getDeletedSongs()
        if (deleted.isEmpty()) return@withTransaction emptyMap()
        val newIds = matchDeletedSongs(deleted, dao.getLibraryTags())
        moveSongData(newIds)
        deleted.forEach { song ->
            val newId = newIds[song.songId]
            if (newId != null && song.mbRecordingId != null) {
                dao.fillMusicBrainzIds(newId, song.mbRecordingId, song.mbReleaseId, song.mbArtistId)
            }
        }
        recordMoves(deleted.filter { it.songId in newIds }, newIds)
        newIds.keys.inChunks { musicDao.deleteRemovedSongs(it) }
        musicDao.releaseHiddenSongs(newIds.keys)
        deleted.filter { it.hiddenAt != null && it.songId in newIds }
            .groupBy({ checkNotNull(it.hiddenAt) }, { newIds.getValue(it.songId) })
            .forEach { (hiddenAt, songIds) -> hideSongs(songIds, hiddenAt) }
        newIds
    }

    /**
     * Drops the likes and lyrics of songs that were deleted too long ago to expect them back. The
     * song itself stays noted while anything still names it, [otherUsedIds] included: MediaStore
     * can give its id to another file, which must not take those over.
     */
    suspend fun forgetLongDeletedSongs(
        otherUsedIds: Set<Long>,
        nowMs: Long = System.currentTimeMillis()
    ) = database.withTransaction {
        val cutoff = nowMs - DELETED_SONG_RETENTION_MS
        dao.deleteLikesOfSongsDeletedBefore(cutoff)
        dao.deleteLyricsOfSongsDeletedBefore(cutoff)
        dao.deleteLyricsLookupsOfSongsDeletedBefore(cutoff)
        val unusedIds = dao.getUnusedSongIdsDeletedBefore(cutoff).filter { it !in otherUsedIds }
        unusedIds.inChunks { musicDao.deleteRemovedSongs(it) }
        musicDao.releaseHiddenSongs(unusedIds)
    }

    /**
     * Gives the songs that had no cover one to load again, for when covers are looked for in other
     * places than before. The scan stores no cover for a song it found none for.
     */
    suspend fun lookForMissingCoversAgain() {
        val covers = dao.getFilesWithoutCover()
            .map { SongCover(it.id, LocalArtworkUri.buildSongUriForFile(it.id, it.filePath)) }
        database.withTransaction {
            dao.updateSongCovers(covers)
            dao.fillLocalAlbumCovers()
        }
    }

    /**
     * An id for a song whose own id names another file now. MediaStore counts ids up from 1, so
     * nothing real gets near the upper half of the range, and there no id comes up twice.
     */
    private fun parkedId(): Long = Random.nextLong(from = Long.MAX_VALUE / 2, until = Long.MAX_VALUE)

    /** Notes that [songs] got [newIds], for what is stored outside the database. See [SongIdMoves]. */
    private suspend fun recordMoves(songs: List<RemovedSongEntity>, newIds: Map<Long, Long>) {
        val batch = UUID.randomUUID().toString()
        dao.insertSongIdMoves(
            songs.map { song ->
                SongIdMoveEntity(
                    batch = batch,
                    oldId = song.songId,
                    newId = newIds.getValue(song.songId),
                    title = song.title,
                    duration = song.duration
                )
            }
        )
    }

    /**
     * Moves everything stored under the keys of [newIds] to the matching values. All rows are read
     * before any is written, because the ids can overlap: song 5 becomes 7 while 7 becomes 9. A
     * song that already has data under the new id keeps its own like time, its place in the user's
     * order of the liked songs if it has one, and its lyrics unless only the moved ones were chosen
     * by the user. Rejected lyrics and plays are added up.
     */
    private suspend fun moveSongData(newIds: Map<Long, Long>) {
        if (newIds.isEmpty()) return
        val oldIds = newIds.keys.toList()
        val newKeys = newIds.entries.associate { (oldId, newId) -> oldId.toString() to newId.toString() }
        val oldKeys = newKeys.keys.toList()
        val targetIds = newIds.values.distinct()
        val stayingKeys = targetIds.filter { it !in newIds }.map { it.toString() }

        val favorites = readAll(oldIds, dao::getFavorites).map { it.copy(songId = newIds.getValue(it.songId)) }
        val lyrics = readAll(oldIds, dao::getLyrics).map { it.copy(songId = newIds.getValue(it.songId)) }
        val lookups = readAll(oldIds, dao::getLyricsLookups).map { it.copy(songId = newIds.getValue(it.songId)) }
        oldIds.inChunks {
            musicDao.deleteFavoritesBySongIds(it)
            musicDao.deleteLyricsBySongIds(it)
            musicDao.deleteLyricsLookupsBySongIds(it)
        }
        val targetFavorites = readAll(targetIds, dao::getFavorites).associateBy { it.songId }
        dao.insertFavorites(
            favorites.groupBy { it.songId }.map { (songId, moved) -> mergeFavorites(targetFavorites[songId], moved) }
        )
        val targetLyrics = readAll(targetIds, dao::getLyrics).associateBy { it.songId }
        dao.insertLyrics(
            lyrics.filter { moved ->
                val own = targetLyrics[moved.songId]
                own == null || (LyricsOrigin.isUserChoice(moved.source) && !LyricsOrigin.isUserChoice(own.source))
            }
        )
        val targetLookups = readAll(targetIds, dao::getLyricsLookups).associateBy { it.songId }
        dao.insertLyricsLookups(lookups.map { targetLookups[it.songId]?.withRejectionsOf(it) ?: it })

        val engagements = readAll(oldKeys, dao::getEngagements).map { it.copy(songId = newKeys.getValue(it.songId)) }
        val targetEngagements = readAll(stayingKeys, dao::getEngagements)
        oldKeys.inChunks { dao.deleteEngagements(it) }
        dao.insertEngagements(
            (engagements + targetEngagements).groupBy { it.songId }.values.map { it.reduce(::addPlays) }
        )

        val playlistsWithTarget = readAll(stayingKeys, dao::getPlaylistEntries)
            .mapTo(HashSet()) { it.playlistId to it.songId }
        val (duplicates, moved) = readAll(oldKeys, dao::getPlaylistEntries).partition { entry: PlaylistSongEntity ->
            (entry.playlistId to newKeys.getValue(entry.songId)) in playlistsWithTarget
        }
        dao.deletePlaylistEntries(duplicates)
        dao.replacePlaylistEntries(moved.map { it.copy(songId = newKeys.getValue(it.songId)) })

        dao.replacePlaybackEvents(
            readAll(oldKeys, dao::getPlaybackEvents).map { it.copy(songId = newKeys.getValue(it.songId)) }
        )
        dao.replaceBookmarks(readAll(oldKeys, dao::getBookmarks).map { it.copy(songId = newKeys.getValue(it.songId)) })

        val transitions = (readAll(oldKeys, dao::getTransitionsFrom) + readAll(oldKeys, dao::getTransitionsTo))
            .distinctBy { it.id }
        dao.deleteTransitions(transitions)
        dao.insertTransitions(
            transitions.map { rule ->
                rule.copy(
                    fromTrackId = newKeys[rule.fromTrackId] ?: rule.fromTrackId,
                    toTrackId = newKeys[rule.toTrackId] ?: rule.toTrackId
                )
            }
        )
    }

    private fun addPlays(a: SongEngagementEntity, b: SongEngagementEntity) = a.copy(
        playCount = a.playCount + b.playCount,
        totalPlayDurationMs = a.totalPlayDurationMs + b.totalPlayDurationMs,
        lastPlayedTimestamp = maxOf(a.lastPlayedTimestamp, b.lastPlayedTimestamp)
    )

    private suspend fun <K> Collection<K>.inChunks(block: suspend (List<K>) -> Unit) {
        chunked(IDS_PER_QUERY).forEach { block(it) }
    }

    private suspend fun <K, T> readAll(ids: List<K>, read: suspend (List<K>) -> List<T>): List<T> =
        ids.chunked(IDS_PER_QUERY).flatMap { read(it) }

    private companion object {
        /** Under SQLite's limit of 999 bound values, with room for a query's other arguments. */
        const val IDS_PER_QUERY = 900

        /** Longer than the 30 days Android keeps files in the trash, from where they can return. */
        val DELETED_SONG_RETENTION_MS = TimeUnit.DAYS.toMillis(60)
    }
}
