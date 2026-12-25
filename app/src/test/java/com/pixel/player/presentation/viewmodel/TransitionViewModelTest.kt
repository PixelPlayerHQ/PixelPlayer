package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.TransitionMode
import com.pixel.player.data.model.TransitionRule
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.TransitionRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class TransitionViewModelTest {

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(UnconfinedTestDispatcher())

    /** The stored default rule of the playlist. */
    private val stored = MutableStateFlow<TransitionRule?>(null)

    private val repository = mockk<TransitionRepository> {
        every { getPlaylistDefaultRule(PLAYLIST) } returns stored
        every { getGlobalSettings() } returns MutableStateFlow(TransitionSettings(durationMs = 6_000))
        coEvery { saveRule(any()) } answers { stored.value = firstArg() }
        coEvery { deletePlaylistDefaultRule(PLAYLIST) } answers { stored.value = null }
    }

    private var currentId = PLAYLIST
    private val playlistPreferences = mockk<PlaylistPreferencesRepository> {
        coEvery { currentPlaylistId(PLAYLIST) } answers { currentId }
    }

    private val userPreferences = mockk<UserPreferencesRepository> {
        every { isCrossfadeEnabledFlow } returns MutableStateFlow(false)
    }

    private fun viewModel() = TransitionViewModel(
        repository,
        playlistPreferences,
        userPreferences,
        SavedStateHandle(mapOf("playlistId" to PLAYLIST))
    )

    @Test
    fun `no transition for a playlist is saved as its own rule`() = runTest {
        val form = viewModel()
        form.enablePlaylistOverride()
        form.updateMode(TransitionMode.NONE)
        form.saveSettings()

        assertThat(form.saveResults.first()).isEqualTo(TransitionSaveResult.SETTINGS_SAVED)
        val reopened = viewModel().uiState.value
        assertThat(reopened.useGlobalDefaults).isFalse()
        assertThat(reopened.rule?.settings?.mode).isEqualTo(TransitionMode.NONE)
    }

    @Test
    fun `turning the override off removes the rule`() = runTest {
        stored.value = TransitionRule(playlistId = PLAYLIST, settings = TransitionSettings(durationMs = 9_000))
        val form = viewModel()
        form.useGlobalDefaults()
        form.saveSettings()

        assertThat(form.saveResults.first()).isEqualTo(TransitionSaveResult.PLAYLIST_FOLLOWS_GLOBAL)
        assertThat(stored.value).isNull()
        assertThat(viewModel().uiState.value.useGlobalDefaults).isTrue()
    }

    @Test
    fun `a rule goes to the id the playlist got while the form was open`() = runTest {
        val form = viewModel()
        form.enablePlaylistOverride()
        form.updateDuration(4_000)

        currentId = "navidrome_playlist:p1"
        form.saveSettings()

        assertThat(stored.value?.playlistId).isEqualTo("navidrome_playlist:p1")
    }

    private companion object {
        const val PLAYLIST = "live-album"
    }
}
