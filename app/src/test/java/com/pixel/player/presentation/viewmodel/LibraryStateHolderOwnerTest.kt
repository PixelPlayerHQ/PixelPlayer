package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.every
import io.mockk.mockk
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
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LibraryStateHolderOwnerTest {

    private val musicRepository = mockk<MusicRepository>(relaxed = true)

    @Test
    fun `stale owner clearing keeps the newer binding`() = runTest {
        val holder = holder()
        val staleOwner = ownerScope()
        val currentOwner = ownerScope()
        holder.initialize(staleOwner)
        holder.initialize(currentOwner)
        advanceUntilIdle()

        holder.onCleared(staleOwner)
        holder.sortSongs(SortOption.SongTitleZA, persist = false)
        advanceUntilIdle()

        assertEquals(SortOption.SongTitleZA, holder.currentSongSortOption.value)
        staleOwner.cancel()
        currentOwner.cancel()
    }

    @Test
    fun `current owner clearing unbinds the holder`() = runTest {
        val holder = holder()
        val owner = ownerScope()
        holder.initialize(owner)
        advanceUntilIdle()
        assertEquals(SortOption.SongTitleAZ, holder.currentSongSortOption.value)

        holder.onCleared(owner)
        holder.sortSongs(SortOption.SongTitleZA, persist = false)
        advanceUntilIdle()

        assertEquals(SortOption.SongTitleAZ, holder.currentSongSortOption.value)
        owner.cancel()
    }

    @Test
    fun `current owner clearing hands sorting back to the surviving owner`() = runTest {
        val holder = holder()
        val mainActivityOwner = ownerScope()
        val externalPlayerOwner = ownerScope()
        holder.initialize(mainActivityOwner)
        holder.initialize(externalPlayerOwner)
        advanceUntilIdle()

        clear(holder, externalPlayerOwner)
        holder.sortSongs(SortOption.SongTitleZA, persist = false)
        advanceUntilIdle()

        assertEquals(SortOption.SongTitleZA, holder.currentSongSortOption.value)
        mainActivityOwner.cancel()
    }

    @Test
    fun `a folder collector started by the clearing owner moves to the surviving owner`() = runTest {
        val folders = MutableStateFlow(emptyList<MusicFolder>())
        every { musicRepository.getMusicFolders(any()) } returns folders
        val holder = holder()
        val mainActivityOwner = ownerScope()
        val externalPlayerOwner = ownerScope()
        holder.initialize(mainActivityOwner)
        holder.initialize(externalPlayerOwner)
        // Started while ExternalPlayerActivity's view model is current, so in its scope.
        holder.startObservingFolders()
        advanceUntilIdle()

        clear(holder, externalPlayerOwner)
        folders.value = listOf(MusicFolder(path = "/music/added-later", name = "added-later"))

        // The collector sorts on Dispatchers.Default, so wait for the result instead of only
        // draining the test dispatcher.
        assertEquals(listOf("added-later"), holder.musicFolders.first { it.isNotEmpty() }.map { it.name })
        mainActivityOwner.cancel()
    }

    @Test
    fun `a folder collector started by a stale owner moves to the current owner`() = runTest {
        val folders = MutableStateFlow(emptyList<MusicFolder>())
        every { musicRepository.getMusicFolders(any()) } returns folders
        val holder = holder()
        val mainActivityOwner = ownerScope()
        val externalPlayerOwner = ownerScope()
        holder.initialize(mainActivityOwner)
        holder.startObservingFolders()
        holder.initialize(externalPlayerOwner)
        advanceUntilIdle()

        clear(holder, mainActivityOwner)
        folders.value = listOf(MusicFolder(path = "/music/added-later", name = "added-later"))

        // The collector sorts on Dispatchers.Default, so wait for the result instead of only
        // draining the test dispatcher.
        assertEquals(listOf("added-later"), holder.musicFolders.first { it.isNotEmpty() }.map { it.name })
        externalPlayerOwner.cancel()
    }

    /** Clears [owner] the way ViewModel.clear() does: the scope is cancelled before onCleared. */
    private fun clear(holder: LibraryStateHolder, owner: CoroutineScope) {
        owner.cancel()
        holder.onCleared(owner)
    }

    // Separate Job so each owner has its own identity, while still running on the test
    // dispatcher that advanceUntilIdle drives.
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
        }
        return LibraryStateHolder(musicRepository, preferences)
    }
}
