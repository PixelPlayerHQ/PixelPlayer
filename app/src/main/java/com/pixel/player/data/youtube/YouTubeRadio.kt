package com.pixel.player.data.youtube

import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Endless queues from YouTube Music. Remembers the station that runs, so that a queue goes on with
 * the same one instead of starting a new one from every last song.
 */
@Singleton
class YouTubeRadio @Inject constructor(
    private val catalog: dagger.Lazy<YouTubeMusicCatalog>,
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val preferences: YouTubeMusicPreferences,
) {
    private class Station(page: YouTubeTrackPage, seedVideoId: String) {
        private val seenVideoIds = hashSetOf(seedVideoId)

        /** Tracks of the pages so far that were not asked for yet. */
        val waiting = ArrayDeque<YouTubeTrack>()
        var continuation: String? = null
            private set

        /** Songs handed out, the user's own files that stand in for a track among them. */
        val offeredIds: MutableSet<String> = ConcurrentHashMap.newKeySet()

        init {
            add(page)
        }

        fun add(page: YouTubeTrackPage) {
            page.tracks.filterTo(waiting) { seenVideoIds.add(it.videoId) }
            continuation = page.continuation
        }

        fun end() {
            continuation = null
        }
    }

    private val mutex = Mutex()

    @Volatile
    private var station: Station? = null

    /**
     * The first songs of a station that starts with [track], [track] itself first.
     *
     * @throws YouTubeException when YouTube Music has none.
     */
    suspend fun start(track: YouTubeTrack): List<Song> = mutex.withLock {
        val started = Station(catalog.get().radio(track.videoId), track.videoId)
        val songs = library.get().playable(listOf(track) + started.waiting).distinctBy(Song::id)
        started.waiting.clear()
        songs.mapTo(started.offeredIds, Song::id)
        station = started
        songs
    }

    /** Whether the running station brought [songId], which can also be a file of the user's own. */
    fun hasOffered(songId: String): Boolean = station?.offeredIds?.contains(songId) == true

    /**
     * Up to [count] songs to play after [tail], none of them in [excluded]: from the running station
     * when it brought [tail], else from a new one. Empty while the beta is off.
     *
     * @throws YouTubeException when YouTube Music has none.
     */
    suspend fun continueAfter(tail: Song, excluded: Set<String>, count: Int): List<Song> = mutex.withLock {
        if (count <= 0 || !preferences.enabled.first()) return@withLock emptyList()
        val running = station?.takeIf { tail.id in it.offeredIds }
        val songs = running?.take(excluded, count).orEmpty()
        if (songs.isNotEmpty()) return@withLock songs
        // There is no station, or it has come to its end.
        val videoId = YouTubeIds.videoIdOf(tail.contentUriString) ?: return@withLock emptyList()
        val started = Station(catalog.get().radio(videoId), videoId)
        started.offeredIds += tail.id
        station = started
        started.take(excluded, count)
    }

    private suspend fun Station.take(excluded: Set<String>, count: Int): List<Song> {
        val songs = LinkedHashMap<String, Song>()
        var pagesLeft = MAX_PAGES
        while (songs.size < count) {
            if (waiting.isEmpty() && (pagesLeft-- == 0 || !loadMore(hasSongs = songs.isNotEmpty()))) break
            val tracks = List(minOf(count - songs.size, waiting.size)) { waiting.removeFirst() }
            for (song in library.get().playable(tracks)) {
                if (song.id !in excluded) songs.putIfAbsent(song.id, song)
            }
        }
        offeredIds += songs.keys
        return songs.values.toList()
    }

    /** Returns false at the end of the station. */
    private suspend fun Station.loadMore(hasSongs: Boolean): Boolean {
        val next = continuation ?: return false
        try {
            add(catalog.get().radioMore(next))
        } catch (e: YouTubeException) {
            if (hasSongs) return false
            // A continuation does not work forever; a new station does.
            if (e.problem != YouTubeProblem.CHANGED) throw e
            end()
            return false
        }
        return true
    }

    private companion object {
        /** Pages read for one batch before giving up on a station that only repeats itself. */
        const val MAX_PAGES = 3
    }
}
