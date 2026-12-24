package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class AlbumDetailViewModelTest {

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(UnconfinedTestDispatcher())

    private val library = MutableStateFlow(listOf(song("1", OldId), song("2", OldId), song("3", OldId)))

    /** An album is in the library as long as it has songs, as after a sync. */
    private val musicRepository = mockk<MusicRepository> {
        every { getAlbumById(any()) } answers {
            val id = firstArg<Long>()
            library.map { songs ->
                songs.firstOrNull { it.albumId == id }?.let {
                    Album.empty().copy(id = id, title = it.album)
                }
            }
        }
        every { getSongsForAlbum(any()) } answers {
            val id = firstArg<Long>()
            library.map { songs -> songs.filter { it.albumId == id } }
        }
        coEvery { getSongsByIdsOnce(any()) } answers {
            val ids = firstArg<Collection<String>>()
            library.value.filter { it.id in ids }
        }
    }

    private val savedState = SavedStateHandle(mapOf("albumId" to OldId.toString()))

    @Test
    fun `an album whose songs are renamed in several steps is followed after the last one`() {
        val viewModel = createViewModel()

        library.value = library.value.map { if (it.id == "3") it else it.copy(albumId = NewId) }
        assertThat(viewModel.uiState.value.album?.id).isEqualTo(OldId)
        library.value = library.value.map { it.copy(albumId = NewId) }

        assertThat(viewModel.uiState.value.album?.id).isEqualTo(NewId)
        assertThat(viewModel.uiState.value.songs).hasSize(3)
        assertThat(savedState.get<String>("albumId")).isEqualTo(NewId.toString())
    }

    @Test
    fun `an album that is deleted or split up closes its page`() {
        val deleted = createViewModel()
        library.value = emptyList()
        assertThat(deleted.uiState.value.isRemoved).isTrue()

        library.value = listOf(song("1", OldId), song("2", OldId))
        val split = createViewModel()
        library.value = listOf(song("1", NewId), song("2", 30L))
        assertThat(split.uiState.value.isRemoved).isTrue()
    }

    private fun createViewModel() = AlbumDetailViewModel(
        context = mockk(relaxed = true),
        musicRepository = musicRepository,
        cloudOfflineRepository = mockk(relaxed = true),
        mixPreferences = mockk(relaxed = true),
        themeStateHolder = mockk(relaxed = true),
        savedStateHandle = savedState
    )

    private fun song(id: String, albumId: Long) =
        Song.emptySong().copy(id = id, title = "Song $id", album = "Old name", albumId = albumId)

    private companion object {
        const val OldId = 10L
        const val NewId = 20L
    }
}
