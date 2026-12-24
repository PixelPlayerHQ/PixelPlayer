package com.pixel.player.data.playlist.nlp

import com.pixel.player.data.model.Song
import kotlin.math.abs

/**
 * Songs of which a mix should hold only one copy per recording, such as the phone's and the
 * server's file of a song, or an album track that is also on the deluxe edition.
 *
 * Copies have the same main artist and title and nearly the same length, so live versions and
 * remixes count as recordings of their own. A song without a known artist, a title or a length is
 * never a copy of another one: untagged "Track 01" files are different songs.
 */
class RecordingSet {
    private val songsByName = HashMap<String, MutableList<Song>>()

    /** Adds [song] and returns true, or returns false when a copy of it is already here. */
    fun add(song: Song): Boolean = add(nameOf(song), song)

    fun add(indexed: IndexedSong): Boolean = add(indexed.recordingName, indexed.song)

    operator fun contains(song: Song): Boolean = copyOf(song) != null

    operator fun contains(indexed: IndexedSong): Boolean =
        find(indexed.recordingName, indexed.song.duration) != null

    /** The copy of [song] in this set, which may be [song] itself. */
    fun copyOf(song: Song): Song? =
        if (songsByName.isEmpty()) null else find(nameOf(song), song.duration)

    private fun add(name: String?, song: Song): Boolean {
        if (name == null) return true
        if (find(name, song.duration) != null) return false
        songsByName.getOrPut(name) { ArrayList(1) } += song
        return true
    }

    private fun find(name: String?, durationMs: Long): Song? =
        name?.let(songsByName::get)?.firstOrNull { abs(it.duration - durationMs) <= LENGTH_TOLERANCE_MS }

    companion object {
        /** Servers round lengths to seconds, and editions differ in the silence around a track. */
        private const val LENGTH_TOLERANCE_MS = 3_000L

        private fun nameOf(song: Song): String? =
            nameOf(IndexedSong.metadataKey(song.primaryArtist.name), song)

        /** What copies of [song] share besides their length, or null when that is unknown. */
        internal fun nameOf(artistKey: String, song: Song): String? {
            if (artistKey.isEmpty() || song.duration <= 0) return null
            val title = IndexedSong.metadataKey(song.title)
            return if (title.isEmpty()) null else "$artistKey|$title"
        }
    }
}
