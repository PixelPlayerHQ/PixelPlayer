package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class PlaylistViewModelSaveTest {

    private val storedPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    private val playlistStore = mockk<PlaylistPreferencesRepository>(relaxed = true) {
        every { userPlaylistsFlow } returns storedPlaylists
        every { playlistsSortOptionFlow } returns flowOf("")
        every { playlistSongOrderModesFlow } returns flowOf(emptyMap())
        every { playlistSearchEnabledFlow } returns flowOf(true)
        every { rekeyedPlaylistIds } returns MutableStateFlow(emptyMap())
        every { currentPlaylistId(any()) } answers { firstArg() }
        coEvery { getPlaylistsOnce() } coAnswers { storedPlaylists.value }
        coEvery { getPlaylistOnce(any()) } coAnswers { storedPlaylists.value.find { it.id == firstArg<String>() } }
        coEvery { updatePlaylist(any()) } coAnswers {
            val playlist = firstArg<Playlist>()
            storedPlaylists.value = storedPlaylists.value.filterNot { it.id == playlist.id } + playlist
        }
    }

    /** Completes when an edit may start, like the write-back's lock. */
    private val editMayStart = CompletableDeferred<Unit>()
    private val subsonicPlaylists = mockk<NavidromePlaylistWriteBack>(relaxed = true) {
        every { readOnlyPlaylistIds } returns MutableStateFlow(emptySet())
        every { playlistsKeptLocally } returns emptyFlow()
        every { canEdit(any()) } returns true
        coEvery { trackEdits(any(), any()) } coAnswers {
            editMayStart.await()
            secondArg<suspend () -> Unit>().invoke()
            0
        }
    }
    private val jellyfinPlaylists = mockk<JellyfinPlaylistWriteBack>(relaxed = true) {
        every { readOnlyPlaylistIds } returns MutableStateFlow(emptySet())
        every { playlistsKeptLocally } returns emptyFlow()
        every { canEdit(any()) } returns true
        coEvery { trackEdits(any(), any()) } coAnswers {
            secondArg<suspend () -> Unit>().invoke()
            0
        }
    }

    private fun viewModel() = PlaylistViewModel(
        playlistPreferencesRepository = playlistStore,
        musicRepository = mockk(relaxed = true),
        dailyMixManager = mockk(relaxed = true),
        m3uManager = mockk(relaxed = true),
        serverPlaylists = subsonicPlaylists,
        jellyfinPlaylists = jellyfinPlaylists,
        navidromeAccountsLoader = mockk<NavidromeAccountsLoader> {
            every { observeSwitchedOffPlaylists() } returns flowOf({ _: String -> false })
            every { openOrNull() } returns null
        },
        context = mockk(relaxed = true),
        appScope = CoroutineScope(Dispatchers.Main)
    )

    private fun PlaylistViewModel.saveDetails(playlistId: String, name: String) = updatePlaylistParameters(
        playlistId = playlistId,
        name = name,
        coverImageUri = null,
        coverColor = 7,
        coverIcon = null,
        cropScale = 1f,
        cropPanX = 0f,
        cropPanY = 0f,
        coverShapeType = null,
        coverShapeDetail1 = null,
        coverShapeDetail2 = null,
        coverShapeDetail3 = null,
        coverShapeDetail4 = null
    )

    @Test
    fun `new playlist details are saved after the screen closes and keep songs added meanwhile`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Old", songIds = listOf("1", "2")))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.saveDetails("p", name = "New")
        viewModel.viewModelScope.cancel()
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Old", songIds = listOf("1", "2", "3")))
        editMayStart.complete(Unit)
        advanceUntilIdle()

        val saved = storedPlaylists.value.single()
        assertThat(saved.name).isEqualTo("New")
        assertThat(saved.coverColorArgb).isEqualTo(7)
        assertThat(saved.songIds).containsExactly("1", "2", "3").inOrder()
    }

    @Test
    fun `a playlist saved with an empty name keeps the name it had`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Old", songIds = listOf("1")))
        editMayStart.complete(Unit)
        val viewModel = viewModel()

        viewModel.saveDetails("p", name = "  ")
        advanceUntilIdle()

        assertThat(storedPlaylists.value.single().name).isEqualTo("Old")
        assertThat(storedPlaylists.value.single().coverColorArgb).isEqualTo(7)
    }

    @Test
    fun `saving the details of a playlist deleted meanwhile does not bring it back`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Old", songIds = listOf("1")))
        val viewModel = viewModel()
        advanceUntilIdle()

        viewModel.saveDetails("p", name = "New")
        storedPlaylists.value = emptyList()
        editMayStart.complete(Unit)
        advanceUntilIdle()

        assertThat(storedPlaylists.value).isEmpty()
    }

    @Test
    fun `songs are reported as added only once they are saved`() = runTest {
        val viewModel = viewModel()
        var reported = false

        viewModel.addSongsToPlaylists(listOf("1"), listOf("p"), onSaved = { reported = true })
        advanceUntilIdle()
        assertThat(reported).isFalse()

        editMayStart.complete(Unit)
        advanceUntilIdle()
        assertThat(reported).isTrue()
    }
}
