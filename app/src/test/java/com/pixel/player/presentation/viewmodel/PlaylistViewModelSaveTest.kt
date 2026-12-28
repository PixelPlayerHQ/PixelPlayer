package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.model.MusicFolder
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class PlaylistViewModelSaveTest {

    private val storedPlaylists = MutableStateFlow<List<Playlist>>(emptyList())
    private val orderModes = MutableStateFlow<Map<String, String>>(emptyMap())
    private val customOrder = MutableStateFlow<List<String>>(emptyList())
    private val playlistStore = mockk<PlaylistPreferencesRepository>(relaxed = true) {
        every { userPlaylistsFlow } returns storedPlaylists
        every { playlistsSortOptionFlow } returns flowOf("")
        every { playlistsCustomOrderFlow } returns customOrder
        coEvery { reorderPlaylists(any()) } coAnswers { customOrder.value = firstArg() }
        every { playlistPreviewsFlow } returns flowOf(emptyMap())
        every { playlistSongOrderModesFlow } returns orderModes
        coEvery { setPlaylistSongOrderMode(any(), any()) } coAnswers { orderModes.value += firstArg<String>() to secondArg<String>() }
        every { playlistSearchEnabledFlow } returns flowOf(true)
        every { rekeyedPlaylistIds } returns MutableStateFlow(emptyMap())
        coEvery { currentPlaylistId(any()) } answers { firstArg() }
        every { observePlaylist(any()) } answers {
            val id = firstArg<String>()
            storedPlaylists.map { playlists -> playlists.find { it.id == id } }.distinctUntilChanged()
        }
        coEvery { getPlaylistsOnce() } coAnswers { storedPlaylists.value }
        coEvery { getPlaylistOnce(any()) } coAnswers { storedPlaylists.value.find { it.id == firstArg<String>() } }
        coEvery { getPlaylistRowsOnce() } coAnswers { storedPlaylists.value.map { it.toEntity() } }
        coEvery { editPlaylist(any(), any(), any()) } coAnswers { editStored(firstArg(), thirdArg()) }
        coEvery { reorderSongsInPlaylist(any(), any()) } coAnswers {
            val songIds = secondArg<List<String>>()
            editStored(firstArg()) { it.copy(songIds = songIds) }
        }
    }

    private fun editStored(playlistId: String, change: PlaylistChange): PlaylistEdit? {
        val before = storedPlaylists.value.find { it.id == playlistId } ?: return null
        val after = change.applyTo(before) ?: return null
        storedPlaylists.value = storedPlaylists.value.map { if (it.id == playlistId) after else it }
        return PlaylistEdit(before, after)
    }

    private val library = MutableStateFlow(
        listOf("1" to "Cello", "2" to "Alto", "3" to "Bass").map { (id, title) ->
            Song.emptySong().copy(id = id, title = title)
        }
    )
    private val musicRepository = mockk<MusicRepository>(relaxed = true) {
        every { getSongsByIds(any()) } answers {
            val ids = firstArg<List<String>>()
            library.map { songs -> ids.mapNotNull { id -> songs.find { it.id == id } } }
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
        musicRepository = musicRepository,
        playlistContents = mockk(relaxed = true),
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

    private fun PlaylistViewModel.saveDetails(
        playlistId: String,
        name: String,
        icon: String? = null
    ) = updatePlaylistParameters(
        playlistId = playlistId,
        name = name,
        coverImageUri = null,
        coverColor = 7,
        coverIcon = icon,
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
    fun `a picked icon that can't be read leaves the playlist the icon it had`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Old", songIds = listOf("1"), coverIconName = "Piano"))
        editMayStart.complete(Unit)

        viewModel().saveDetails("p", name = "New", icon = "content://gone/1")

        val saved = storedPlaylists.first { it.single().name == "New" }.single()
        assertThat(saved.coverIconName).isEqualTo("Piano")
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

    private suspend fun PlaylistViewModel.awaitSongs(vararg ids: String) =
        uiState.first { state -> state.currentPlaylistSongs.map { it.id } == ids.toList() }

    @Test
    fun `the open playlist follows edits and the library`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Mix", songIds = listOf("1", "2")))
        val viewModel = viewModel()
        viewModel.loadPlaylistDetails("p")
        viewModel.awaitSongs("1", "2")

        editStored("p") { it.copy(songIds = listOf("1", "2", "3")) }
        viewModel.awaitSongs("1", "2", "3")

        library.value = library.value.filterNot { it.id == "2" }
        val state = viewModel.awaitSongs("1", "3")
        // The song stays in the playlist: its card or server may come back.
        assertThat(state.currentPlaylistDetails?.songIds).containsExactly("1", "2", "3").inOrder()
    }

    @Test
    fun `the playlists follow a new custom order, and a new playlist comes first`() = runTest {
        storedPlaylists.value = listOf("a", "b", "c").mapIndexed { index, id ->
            Playlist(id = id, name = id, songIds = emptyList(), createdAt = index.toLong())
        }
        suspend fun PlaylistViewModel.awaitPlaylists(vararg ids: String) =
            uiState.first { state -> state.playlists.map { it.id } == ids.toList() }
        val viewModel = viewModel()
        viewModel.awaitPlaylists("a", "b", "c")

        viewModel.sortPlaylists(SortOption.PlaylistCustomOrder)
        viewModel.awaitPlaylists("c", "b", "a")
        viewModel.reorderPlaylists(listOf("b", "c", "a"))
        viewModel.awaitPlaylists("b", "c", "a")

        storedPlaylists.value += Playlist(id = "new", name = "new", songIds = emptyList(), createdAt = 9L)
        viewModel.awaitPlaylists("new", "b", "c", "a")
    }

    @Test
    fun `dragging in a sorted playlist makes the shown order its own`() = runTest {
        editMayStart.complete(Unit)
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Mix", songIds = listOf("1", "2", "3")))
        orderModes.value = mapOf("p" to SortOption.SongTitleAZ.storageKey)
        val viewModel = viewModel()
        viewModel.loadPlaylistDetails("p")
        viewModel.awaitSongs("2", "3", "1")

        assertThat(viewModel.reorderSongsInPlaylist("p", listOf("3", "2", "1")).await()).isTrue()

        val state = viewModel.awaitSongs("3", "2", "1")
        assertThat(state.playlistSongsOrderMode).isEqualTo(PlaylistSongsOrderMode.Manual)
        assertThat(storedPlaylists.value.single().songIds).containsExactly("3", "2", "1").inOrder()
    }

    @Test
    fun `a folder opens as a playlist whatever its name`() = runTest {
        listOf("100% Hits", "50%25 off", "Jazz+Funk").forEach { name ->
            val folder = MusicFolder("/storage/emulated/0/Music/$name", name, songs = persistentListOf(library.value.first()))
            every { musicRepository.getMusicFolders(any()) } returns flowOf(listOf(folder))
            val viewModel = viewModel()

            viewModel.loadPlaylistDetails(PlaylistViewModel.FOLDER_PLAYLIST_PREFIX + folder.path)

            val state = viewModel.uiState.first { it.playlistNotFound || it.currentPlaylistDetails != null }
            assertThat(state.currentPlaylistDetails?.name).isEqualTo(name)
            assertThat(state.currentPlaylistSongs.map { it.id }).containsExactly("1")
        }
    }

    @Test
    fun `a playlist deleted while it is open is reported as gone`() = runTest {
        storedPlaylists.value = listOf(Playlist(id = "p", name = "Mix", songIds = listOf("1")))
        val viewModel = viewModel()
        viewModel.loadPlaylistDetails("p")
        viewModel.awaitSongs("1")

        storedPlaylists.value = emptyList()

        val state = viewModel.uiState.first { it.playlistNotFound }
        assertThat(state.currentPlaylistDetails).isNull()
        assertThat(viewModel.reorderSongsInPlaylist("p", listOf("1")).await()).isFalse()
    }
}
