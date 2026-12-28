package com.pixel.player.data.backup.module

import com.pixel.player.data.cue.isCueSongId
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongSummary
import com.pixel.player.data.database.toSong
import com.pixel.player.data.model.Song
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs

/**
 * Song metadata stored alongside backed-up song ids, for matching on another device. [path] is
 * null in backups from before it was added, and for songs known by their tags alone.
 */
data class BackupSongMetadata(
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,
    val path: String? = null
)

/**
 * Local songs are keyed by MediaStore id, a positive number. Synced cloud songs have negative ids
 * derived from the server's, and songs played straight off a server have ids like "navidrome_…":
 * both are the same on every device.
 */
internal fun isMediaStoreSongId(songId: String): Boolean = (songId.toLongOrNull() ?: 0L) > 0L

/**
 * Song ids are MediaStore ids: they differ between devices and can even be reused for another
 * song after a rescan. Sections that store song ids export [BackupSongMetadata] next to them, or
 * have the archive hold it for all of them once, and resolve them against the current library on
 * restore.
 */
@Singleton
class BackupSongResolver @Inject constructor(private val musicDao: MusicDao) {

    /**
     * Metadata for the local songs among [songIds], also for those that left the library but keep
     * their records here. Other songs are left out.
     */
    suspend fun metadataFor(songIds: Collection<String>): Map<String, BackupSongMetadata> {
        if (songIds.isEmpty()) return emptyMap()
        val wanted = songIds.toSet()
        return (musicDao.getRemovedSongSummaries() + musicDao.getAllLocalSongSummaries())
            .filter { it.id.toString() in wanted }
            .associate {
                it.id.toString() to
                    BackupSongMetadata(it.title, it.artistName, it.albumName, it.duration, it.filePath)
            }
    }

    /**
     * The library songs (any source) among [songIds], by id. Ids the library doesn't have are
     * left out, so this doubles as an existence check.
     */
    suspend fun songsFor(songIds: Collection<String>): Map<String, Song> {
        val longIds = songIds.mapNotNull { it.toLongOrNull() }.distinct()
        if (longIds.isEmpty()) return emptyMap()
        // Chunked to stay under SQLite's bound-variable limit on older devices.
        return longIds.chunked(SQLITE_CHUNK_SIZE)
            .flatMap { musicDao.getSongsByIdsListSimple(it) }
            .associate { it.id.toString() to it.toSong() }
    }

    /** A snapshot of the current library to resolve many ids against. */
    suspend fun library(): Library = Library(musicDao.getAllLocalSongSummaries())

    /** Finds the songs of one backup, described by [songs], in the current library. */
    suspend fun matcher(songs: Map<String, BackupSongMetadata>): Matcher = Matcher(library(), songs)

    /**
     * Whether two titles, or two artists, are the same as far as matching goes: case and outer
     * whitespace are ignored.
     */
    fun sameTag(a: String, b: String): Boolean = normalize(a) == normalize(b)

    class Library internal constructor(summaries: List<SongSummary>) {
        private val byId = summaries.associateBy { it.id.toString() }
        private val byTitleArtist: Map<String, List<SongSummary>> =
            summaries.groupBy { matchKey(it.title, it.artistName) }
        private val byTitle: Map<String, List<SongSummary>> by lazy(LazyThreadSafetyMode.NONE) {
            summaries.groupBy { normalize(it.title) }
        }
        /** More than one song for the album image of a CUE sheet. */
        private val byPath: Map<String, List<SongSummary>> by lazy(LazyThreadSafetyMode.NONE) {
            summaries.groupBy { it.filePath }
        }

        val isEmpty: Boolean get() = byId.isEmpty()

        operator fun contains(songId: String): Boolean = songId in byId

        /**
         * The ids of the songs titled [title], whatever their artist. For callers that only know
         * the display artist, which [resolve] can't match against the library's artist column.
         */
        fun songIdsTitled(title: String): List<String> =
            byTitle[normalize(title)].orEmpty().map { it.id.toString() }

        /**
         * The current id of the song a backup called [backupSongId], or null without a confident
         * match.
         *
         * 1. Direct id match, verified against metadata when there is some (same-device restore):
         *    the same title and artist, or the same file with its tags edited since. The file alone
         *    says nothing about a track of a CUE sheet, which shares it with the other tracks.
         * 2. A direct id that now names a different song falls through to metadata matching.
         * 3. The file at the same path, if its title or exact length confirms it.
         * 4. Title + artist (case-insensitive), narrowed down by album, then by duration, then by
         *    file name. A song whose album and duration both differ is another recording.
         * 5. Still ambiguous: no match, rather than risk the wrong song.
         */
        fun resolve(backupSongId: String, meta: BackupSongMetadata?): String? {
            val directMatch = byId[backupSongId]
            if (meta == null) return directMatch?.let { backupSongId }
            if (directMatch != null) {
                val isSameFile = samePath(meta, directMatch)
                val isKnown = if (isSameFile) !sharesFile(directMatch) else sameTags(meta, directMatch)
                if (isKnown) return backupSongId
            }

            val sameFile = meta.path?.takeIf { it.isNotEmpty() }?.let { byPath[it] }.orEmpty()
            val confirmed = sameFile.filter { normalize(meta.title) == normalize(it.title) }
                .ifEmpty { sameFile.filter { meta.duration > 0L && meta.duration == it.duration } }
                .narrow { meta.duration == it.duration }
            (confirmed.singleOrNull() ?: confirmed.firstOrNull { it.id == directMatch?.id })
                ?.let { return it.id.toString() }

            return byTitleArtist[matchKey(meta.title, meta.artist)].orEmpty()
                .filter { mayBeSameRecording(meta, it) }
                .narrow { sameAlbum(meta, it) }
                .narrow { similarDuration(meta, it) }
                .narrow { meta.path != null && fileName(meta.path) == fileName(it.filePath) }
                .singleOrNull()
                ?.id?.toString()
        }

        private fun sameTags(meta: BackupSongMetadata, song: SongSummary): Boolean =
            normalize(meta.title) == normalize(song.title) && normalize(meta.artist) == normalize(song.artistName)

        private fun sharesFile(song: SongSummary): Boolean =
            isCueSongId(song.id) || byPath[song.filePath].orEmpty().size > 1

        private fun samePath(meta: BackupSongMetadata, song: SongSummary): Boolean =
            !meta.path.isNullOrEmpty() && meta.path == song.filePath

        private fun sameAlbum(meta: BackupSongMetadata, song: SongSummary): Boolean =
            normalize(meta.album) == normalize(song.albumName)

        private fun similarDuration(meta: BackupSongMetadata, song: SongSummary): Boolean =
            abs(song.duration - meta.duration) <= DURATION_TOLERANCE_MS

        /** False when everything the backup knows besides title and artist says otherwise. */
        private fun mayBeSameRecording(meta: BackupSongMetadata, song: SongSummary): Boolean {
            val albumKnown = meta.album.isNotBlank()
            val durationKnown = meta.duration > 0L && song.duration > 0L
            return (!albumKnown && !durationKnown) ||
                (albumKnown && sameAlbum(meta, song)) ||
                (durationKnown && similarDuration(meta, song))
        }

        /** Only the songs [matches] accepts, or all of them when it accepts none. */
        private inline fun List<SongSummary>.narrow(matches: (SongSummary) -> Boolean): List<SongSummary> =
            if (size < 2) this else filter(matches).ifEmpty { this }
    }

    /**
     * Finds this library's songs for the ids one backup uses, where [songs] describes those it
     * knows. Some ids come without a description: songs missing from the library the backup was
     * made in, or most songs in backups from before the shared table. Such an id only means
     * something here when the described songs have the same ids in this library as in the backup.
     * Without any described song to go by, the ids are trusted.
     */
    class Matcher internal constructor(
        private val library: Library,
        private val songs: Map<String, BackupSongMetadata>
    ) {
        /**
         * Whether this library and the backup share their ids. Null while the library has none of
         * the described songs and nothing else under their ids: a later scan can still tell.
         */
        private val sharesIds: Boolean? by lazy(LazyThreadSafetyMode.NONE) {
            if (songs.isEmpty()) return@lazy true
            var same = 0
            var different = 0
            songs.forEach { (backupSongId, song) ->
                val match = library.resolve(backupSongId, song)
                if (match == backupSongId) {
                    same++
                } else if (match != null || backupSongId in library) {
                    different++
                }
            }
            if (same + different == 0) null else same >= different
        }

        /** False before the first scan, when nothing can be told about any song. */
        val hasLibrary: Boolean get() = !library.isEmpty

        /**
         * This library's id for [backupSongId], or null when no song matches it (yet). An id that
         * was only trusted can name a song that isn't in the library.
         */
        fun match(backupSongId: String): String? {
            if (!isMediaStoreSongId(backupSongId)) return backupSongId
            val song = songs[backupSongId]
            return if (song != null) {
                library.resolve(backupSongId, song)
            } else {
                backupSongId.takeIf { sharesIds == true }
            }
        }

        /** Like [match], but only for songs that are in the library. */
        fun matchInLibrary(backupSongId: String): String? = match(backupSongId)?.takeIf { it in library }

        /** Whether a later scan can bring the song of an id that didn't match. */
        fun canMatchLater(backupSongId: String): Boolean = backupSongId in songs || sharesIds != false

        /**
         * The part of [songs] needed to match again what doesn't match now. Songs that have matched
         * stay in it as long as ids without a description can wait: they tell what those ids mean.
         */
        fun songsForLater(): Map<String, BackupSongMetadata> =
            if (sharesIds == false) {
                songs.filter { (backupSongId, song) -> library.resolve(backupSongId, song) == null }
            } else {
                songs
            }
    }

    private companion object {
        const val DURATION_TOLERANCE_MS = 2000L
        const val SQLITE_CHUNK_SIZE = 500
        fun normalize(text: String): String = text.trim().lowercase()
        fun matchKey(title: String, artist: String) = "${normalize(title)}|${normalize(artist)}"
        fun fileName(path: String) = path.substringAfterLast('/')
    }
}
