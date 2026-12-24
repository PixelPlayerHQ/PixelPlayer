package com.pixel.player.data.stats

import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Library songs that have recorded plays, shared by Home and Stats. Summaries only ever look up
 * the songs played in their range, so neither the whole library nor every played song is read for
 * them. A song is read once, and again after the library changed.
 */
@Singleton
class PlayedSongsCache @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val musicRepository: MusicRepository
) {
    /** The songs read so far, by id; null for a song that is no longer in the library. */
    private class Entry(val libraryVersion: Int) {
        val songsById = HashMap<String, Song?>()
    }

    @Volatile
    private var entry: Entry? = null

    // Two screens may ask at once; without the lock both would read the same songs.
    private val mutex = Mutex()

    /** The songs of [songIds] that are still in the library. */
    suspend fun songs(songIds: Set<String>): List<Song> = mutex.withLock {
        if (songIds.isEmpty()) return@withLock emptyList()
        // Taken before the songs are read: a change during the read makes the next call read again.
        val libraryVersion = musicRepository.libraryVersion.first()
        val current = entry?.takeIf { it.libraryVersion == libraryVersion } ?: Entry(libraryVersion)
        val songsById = current.songsById
        val unread = songIds.filterNotTo(HashSet(), songsById::containsKey)
        if (unread.isNotEmpty()) {
            val found = musicRepository.getSongsByIdsOnce(unread).associateBy { it.id }
            unread.forEach { songsById[it] = found[it] }
            entry = current
        }
        songIds.mapNotNull(songsById::get)
    }

    /** Every song with a recorded play that is still in the library. */
    suspend fun allSongs(): List<Song> = songs(playbackStatsRepository.loadPlayedSongIds())

    /** Lets go of the songs, for when the history is empty or is to be read anew. */
    fun clear() {
        entry = null
    }
}
