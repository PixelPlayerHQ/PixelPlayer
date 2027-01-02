package com.pixel.player.data.repository

import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.module.BackupSongResolver
import com.pixel.player.data.database.AudioBookmarkDao
import com.pixel.player.data.database.AudioBookmarkEntity
import com.pixel.player.data.database.backupSongIdOf
import com.pixel.player.data.database.restoredSongId
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.youtube.YouTubeIds
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AudioBookmarkRepositoryImpl @Inject constructor(
    private val audioBookmarkDao: AudioBookmarkDao,
    private val songResolver: BackupSongResolver
) : AudioBookmarkRepository {
    override fun getAllBookmarksFlow(): Flow<List<AudioBookmarkEntity>> =
        audioBookmarkDao.getAllBookmarksFlow()

    override suspend fun getBookmarksForSong(songId: String): List<AudioBookmarkEntity> =
        audioBookmarkDao.getBookmarksForSong(songId)

    override suspend fun insertBookmark(bookmark: AudioBookmarkEntity) =
        audioBookmarkDao.insertBookmark(bookmark)

    override suspend fun deleteBookmark(id: Long) =
        audioBookmarkDao.deleteBookmark(id)

    override suspend fun deleteBookmarks(ids: Collection<Long>) {
        // Chunked to stay under SQLite's bound-variable limit on older devices.
        ids.distinct().chunked(500).forEach { audioBookmarkDao.deleteBookmarks(it) }
    }

    override suspend fun getBookmarkById(id: Long): AudioBookmarkEntity? =
        audioBookmarkDao.getBookmarkById(id)

    /**
     * Song ids are MediaStore ids, so a bookmark loses its song when the file is re-indexed
     * under a new id. A restored bookmark whose song wasn't found is kept under a
     * [restoredSongId], which names no song. Points each such bookmark at its song: the
     * one holding its id (a restored bookmark's backup id) if that song has the stored title and
     * artist, or else the only library song that has them. Bookmarks without a confident match
     * are left alone, and so are those of songs that are only hidden, for example because their SD
     * card is out: such a song comes back under its id.
     */
    override suspend fun relinkOrphanedBookmarks() {
        // Stations and files opened from other apps never were library songs, and one of YouTube
        // Music doesn't have to be: its id always names the same song.
        val bookmarks = audioBookmarkDao.getAllBookmarksOnce()
            .filter { SongSource.canBeStoredInPlaylist(it.songId) && !YouTubeIds.isSongId(it.songId) }
        if (bookmarks.isEmpty()) return
        val presentIds = songResolver.songsFor(bookmarks.map { it.songId }).keys
        val missing = bookmarks.filter { it.songId !in presentIds && it.songTitle.isNotBlank() }
        if (missing.isEmpty()) return
        val hiddenIds = audioBookmarkDao.getHiddenSongIds().toSet()
        val orphans = missing.filter { it.songId !in hiddenIds }
        if (orphans.isEmpty()) return

        val library = songResolver.library()
        val relinked = orphans.groupBy { it.songId }.flatMap { (songId, group) ->
            val sample = group.first()
            val backupSongId = backupSongIdOf(songId) ?: songId
            val newId = matchSong(library, backupSongId, sample.songTitle, sample.artistName)
                ?: return@flatMap emptyList()
            group.map { it.copy(songId = newId) }
        }
        if (relinked.isEmpty()) return

        // The stored artwork uri belonged to the old id; take the matched song's.
        val songs = songResolver.songsFor(relinked.map { it.songId })
        audioBookmarkDao.insertAll(
            relinked.map { bookmark ->
                songs[bookmark.songId]?.let { bookmark.copy(albumArtUri = it.albumArtUriString) } ?: bookmark
            }
        )
    }

    /**
     * The id of the library song titled [songTitle] by [artistName], or null without a confident
     * match. Bookmarks store the display artist at the time they were saved: the original credit
     * plus title-only guests now, or the parsed artists joined with ", " in earlier releases,
     * while the library's artist column keeps the tag as written ("A feat. B"). So when the title
     * and artist match nothing, the songs with that title are checked against both forms.
     */
    private suspend fun matchSong(
        library: BackupSongResolver.Library,
        songId: String,
        songTitle: String,
        artistName: String
    ): String? {
        val meta = BackupSongMetadata(songTitle, artistName, album = "", duration = 0L)
        library.resolve(songId, meta)?.let { return it }
        val titled = library.songIdsTitled(songTitle)
        if (titled.isEmpty()) return null
        return songResolver.songsFor(titled).values
            .filter { song ->
                songResolver.sameTag(song.displayArtist, artistName) ||
                    songResolver.sameTag(
                        song.artists.sortedByDescending { it.isPrimary }.joinToString(", ") { it.name },
                        artistName
                    )
            }
            .singleOrNull()
            ?.id
    }
}
