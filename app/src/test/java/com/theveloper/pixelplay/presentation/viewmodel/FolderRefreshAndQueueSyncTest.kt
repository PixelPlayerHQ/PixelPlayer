package com.theveloper.pixelplay.presentation.viewmodel

import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Song
import kotlinx.collections.immutable.persistentListOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class FolderRefreshAndQueueSyncTest {

    private fun testSong(
        id: String,
        title: String,
        path: String = "/storage/emulated/0/Music/Rock/$title.mp3",
        contentUri: String = "content://media/external/audio/media/$id"
    ): Song {
        return Song(
            id = id,
            title = title,
            artist = "Artist",
            artistId = 1L,
            album = "Album",
            albumId = 1L,
            path = path,
            contentUriString = contentUri,
            albumArtUriString = null,
            duration = 180_000L,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100
        )
    }

    @Test
    fun `resolveUpdatedCurrentFolder picks up added and removed songs while preserving hydrated URI`() {
        val holder = FolderNavigationStateHolder()
        val folderPath = "/storage/emulated/0/Music/Rock"

        val existingHydratedA = testSong(id = "1", title = "Alpha", contentUri = "content://hydrated/1")
        val existingRemovedB = testSong(id = "2", title = "Beta", contentUri = "content://hydrated/2")
        val existingFolder = MusicFolder(
            path = folderPath,
            name = "Rock",
            songs = persistentListOf(existingHydratedA, existingRemovedB)
        )

        val updatedUnhydratedA = testSong(id = "1", title = "Alpha", contentUri = "")
        val updatedAddedC = testSong(id = "3", title = "Gamma", contentUri = "")
        val updatedFolders = listOf(
            MusicFolder(
                path = folderPath,
                name = "Rock",
                songs = persistentListOf(updatedUnhydratedA, updatedAddedC)
            )
        )

        val resolved = holder.resolveUpdatedCurrentFolder(
            currentFolderPath = folderPath,
            existingCurrentFolder = existingFolder,
            updatedFolders = updatedFolders
        )

        assertNotNull(resolved)
        assertEquals(listOf("1", "3"), resolved!!.songs.map { it.id })
        assertEquals("content://hydrated/1", resolved.songs[0].contentUriString)
        assertEquals("", resolved.songs[1].contentUriString)
    }

    @Test
    fun `resolveUpdatedCurrentFolder returns empty folder when all songs are removed`() {
        val holder = FolderNavigationStateHolder()
        val folderPath = "/storage/emulated/0/Music/Rock"
        val existingFolder = MusicFolder(
            path = folderPath,
            name = "Rock",
            songs = persistentListOf(testSong(id = "1", title = "Alpha"))
        )

        val resolved = holder.resolveUpdatedCurrentFolder(
            currentFolderPath = folderPath,
            existingCurrentFolder = existingFolder,
            updatedFolders = emptyList()
        )

        assertNotNull(resolved)
        assertEquals(folderPath, resolved!!.path)
        assertTrue(resolved.songs.isEmpty())
        assertTrue(resolved.subFolders.isEmpty())
    }

    @Test
    fun `doesQueueMatchFolder matches explicit context and fallback folder paths`() {
        val folderPath = "/storage/emulated/0/Music/Rock"
        val directSong = testSong(id = "1", title = "A", path = "$folderPath/A.mp3")
        val nestedSong = testSong(id = "2", title = "B", path = "$folderPath/Live/B.mp3")

        val context = ActiveFolderQueueContext(
            folderPath = "$folderPath/",
            includeSubfolders = false,
            queueName = "Rock"
        )

        assertTrue(
            doesQueueMatchFolder(
                activeContext = context,
                currentPlaybackQueue = listOf(directSong),
                currentQueueSourceName = "Rock",
                folderPath = folderPath,
                queueName = "Rock",
                includeSubfolders = false
            )
        )
        assertFalse(
            doesQueueMatchFolder(
                activeContext = context,
                currentPlaybackQueue = listOf(directSong),
                currentQueueSourceName = "Rock",
                folderPath = folderPath,
                queueName = "Rock",
                includeSubfolders = true
            )
        )
        assertTrue(
            doesQueueMatchFolder(
                activeContext = null,
                currentPlaybackQueue = listOf(directSong, nestedSong),
                currentQueueSourceName = "Rock",
                folderPath = folderPath,
                queueName = "Rock",
                includeSubfolders = true
            )
        )
        assertFalse(
            doesQueueMatchFolder(
                activeContext = null,
                currentPlaybackQueue = listOf(directSong, nestedSong),
                currentQueueSourceName = "Rock",
                folderPath = folderPath,
                queueName = "Rock",
                includeSubfolders = false
            )
        )
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue returns null when folder songs are unchanged`() {
        val songA = testSong(id = "1", title = "Alpha")
        val songB = testSong(id = "2", title = "Beta")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songA, songB),
            originalQueueOrder = listOf(songA, songB),
            currentSongId = "1",
            updatedFolderSongs = listOf(songA, songB),
            isShuffleEnabled = false
        )

        assertNull(plan)
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue inserts newly added songs and tracks shifted current index`() {
        val songA0 = testSong(id = "0", title = "Aardvark")
        val songA = testSong(id = "1", title = "Alpha")
        val songB = testSong(id = "2", title = "Beta")
        val songC = testSong(id = "3", title = "Gamma")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songA, songB),
            originalQueueOrder = listOf(songA, songB),
            currentSongId = "1",
            updatedFolderSongs = listOf(songA0, songA, songB, songC),
            isShuffleEnabled = false
        )

        assertNotNull(plan)
        assertFalse(plan!!.currentSongRemoved)
        assertEquals(listOf("0", "1", "2", "3"), plan.updatedPlaybackQueue.map { it.id })
        assertEquals(1, plan.targetCurrentIndex)
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue removes deleted non-current song without interrupting current`() {
        val songA = testSong(id = "1", title = "Alpha")
        val songB = testSong(id = "2", title = "Beta")
        val songC = testSong(id = "3", title = "Gamma")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songA, songB, songC),
            originalQueueOrder = listOf(songA, songB, songC),
            currentSongId = "3",
            updatedFolderSongs = listOf(songA, songC),
            isShuffleEnabled = false
        )

        assertNotNull(plan)
        assertFalse(plan!!.currentSongRemoved)
        assertEquals(listOf("1", "3"), plan.updatedPlaybackQueue.map { it.id })
        assertEquals(1, plan.targetCurrentIndex)
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue advances to next surviving song when current song is deleted`() {
        val songA = testSong(id = "1", title = "Alpha")
        val songB = testSong(id = "2", title = "Beta")
        val songC = testSong(id = "3", title = "Gamma")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songA, songB, songC),
            originalQueueOrder = listOf(songA, songB, songC),
            currentSongId = "2",
            updatedFolderSongs = listOf(songA, songC),
            isShuffleEnabled = false
        )

        assertNotNull(plan)
        assertTrue(plan!!.currentSongRemoved)
        assertEquals(listOf("1", "3"), plan.updatedPlaybackQueue.map { it.id })
        assertEquals(1, plan.targetCurrentIndex)
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue empties queue when all folder songs are removed`() {
        val songA = testSong(id = "1", title = "Alpha")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songA),
            originalQueueOrder = listOf(songA),
            currentSongId = "1",
            updatedFolderSongs = emptyList(),
            isShuffleEnabled = false
        )

        assertNotNull(plan)
        assertTrue(plan!!.currentSongRemoved)
        assertTrue(plan.updatedPlaybackQueue.isEmpty())
        assertEquals(-1, plan.targetCurrentIndex)
    }

    @Test
    fun `computeUpdatedFolderPlaybackQueue preserves shuffled order and appends new songs`() {
        val songA = testSong(id = "1", title = "Alpha")
        val songB = testSong(id = "2", title = "Beta")
        val songC = testSong(id = "3", title = "Gamma")
        val songD = testSong(id = "4", title = "Delta")

        val plan = computeUpdatedFolderPlaybackQueue(
            currentPlaybackQueue = listOf(songC, songA, songB),
            originalQueueOrder = listOf(songA, songB, songC),
            currentSongId = "1",
            updatedFolderSongs = listOf(songA, songC, songD),
            isShuffleEnabled = true
        )

        assertNotNull(plan)
        assertFalse(plan!!.currentSongRemoved)
        assertEquals(listOf("3", "1", "4"), plan.updatedPlaybackQueue.map { it.id })
        assertEquals(listOf("1", "3", "4"), plan.updatedOriginalQueueOrder.map { it.id })
        assertEquals(1, plan.targetCurrentIndex)
    }
}
