package com.pixel.player.presentation.importer

import android.content.Context
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class PlaylistImportViewModelTest {

    private val savedState = SavedStateHandle()
    private val context = mockk<Context> {
        every { getString(R.string.import_list_default_name) } returns "Imported playlist"
    }
    private val music = mockk<MusicRepository> {
        coEvery { getAllSongsOnce() } returns listOf(song("1", "Halo"), song("2", "Queen"))
    }
    private val playlists = mockk<PlaylistPreferencesRepository> {
        coEvery { createPlaylist(name = any(), songIds = any()) } answers { Playlist("new", firstArg(), secondArg()) }
    }
    private val viewModel = PlaylistImportViewModel(savedState, context, music, playlists)

    private suspend fun match(list: String): PlaylistImportState {
        viewModel.editPastedText(list)
        viewModel.importPastedText()
        return viewModel.state.first { it.phase == PlaylistImportState.Phase.REVIEW }
    }

    @Test
    fun `the pasted list is still there after starting over, the corrections aren't`() = runTest {
        val matched = match("Artist - Halo\nArtist - Queen")
        assertThat(matched.hasCorrections).isFalse()

        viewModel.skip(1)
        assertThat(viewModel.state.value.hasCorrections).isTrue()
        viewModel.startOver()

        assertThat(viewModel.state.value.hasCorrections).isFalse()
        assertThat(viewModel.pastedText).isEqualTo("Artist - Halo\nArtist - Queen")
    }

    @Test
    fun `a pasted list survives a restart of the app unless it is too large to save`() {
        viewModel.editPastedText("Artist - Halo")
        assertThat(PlaylistImportViewModel(savedState, context, music, playlists).pastedText).isEqualTo("Artist - Halo")

        val huge = "Artist - Halo\n".repeat(20_000)
        viewModel.editPastedText(huge)
        assertThat(viewModel.pastedText).isEqualTo(huge)
        assertThat(PlaylistImportViewModel(savedState, context, music, playlists).pastedText).isEmpty()
    }

    @Test
    fun `a song listed twice counts once for the playlist, which is announced by its real name`() = runTest {
        val matched = match("Artist - Halo\nArtist - Queen\nArtist - Halo")
        assertThat(matched.songCount).isEqualTo(3)
        assertThat(matched.playlistSongIds).containsExactly("1", "2").inOrder()

        viewModel.setName("  ")
        viewModel.create()

        val created = viewModel.created.first()
        assertThat(created.name).isEqualTo("Imported playlist")
        assertThat(created.songIds).containsExactly("1", "2").inOrder()
    }

    private fun song(id: String, title: String) = Song.emptySong().copy(id = id, title = title, artist = "Artist")
}
