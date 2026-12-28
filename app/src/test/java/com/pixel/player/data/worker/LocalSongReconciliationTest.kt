package com.pixel.player.data.worker

import com.pixel.player.data.cue.cueTrackId
import com.pixel.player.data.database.LocalCueTrack
import com.pixel.player.data.database.LocalSongFile
import com.pixel.player.data.database.LocalSongTags
import com.pixel.player.data.database.RemovedSongEntity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class LocalSongReconciliationTest {

    private val internalPath = "/storage/emulated/0/Music/a.mp3"
    private val cardPath = "/storage/ABCD-1234/Music/a.mp3"

    private fun stored(id: Long, path: String = internalPath, dateAdded: Long = 100L, duration: Long = 200_000L) =
        LocalSongFile(id, path, dateAdded, duration)

    private fun file(id: Long, path: String? = internalPath, dateAdded: Long = 100L, duration: Long = 200_000L) =
        MediaStoreFile(id, path, dateAdded, duration)

    private fun removed(
        id: Long,
        path: String = internalPath,
        dateAdded: Long = 100L,
        deletedAt: Long? = null,
        title: String = "Song",
        artist: String = "Artist",
        album: String = "Album",
        track: Int = 1,
        duration: Long = 200_000L
    ) = RemovedSongEntity(
        songId = id, title = title, artistName = artist, albumName = album, trackNumber = track,
        duration = duration, filePath = path, mediaStoreDateAdded = dateAdded, deletedAt = deletedAt
    )

    private fun tags(
        id: Long,
        title: String = "Song",
        artist: String = "Artist",
        album: String = "Album",
        track: Int = 1,
        duration: Long = 200_000L,
        path: String = "/storage/ABCD-1234/Music/a.mp3"
    ) = LocalSongTags(id, title, artist, album, track, duration, path)

    private fun changes(
        library: List<LocalSongFile> = emptyList(),
        removed: List<RemovedSongEntity> = emptyList(),
        files: List<MediaStoreFile> = emptyList(),
        visibleIds: Set<Long> = files.mapTo(HashSet()) { it.id },
        cardMounted: Boolean = true,
        unlistedPaths: Set<String> = emptySet()
    ) = findLocalSongChanges(library, removed, visibleIds, files.associateBy { it.id }) { path ->
        path !in unlistedPaths && (cardMounted || !path.startsWith("/storage/ABCD-1234"))
    }

    @Test
    fun `a file that exists although MediaStore no longer lists it is hidden, not deleted`() {
        // As after a .nomedia file was put into its folder.
        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L)),
            changes(library = listOf(stored(1L)), unlistedPaths = setOf(internalPath))
        )
        assertTrue(changes(removed = listOf(removed(1L)), unlistedPaths = setOf(internalPath)).isEmpty)
    }

    @Test
    fun `another recording added in the same second is not the song that had its id`() {
        val other = file(1L, path = "/storage/emulated/0/Music/other.mp3", duration = 260_000L)

        assertEquals(
            LocalSongChanges(reusedIds = setOf(1L)),
            changes(removed = listOf(removed(1L, cardPath)), files = listOf(other), cardMounted = false)
        )
    }

    @Test
    fun `a song whose file folder rules or the minimum duration leave out is hidden`() {
        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L)),
            changes(library = listOf(stored(1L)), files = listOf(file(1L)), visibleIds = emptySet())
        )
    }

    @Test
    fun `songs on a removed card are hidden while missing files elsewhere are deleted`() {
        val library = listOf(stored(1L, cardPath), stored(2L))

        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L), deletedIds = setOf(2L)),
            changes(library = library, cardMounted = false)
        )
        assertEquals(LocalSongChanges(deletedIds = setOf(1L, 2L)), changes(library = library))
    }

    @Test
    fun `a renamed file keeps its song, and so does one whose row can't be read`() {
        val renamed = file(1L, path = "/storage/emulated/0/Music/renamed.mp3")
        val unreadable = file(1L, path = null, dateAdded = 0L)

        assertTrue(changes(library = listOf(stored(1L)), files = listOf(renamed)).isEmpty)
        assertTrue(changes(library = listOf(stored(1L)), files = listOf(unreadable)).isEmpty)
    }

    @Test
    fun `files that got other ids keep their songs although the ids overlap`() {
        val a = "/storage/emulated/0/Music/a.mp3"
        val b = "/storage/emulated/0/Music/b.mp3"

        // With the date they had before, each could also be the other one renamed.
        for (dateAdded in listOf(100L, 900L)) {
            val result = changes(
                library = listOf(stored(1L, a), stored(2L, b)),
                files = listOf(file(2L, a, dateAdded), file(1L, b, dateAdded))
            )

            assertEquals(mapOf(1L to 2L, 2L to 1L), result.newIds)
            assertEquals(setOf(1L, 2L), result.hiddenIds)
            assertTrue(result.deletedIds.isEmpty() && result.reusedIds.isEmpty())
        }
    }

    @Test
    fun `a song whose id went to another file gives the id up`() {
        val other = file(1L, path = "/storage/emulated/0/Music/other.mp3", dateAdded = 900L)

        assertEquals(
            LocalSongChanges(deletedIds = setOf(1L), reusedIds = setOf(1L)),
            changes(library = listOf(stored(1L)), files = listOf(other))
        )
    }

    @Test
    fun `another recording under the old path is not the same song`() {
        val replacement = file(5L, dateAdded = 900L, duration = 260_000L)

        assertEquals(
            LocalSongChanges(deletedIds = setOf(1L)),
            changes(library = listOf(stored(1L)), files = listOf(replacement))
        )
    }

    @Test
    fun `a path taken over by a renamed song is not matched by the song that had it`() {
        val library = listOf(stored(1L), stored(2L, path = "/storage/emulated/0/Music/b.mp3", dateAdded = 200L))
        // a.mp3 was deleted, then b.mp3 was renamed to a.mp3 and kept its row.
        val files = listOf(file(2L, dateAdded = 200L))

        assertEquals(LocalSongChanges(deletedIds = setOf(1L)), changes(library = library, files = files))
    }

    @Test
    fun `a hidden song counts as deleted once its card is back without the file`() {
        val hidden = listOf(removed(1L, cardPath))

        assertTrue(changes(removed = hidden, cardMounted = false).isEmpty)
        assertEquals(LocalSongChanges(deletedIds = setOf(1L)), changes(removed = hidden))
    }

    @Test
    fun `a deleted song whose file is back is no longer deleted`() {
        assertEquals(
            LocalSongChanges(foundIds = setOf(1L)),
            changes(removed = listOf(removed(1L, deletedAt = 5L)), files = listOf(file(1L)))
        )
        // Still gone: nothing changes, so the time it was noticed stays.
        assertTrue(changes(removed = listOf(removed(1L, deletedAt = 5L))).isEmpty)
    }

    @Test
    fun `a deleted song is matched to the only song with its tags and length`() {
        assertEquals(
            mapOf(1L to 9L),
            matchDeletedSongs(
                deleted = listOf(removed(1L, deletedAt = 5L)),
                library = listOf(
                    tags(9L, title = "song ", artist = "ARTIST", duration = 201_500L),
                    tags(10L, album = "Live"),
                    tags(11L, duration = 240_000L),
                    tags(12L, track = 7)
                )
            )
        )
    }

    @Test
    fun `a match that is not the only one possible is not made`() {
        val first = removed(1L, deletedAt = 5L)
        val second = removed(2L, deletedAt = 5L, duration = 201_000L)

        assertTrue(matchDeletedSongs(listOf(first), listOf(tags(9L), tags(10L))).isEmpty())
        assertTrue(matchDeletedSongs(listOf(first, second), listOf(tags(9L))).isEmpty())
    }

    @Test
    fun `an untagged song is only matched by its file name and exact length`() {
        val deleted = listOf(removed(1L, title = "Track 01", artist = "<unknown>", album = "Music", deletedAt = 5L))
        fun candidate(id: Long, name: String, duration: Long) = tags(
            id, title = "Track 01", artist = "<unknown>", album = "Music", duration = duration,
            path = "/storage/ABCD-1234/Music/$name"
        )

        assertTrue(matchDeletedSongs(deleted, listOf(candidate(8L, "a.mp3", 201_000L))).isEmpty())
        assertTrue(matchDeletedSongs(deleted, listOf(candidate(9L, "b.mp3", 200_000L))).isEmpty())
        assertEquals(mapOf(1L to 10L), matchDeletedSongs(deleted, listOf(candidate(10L, "a.mp3", 200_000L))))
    }

    private val image = "/storage/emulated/0/Music/Album/album.flac"

    private fun cueTrack(id: Long, startMs: Long, path: String = image, imageId: Long = 77L) = LocalCueTrack(
        id, path, "content://media/external/audio/media/$imageId", startMs, startMs + 1_000L
    )

    private fun removedCueTrack(id: Long, startMs: Long, imageId: Long = 77L) = removed(id, path = image)
        .copy(hiddenAt = 5L, cueStartMs = startMs, cueEndMs = startMs + 1_000L, cueImageId = imageId)

    private fun scannedCueTrack(id: Long, startMs: Long, path: String = image) = RawSongData(
        id = id, albumId = 1L, artistId = 1L, filePath = path, parentDir = path.substringBeforeLast('/'),
        mimeType = null, title = "Track", artist = "Artist", album = "Album", albumArtist = null,
        duration = 1_000L, trackNumber = 1, discNumber = null, year = 0, dateAdded = 1L, dateModified = 1L,
        genre = null, cueStartMs = startMs, cueEndMs = startMs + 1_000L, cueImageId = 77L
    )

    @Test
    fun `the tracks of a renamed sheet get their new ids, those out of the library too`() {
        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L), newIds = mapOf(1L to 11L, 2L to 12L)),
            findCueTrackChanges(
                library = listOf(cueTrack(1L, 0L)),
                removed = listOf(removedCueTrack(2L, 1_000L)),
                scanned = listOf(scannedCueTrack(11L, 0L), scannedCueTrack(12L, 1_000L))
            )
        )
    }

    @Test
    fun `tracks follow their music when a sheet is numbered anew`() {
        // A track was put in front: the ids 1 and 2 now stand for other parts of the image.
        val changes = findCueTrackChanges(
            library = listOf(cueTrack(1L, 1_000L), cueTrack(2L, 2_000L)),
            removed = emptyList(),
            scanned = listOf(scannedCueTrack(1L, 0L), scannedCueTrack(2L, 1_000L), scannedCueTrack(3L, 2_000L))
        )

        assertEquals(LocalSongChanges(hiddenIds = setOf(1L, 2L), newIds = mapOf(1L to 2L, 2L to 3L)), changes)
    }

    @Test
    fun `a track that is gone does not pass its data to the one that takes its id`() {
        val changes = findCueTrackChanges(
            library = listOf(cueTrack(1L, 0L), cueTrack(2L, 1_000L)),
            removed = emptyList(),
            scanned = listOf(scannedCueTrack(1L, 1_000L))
        )

        assertEquals(
            LocalSongChanges(
                hiddenIds = setOf(2L), deletedIds = setOf(1L), newIds = mapOf(2L to 1L), reusedIds = setOf(1L)
            ),
            changes
        )
    }

    @Test
    fun `a CUE track with corrected times keeps its id`() {
        val changes = findCueTrackChanges(listOf(cueTrack(1L, 0L)), emptyList(), listOf(scannedCueTrack(1L, 500L)))

        assertTrue(changes.isEmpty)
    }

    @Test
    fun `CUE tracks that can't be told apart are not matched`() {
        val library = listOf(cueTrack(1L, 0L), cueTrack(2L, 0L))

        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L, 2L)),
            findCueTrackChanges(library, emptyList(), listOf(scannedCueTrack(11L, 0L)))
        )
        assertEquals(
            LocalSongChanges(hiddenIds = setOf(1L)),
            findCueTrackChanges(library.take(1), emptyList(), listOf(scannedCueTrack(11L, 0L), scannedCueTrack(12L, 0L)))
        )
    }

    @Test
    fun `an album that moved with its sheet is known by its image, another image is not`() {
        val newPath = "/storage/emulated/0/Music/New/album.flac"
        val moved = listOf(scannedCueTrack(11L, 0L, newPath), scannedCueTrack(12L, 1_000L, newPath))
        val hidden = listOf(removedCueTrack(2L, 1_000L))

        assertEquals(
            mapOf(1L to 11L, 2L to 12L),
            findCueTrackChanges(listOf(cueTrack(1L, 0L)), hidden, moved).newIds
        )
        assertTrue(findCueTrackChanges(listOf(cueTrack(1L, 0L, imageId = 78L)), emptyList(), moved).newIds.isEmpty())
    }

    @Test
    fun `an album that moved is known although the user hid every track of it`() {
        val moved = listOf(scannedCueTrack(11L, 0L, path = "/storage/emulated/0/Music/New/album.flac"))

        assertEquals(
            LocalSongChanges(newIds = mapOf(1L to 11L)),
            findCueTrackChanges(emptyList(), listOf(removedCueTrack(1L, 0L)), moved)
        )
        assertTrue(findCueTrackChanges(emptyList(), listOf(removedCueTrack(1L, 0L, imageId = 78L)), moved).isEmpty)
    }

    @Test
    fun `a queued CUE track with a new id still plays its album image`() {
        val uri = "content://media/external/audio/media/77"

        assertEquals(uri, withMediaId(uri, cueTrackId("sheet|image|1").toString()))
    }
}
