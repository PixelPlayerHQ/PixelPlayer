package com.pixel.player.data.stats

import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * The library songs that have recorded plays, shared by Home and Stats. Summaries only ever look
 * up played songs, so the whole library is never read or kept for them. The songs are read again
 * once the history gains a song or the library changes.
 */
@Singleton
class PlayedSongsCache @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val musicRepository: MusicRepository
) {
    private class Entry(val songIds: Set<String>, val libraryVersion: Int, val songs: List<Song>)

    @Volatile
    private var entry: Entry? = null

    // Two screens may ask at once; without the lock both would read the same songs.
    private val mutex = Mutex()

    suspend fun songs(): List<Song> = mutex.withLock {
        // Taken before the songs are read: a change during the read makes the next call read again.
        val libraryVersion = musicRepository.libraryVersion.first()
        val songIds = playbackStatsRepository.loadPlayedSongIds()
        if (songIds.isEmpty()) return@withLock emptyList()
        entry?.takeIf { it.libraryVersion == libraryVersion && it.songIds == songIds }
            ?.let { return@withLock it.songs }
        musicRepository.getSongsByIdsOnce(songIds)
            .also { songs -> entry = Entry(songIds, libraryVersion, songs) }
    }

    fun clear() {
        entry = null
    }
}
