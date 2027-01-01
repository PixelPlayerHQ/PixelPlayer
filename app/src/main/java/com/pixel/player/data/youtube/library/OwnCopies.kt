package com.pixel.player.data.youtube.library

import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.importer.PlaylistTextNormalizer
import com.pixel.player.data.youtube.model.YouTubeTrack
import kotlin.math.abs

/**
 * Finds the user's own files among remote tracks. A file counts as the track when its title has the
 * same [RecordingTitle], both share an artist and they are equally long.
 *
 * Search results and many shelves don't tell the length. There the title and the artist decide for
 * a song, which YouTube Music lists as the recording the label released. A video can be anything,
 * so one of unknown length is never the same.
 *
 * An explicit file never stands in for a track that isn't. The other way round it may, because
 * many files don't say that they are explicit.
 */
internal object OwnCopies {
    private const val LENGTH_TOLERANCE_MS = 3_000L

    /** "Artist - Title", how videos are mostly called. */
    private val NAMED_ARTIST = Regex("""^(.+?)\s+[-–—|]\s+(.+)$""")

    /** What YouTube appends to the names of artists' channels. */
    private val CHANNEL_SUFFIX = Regex("""\s*(?:-\s*topic|vevo|official)\s*$""", RegexOption.IGNORE_CASE)
    private val VARIOUS_ARTISTS = setOf("variousartists", "various", "va")
    private val NO_ARTIST = VARIOUS_ARTISTS + setOf("", "unknown", "unknownartist")

    /** The [RecordingTitle] keys a file of [track] can have. */
    fun titleKeysOf(track: YouTubeTrack): Set<String> = Wanted(track).titleKeys

    /** The song among [songs] that each of [tracks] is, by video id. Tracks without one are left out. */
    fun find(tracks: List<YouTubeTrack>, songs: List<Song>): Map<String, Song> {
        if (songs.isEmpty()) return emptyMap()
        val songsByTitle = songs.groupBy { RecordingTitle.keyOf(it.title) }
        val found = HashMap<String, Song>()
        for (track in tracks) {
            val wanted = Wanted(track)
            val copies = wanted.titleKeys.flatMap { titleKey ->
                songsByTitle[titleKey].orEmpty().filter { wanted.isCopy(it, titleKey) }
            }
            val best = if (copies.size < 2) copies.firstOrNull() else copies.minWith(wanted.closest)
            if (best != null) found[track.videoId] = best
        }
        return found
    }

    private class Wanted(private val track: YouTubeTrack) {
        /** Whose song a file with each of these titles has to be. */
        private val artistsByTitle: Map<String, Set<String>>
        val titleKeys: Set<String> get() = artistsByTitle.keys

        init {
            val artists = artistKeysOf(track.artists.map { it.name })
            val named = NAMED_ARTIST.find(track.title)
            val namedArtists = named?.let { artistKeysOf(listOf(it.groupValues[1])) }.orEmpty()
            // A label's or a fan's channel stands where the artist should, who is in the title then.
            val isNamed = namedArtists.isNotEmpty() && (track.isVideo || namedArtists.any { it in artists })
            artistsByTitle = buildMap {
                if (named != null && isNamed) {
                    // The channel may have a song of its own that is called like the rest of the title.
                    val isOwnSong = namedArtists.any { it in artists }
                    put(RecordingTitle.keyOf(named.groupValues[2]), if (isOwnSong) artists + namedArtists else namedArtists)
                }
                put(RecordingTitle.keyOf(track.title), if (isNamed) artists + namedArtists else artists)
            }
        }

        private val titleMarks by lazy(LazyThreadSafetyMode.NONE) { RecordingTitle.marksIn(track.title) }
        private val albumMarks by lazy(LazyThreadSafetyMode.NONE) { marksOfAlbum(track.album?.title) }

        /** Whether [song], a file under [titleKey], is this track. */
        fun isCopy(song: Song, titleKey: String): Boolean {
            val artistKeys = artistsByTitle.getValue(titleKey)
            return isSameLength(song) &&
                (track.isExplicit || !song.isExplicit) &&
                // A concert's tracks are often called like the studio ones; only the album tells.
                marksOfAlbum(song.album) == albumMarks &&
                artistKeysOf(song.artists.map { it.name } + song.artist).any { it in artistKeys }
        }

        private fun isSameLength(song: Song): Boolean = when {
            song.duration <= 0L -> false
            track.durationMs <= 0L -> !track.isVideo
            else -> abs(track.durationMs - song.duration) <= LENGTH_TOLERANCE_MS
        }

        /** The same album first, then the closest length. */
        val closest: Comparator<Song> by lazy(LazyThreadSafetyMode.NONE) {
            val album = track.album?.let { PlaylistTextNormalizer.normalize(it.title) }
            compareBy(
                { PlaylistTextNormalizer.normalize(it.album) != album },
                { if (track.durationMs > 0L) abs(track.durationMs - it.duration) else 0L },
                { it.id }
            )
        }

        private fun marksOfAlbum(album: String?): Set<String> =
            if (album == null) emptySet() else RecordingTitle.marksIn(album) - titleMarks
    }

    /** Whether [credit] stands for a compilation instead of an artist. */
    fun isVariousArtists(credit: String): Boolean =
        PlaylistTextNormalizer.artistKey(credit).replace(" ", "") in VARIOUS_ARTISTS

    /**
     * Whether an album in the library that is credited to [names] can be the one on YouTube Music by
     * [albumArtist]. Only the page of that album tells who it is by. Without it one of the
     * [trackArtists] has to be among the names.
     */
    fun isAlbumBy(names: List<String>, albumArtist: String?, trackArtists: () -> List<String>): Boolean {
        val keys = artistKeysOf(names)
        return when {
            albumArtist == null -> artistKeysOf(trackArtists()).any { it in keys }
            isVariousArtists(albumArtist) -> names.any(::isVariousArtists)
            else -> artistKeysOf(listOf(albumArtist)).any { it in keys }
        }
    }

    /** Every artist in [credits], alone and as the whole credit, so that "Simon & Garfunkel" is one too. */
    fun artistKeysOf(credits: List<String>): Set<String> =
        credits.flatMapTo(HashSet()) { credit ->
            val name = credit.replace(CHANNEL_SUFFIX, "")
            (PlaylistTextNormalizer.artistKeys(name) + PlaylistTextNormalizer.artistKey(name))
                .map { it.replace(" ", "") }
        } - NO_ARTIST
}
