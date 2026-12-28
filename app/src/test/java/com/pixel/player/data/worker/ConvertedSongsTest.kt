package com.pixel.player.data.worker

import com.pixel.player.data.database.LocalSongFile
import com.pixel.player.data.database.LocalSongTags
import com.pixel.player.data.database.RemovedSongEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Files that are converted to another format while the library is scanned before, between and after. */
class ConvertedSongsTest {

    private val phone = Phone()

    @Test
    fun `a song follows its file to another extension`() {
        val flac = phone.addFile("Album/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        val opus = phone.addFile("Album/Song.opus")

        assertEquals(mapOf(flac to opus), phone.scan())
        assertTrue(phone.scan().isEmpty())
    }

    @Test
    fun `the old file can be gone some scans before the new one is found`() {
        val flac = phone.addFile("Album/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        assertTrue(phone.scan().isEmpty())
        assertTrue(phone.scan().isEmpty())

        val opus = phone.addFile("Album/Song.opus", title = "Retagged")
        assertEquals(mapOf(flac to opus), phone.scan())
    }

    @Test
    fun `a conversion that finishes during a scan is noticed by the next one`() {
        val flac = phone.addFile("Album/Song.flac")
        phone.scan()

        var opus = 0L
        val duringConversion = phone.scan(afterComparing = {
            opus = phone.addFile("Album/Song.opus", title = "Retagged")
            phone.deleteFile("Album/Song.flac")
        })

        assertTrue(duringConversion.isEmpty())
        assertEquals(mapOf(flac to opus), phone.scan())
    }

    @Test
    fun `both files stay songs of their own until the old one is deleted`() {
        val flac = phone.addFile("Album/Song.flac")
        phone.scan()
        val opus = phone.addFile("Album/Song.opus", title = "Retagged")

        repeat(3) { assertTrue(phone.scan().isEmpty()) }
        assertEquals(setOf(flac, opus), phone.libraryIds)

        phone.deleteFile("Album/Song.flac")
        assertEquals(mapOf(flac to opus), phone.scan())
        assertEquals(setOf(opus), phone.libraryIds)
    }

    @Test
    fun `an old file that MediaStore no longer lists but still exists is not merged`() {
        phone.addFile("Album/Song.flac")
        phone.scan()

        phone.hideFromMediaStore("Album/Song.flac")
        phone.addFile("Album/Song.opus")

        assertTrue(phone.scan().isEmpty())
    }

    @Test
    fun `files without tags are matched although the length changed a little`() {
        val flac = phone.addFile("Music/Track 01.flac", title = "Track 01", artist = "<unknown>", album = "Music")
        val other = phone.addFile("Music/Track 02.flac", title = "Track 02", artist = "<unknown>", album = "Music")
        phone.scan()

        phone.deleteFile("Music/Track 01.flac")
        phone.deleteFile("Music/Track 02.flac")
        val opus = phone.addFile(
            "Music/Track 01.opus", title = "Track 01", artist = "<unknown>", album = "Music", duration = 200_007L
        )
        val otherOpus = phone.addFile(
            "Music/Track 02.opus", title = "Track 02", artist = "<unknown>", album = "Music", duration = 200_007L
        )

        assertEquals(mapOf(flac to opus, other to otherOpus), phone.scan())
    }

    @Test
    fun `tags lost in the conversion don't matter`() {
        val flac = phone.addFile("Album/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        val opus = phone.addFile("Album/Song.opus", title = "Song", artist = "<unknown>", album = "Album", track = 0)

        assertEquals(mapOf(flac to opus), phone.scan())
    }

    @Test
    fun `another track number, album or slightly different length is still the same song`() {
        val track = phone.addFile("Album/Track.flac", track = 1_001)
        val album = phone.addFile("Album/Album.flac", album = "Album")
        val length = phone.addFile("Album/Length.flac", duration = 200_000L)
        phone.scan()

        listOf("Track", "Album", "Length").forEach { phone.deleteFile("Album/$it.flac") }
        val newTrack = phone.addFile("Album/Track.opus", track = 7)
        val newAlbum = phone.addFile("Album/Album.opus", album = "Album (Remastered)")
        val newLength = phone.addFile("Album/Length.opus", duration = 202_000L)

        assertEquals(mapOf(track to newTrack, album to newAlbum, length to newLength), phone.scan())
    }

    @Test
    fun `another recording under the same name is not the converted song`() {
        phone.addFile("Album/Song.flac", duration = 200_000L)
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        phone.addFile("Album/Song.opus", duration = 202_001L)

        assertTrue(phone.scan().isEmpty())
    }

    @Test
    fun `the same track on two albums follows the file in its own folder`() {
        // Tags and length are the same everywhere, so only the folder tells them apart.
        val first = phone.addFile("Album/Song.flac")
        val second = phone.addFile("Best of/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        phone.deleteFile("Best of/Song.flac")
        val secondOpus = phone.addFile("Best of/Song.opus")
        val firstOpus = phone.addFile("Album/Song.opus")

        assertEquals(mapOf(first to firstOpus, second to secondOpus), phone.scan())
    }

    @Test
    fun `converting one of two albums with the same track leaves the other alone`() {
        val first = phone.addFile("Album/Song.flac")
        val second = phone.addFile("Best of/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        val firstOpus = phone.addFile("Album/Song.opus")

        assertEquals(mapOf(first to firstOpus), phone.scan())
        assertEquals(setOf(second, firstOpus), phone.libraryIds)
    }

    @Test
    fun `a name shared by several new files is not guessed at`() {
        phone.addFile("Album/Song.flac")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        phone.addFile("Album/Song.opus", title = "Retagged")
        phone.addFile("Album/Song.mp3", title = "Retagged too")

        assertTrue(phone.scan().isEmpty())
    }

    @Test
    fun `length or tags can single out one of several files with the name`() {
        val byLength = phone.addFile("Album/Length.flac")
        val byTags = phone.addFile("Album/Tags.flac", title = "Tags")
        phone.scan()

        phone.deleteFile("Album/Length.flac")
        phone.deleteFile("Album/Tags.flac")
        val sameLength = phone.addFile("Album/Length.opus", title = "Retagged")
        phone.addFile("Album/Length.mp3", title = "Live", duration = 260_000L)
        val sameTags = phone.addFile("Album/Tags.opus", title = "Tags")
        phone.addFile("Album/Tags.mp3", title = "Something else")

        assertEquals(mapOf(byLength to sameLength, byTags to sameTags), phone.scan())
    }

    @Test
    fun `two deleted files with the name don't both turn into the new one`() {
        phone.addFile("Album/Song.flac")
        phone.addFile("Album/Song.mp3")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        phone.deleteFile("Album/Song.mp3")
        phone.addFile("Album/Song.opus")

        assertTrue(phone.scan().isEmpty())
    }

    @Test
    fun `a converted file is not also given to a deleted song that has its tags`() {
        val converted = phone.addFile("Album/Song.flac", title = "Old title")
        phone.addFile("Downloads/Copy.mp3", title = "New title")
        phone.scan()

        phone.deleteFile("Album/Song.flac")
        phone.deleteFile("Downloads/Copy.mp3")
        val opus = phone.addFile("Album/Song.opus", title = "New title")

        assertEquals(mapOf(converted to opus), phone.scan())
    }

    @Test
    fun `another song renamed to the path of a deleted one doesn't get its data`() {
        phone.addFile("Album/Song.mp3", title = "Song")
        val other = phone.addFile("Album/Other.mp3", title = "Other")
        phone.scan()

        phone.deleteFile("Album/Song.mp3")
        phone.renameFile("Album/Other.mp3", "Album/Song.mp3")

        assertTrue(phone.scan().isEmpty())
        assertEquals(setOf(other), phone.libraryIds)
    }

    @Test
    fun `only the last extension is left out of the comparison`() {
        phone.addFile("Vol. 1/01. Song.flac", title = "Song")
        phone.scan()

        phone.deleteFile("Vol. 1/01. Song.flac")
        phone.addFile("Vol. 1/01. Other.opus", title = "Other")
        phone.addFile("Vol. 2/01. Song.opus", title = "Another")

        assertTrue(phone.scan().isEmpty())
    }

    /** Files, what MediaStore lists of them, and the songs that scans made of them. */
    private class Phone {
        private val files = LinkedHashMap<String, LocalSongTags>()
        private val unlisted = HashSet<String>()
        private val library = LinkedHashMap<Long, LocalSongTags>()
        private val removed = LinkedHashMap<Long, RemovedSongEntity>()
        private var lastId = 0L

        val libraryIds: Set<Long> get() = library.keys.toSet()

        fun addFile(
            name: String,
            title: String = "Song",
            artist: String = "Artist",
            album: String = "Album",
            track: Int = 1,
            duration: Long = 200_000L
        ): Long {
            val id = ++lastId
            val path = pathOf(name)
            files[path] = LocalSongTags(id, title, artist, album, track, duration, path)
            return id
        }

        fun deleteFile(name: String) {
            checkNotNull(files.remove(pathOf(name)))
        }

        fun renameFile(from: String, to: String) {
            files[pathOf(to)] = checkNotNull(files.remove(pathOf(from))).copy(filePath = pathOf(to))
        }

        fun hideFromMediaStore(name: String) {
            unlisted += pathOf(name)
        }

        /** Compares, reads and relinks in the order [SyncWorker] does. Returns the new ids by old id. */
        fun scan(afterComparing: () -> Unit = {}): Map<Long, Long> {
            val listed = listedFiles().associate { it.id to MediaStoreFile(it.id, it.filePath, it.id, it.duration) }
            val changes = findLocalSongChanges(
                library = library.values.map { LocalSongFile(it.id, it.filePath, it.id, it.duration) },
                removed = removed.values.toList(),
                visibleIds = listed.keys,
                files = listed,
                isGone = { it !in files }
            )
            assertTrue(changes.newIds.isEmpty() && changes.reusedIds.isEmpty())
            changes.hiddenIds.forEach { remove(it, deletedAt = null) }
            changes.deletedIds.forEach { remove(it, deletedAt = 1L) }

            afterComparing()
            listedFiles().forEach { song ->
                library[song.id] = song
                removed.remove(song.id)
            }

            val newIds = matchDeletedSongs(removed.values.filter { it.deletedAt != null }, library.values.toList())
            removed.keys.removeAll(newIds.keys)
            return newIds
        }

        private fun listedFiles() = files.values.filter { it.filePath !in unlisted }

        private fun remove(id: Long, deletedAt: Long?) {
            val song = library.remove(id)
            removed[id] = if (song == null) {
                removed.getValue(id).copy(deletedAt = deletedAt)
            } else {
                RemovedSongEntity(
                    songId = id, title = song.title, artistName = song.artistName, albumName = song.albumName,
                    trackNumber = song.trackNumber, duration = song.duration, filePath = song.filePath,
                    mediaStoreDateAdded = id, deletedAt = deletedAt
                )
            }
        }

        private fun pathOf(name: String) = "/storage/emulated/0/Music/$name"
    }
}
