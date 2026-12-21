package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.content.ComponentCallbacks2
import com.lostf1sh.pixelplayeross.data.model.Album
import com.lostf1sh.pixelplayeross.data.model.MusicFolder
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SortOption
import com.lostf1sh.pixelplayeross.data.model.StorageFilter
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.PersistentMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertSame
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryStateHolderOptimizationTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)

    @Test
    fun `updateSong and removeSong use PersistentList and PersistentMap structural updates`() = runTest {
        val initial = listOf(song("1", "First"), song("2", "Second"), song("3", "Third"))
        val audioFiles = MutableStateFlow(initial)
        every { musicRepository.getAudioFiles() } returns audioFiles
        val holder = holder()
        val owner = ownerScope()
        holder.initialize(owner)
        holder.loadSongsFromRepository()

        val loaded = holder.allSongs.first { it.size == 3 }
        assertTrue(loaded is PersistentList<Song>)
        assertTrue(holder.allSongsById.value is PersistentMap<String, Song>)

        // Missing song is a zero-allocation no-op preserving reference identity.
        val listBeforeNoOp = holder.allSongs.value
        val mapBeforeNoOp = holder.allSongsById.value
        holder.updateSong(song("missing", "Missing"))
        assertSame(listBeforeNoOp, holder.allSongs.value)
        assertSame(mapBeforeNoOp, holder.allSongsById.value)

        // Updating an existing song replaces in-place and preserves order & persistent types.
        val renamed = song("2", "Second (Remastered)")
        holder.updateSong(renamed)
        assertTrue(holder.allSongs.value is PersistentList<Song>)
        assertTrue(holder.allSongsById.value is PersistentMap<String, Song>)
        assertEquals(listOf("First", "Second (Remastered)", "Third"), holder.allSongs.value.map { it.title })
        assertEquals("Second (Remastered)", holder.allSongsById.value["2"]?.title)

        // Removing a missing song is a no-op preserving reference identity.
        val listBeforeRemoveNoOp = holder.allSongs.value
        val mapBeforeRemoveNoOp = holder.allSongsById.value
        holder.removeSong("missing")
        assertSame(listBeforeRemoveNoOp, holder.allSongs.value)
        assertSame(mapBeforeRemoveNoOp, holder.allSongsById.value)

        // Removing an existing song deletes it from both structures.
        holder.removeSong("2")
        assertTrue(holder.allSongs.value is PersistentList<Song>)
        assertTrue(holder.allSongsById.value is PersistentMap<String, Song>)
        assertEquals(listOf("1", "3"), holder.allSongs.value.map { it.id })
        assertNull(holder.allSongsById.value["2"])
        owner.cancel()
    }

    @Test
    fun `category loaders only observe their requested category`() = runTest {
        val foldersFlow = MutableStateFlow(listOf(MusicFolder(path = "/music", name = "Music", songs = persistentListOf())))
        every { musicRepository.getMusicFolders(any()) } returns foldersFlow
        val holder = holder()
        val owner = ownerScope()
        holder.initialize(owner)
        advanceUntilIdle()

        holder.loadFoldersFromRepository()
        val folders = holder.musicFolders.first { it.isNotEmpty() }
        assertEquals(listOf("/music"), folders.map { it.path })

        verify(exactly = 1) { musicRepository.getMusicFolders(any()) }
        verify(exactly = 0) { musicRepository.getAudioFiles() }
        verify(exactly = 0) { musicRepository.getAlbums(any(), any()) }
        verify(exactly = 0) { musicRepository.getArtists(any()) }
        owner.cancel()
    }

    @Test
    fun `trimMemory releases cached collections and restoreAfterTrimIfNeeded reloads only previously observed categories`() = runTest {
        val albumsFlow = MutableStateFlow(
            listOf(Album(id = 1L, title = "Alpha", artist = "Artist", year = 2024, albumArtUriString = null, songCount = 8, dateAdded = 0L))
        )
        every { musicRepository.getAlbums(any(), any()) } returns albumsFlow
        val holder = holder()
        val owner = ownerScope()
        holder.initialize(owner)
        advanceUntilIdle()

        holder.loadAlbumsIfNeeded()
        assertEquals(1, holder.albums.first { it.isNotEmpty() }.size)

        // UI_HIDDEN must not drop loaded library collections.
        @Suppress("DEPRECATION")
        holder.trimMemory(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN)
        assertEquals(1, holder.albums.value.size)

        // Background memory pressure clears cached collections and stops collectors.
        @Suppress("DEPRECATION")
        holder.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        assertTrue(holder.albums.value.isEmpty())
        assertTrue(holder.allSongs.value.isEmpty())
        assertTrue(holder.allSongsById.value.isEmpty())

        // Restoring after trim reloads only albums (the category observed before trim).
        albumsFlow.value = listOf(
            Album(id = 1L, title = "Alpha", artist = "Artist", year = 2024, albumArtUriString = null, songCount = 8, dateAdded = 0L),
            Album(id = 2L, title = "Beta", artist = "Artist", year = 2025, albumArtUriString = null, songCount = 10, dateAdded = 0L)
        )
        holder.restoreAfterTrimIfNeeded()
        val restored = holder.albums.first { it.size == 2 }
        assertEquals(listOf("Alpha", "Beta"), restored.map { it.title })

        verify(exactly = 0) { musicRepository.getAudioFiles() }
        verify(exactly = 0) { musicRepository.getArtists(any()) }
        verify(exactly = 0) { musicRepository.getMusicFolders(any()) }
        owner.cancel()
    }

    @Test
    fun `trimMemory and restoreAfterTrimIfNeeded are no-ops when nothing was observed`() = runTest {
        val holder = holder()
        val owner = ownerScope()
        holder.initialize(owner)
        advanceUntilIdle()

        @Suppress("DEPRECATION")
        holder.trimMemory(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND)
        holder.restoreAfterTrimIfNeeded()
        advanceUntilIdle()

        verify(exactly = 0) { musicRepository.getAudioFiles() }
        verify(exactly = 0) { musicRepository.getAlbums(any(), any()) }
        verify(exactly = 0) { musicRepository.getArtists(any()) }
        verify(exactly = 0) { musicRepository.getMusicFolders(any()) }
        owner.cancel()
    }

    private fun TestScope.ownerScope(): CoroutineScope = CoroutineScope(coroutineContext + Job())

    private fun holder(): LibraryStateHolder {
        val preferences = mockk<UserPreferencesRepository>(relaxed = true) {
            every { songsSortOptionFlow } returns flowOf(SortOption.SongTitleAZ.storageKey)
            every { albumsSortOptionFlow } returns flowOf(SortOption.AlbumTitleAZ.storageKey)
            every { artistsSortOptionFlow } returns flowOf(SortOption.ArtistNameAZ.storageKey)
            every { foldersSortOptionFlow } returns flowOf(SortOption.FolderNameAZ.storageKey)
            every { folderSongsSortOptionFlow } returns flowOf(SortOption.FolderSongTitleAZ.storageKey)
            every { likedSongsSortOptionFlow } returns flowOf(SortOption.LikedSongDateLiked.storageKey)
            every { genresSortOptionFlow } returns flowOf(SortOption.GenreNameAZ.storageKey)
            every { lastStorageFilterFlow } returns flowOf(StorageFilter.ALL)
            every { hideLocalMediaFlow } returns flowOf(false)
            every { minTracksPerAlbumFlow } returns flowOf(1)
        }
        return LibraryStateHolder(musicRepository, preferences)
    }

    private fun song(id: String, title: String = id) = Song(
        id = id,
        title = title,
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )
}
