package com.lostf1sh.pixelplayeross.data.stats

import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.SongPlaybackSummary
import java.util.Locale

/**
 * The recap mix: a queue made from a period's own listening. Its songs are the period's most
 * listened ones still in the library, a few per artist so one favourite does not fill it, played
 * favourite first and spread so the same artist rarely plays twice in a row.
 */
internal object RecapMix {

    const val MAX_SONGS = 50
    const val MAX_SONGS_PER_ARTIST = 5

    /**
     * @param played the period's songs with their listening, in any order.
     * @param library songs still on the device by id; plays of anything else are left out.
     */
    fun build(
        played: List<SongPlaybackSummary>,
        library: Map<String, Song>,
        maxSongs: Int = MAX_SONGS,
        maxSongsPerArtist: Int = MAX_SONGS_PER_ARTIST
    ): List<Song> {
        if (maxSongs <= 0) return emptyList()
        // Stable sort: ties keep the order the summary ranked them in.
        val ranked = played
            .asSequence()
            .filter { it.totalDurationMs > 0L }
            .distinctBy { it.songId }
            .sortedWith(
                compareByDescending<SongPlaybackSummary> { it.totalDurationMs }.thenByDescending { it.playCount }
            )
            .mapNotNull { library[it.songId] }
            .toList()

        val picked = ArrayList<Song>(minOf(maxSongs, ranked.size))
        val passedOver = ArrayList<Song>()
        val perArtist = HashMap<String, Int>()
        for (song in ranked) {
            if (picked.size == maxSongs) break
            val key = artistKey(song)
            val count = perArtist[key] ?: 0
            if (count < maxSongsPerArtist) {
                picked += song
                perArtist[key] = count + 1
            } else {
                passedOver += song
            }
        }
        // A short history with few artists still gets a full mix: fill up in rank order.
        for (song in passedOver) {
            if (picked.size == maxSongs) break
            picked += song
        }
        return spreadArtists(picked)
    }

    /**
     * [songs] reordered so that, wherever another artist is left to choose, no artist follows
     * itself. Each step takes the best ranked song whose artist differs from the one just
     * played, so the leader still opens the mix and favourites still come early.
     */
    private fun spreadArtists(songs: List<Song>): List<Song> {
        if (songs.size < 3) return songs
        val remaining = songs.toMutableList()
        val ordered = ArrayList<Song>(songs.size)
        var lastArtist: String? = null
        while (remaining.isNotEmpty()) {
            val index = remaining.indexOfFirst { artistKey(it) != lastArtist }.takeIf { it >= 0 } ?: 0
            val next = remaining.removeAt(index)
            ordered += next
            lastArtist = artistKey(next)
        }
        return ordered
    }

    /** Songs without an artist tag never count as the same artist. */
    private fun artistKey(song: Song): String =
        song.displayArtist.trim().lowercase(Locale.ROOT).ifEmpty { "\u0000${song.id}" }
}
