package com.lostf1sh.pixelplayeross.data.equalizer

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PlaylistEqControllerTest {

    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val preferences = EqualizerPreferencesRepository(MemoryStore(), Json { ignoreUnknownKeys = true })
    private val manager = EqualizerManager(mockk(relaxed = true))
    private val playingPlaylist = MutableStateFlow<String?>(null)

    private fun TestScope.startController() {
        backgroundScope.launch {
            applyPlaylistPresets(playingPlaylist, preferences.playlistEqAssignmentsFlow, manager)
        }
        runCurrent()
    }

    private fun personalCurve() = EqualizerPreset.VOCAL.bandLevels

    @Test
    fun `playlist preset plays inside the playlist and personal settings come back outside it`() = runTest {
        manager.applyPreset(EqualizerPreset.VOCAL)
        preferences.setPlaylistEqPreset("road-trip", EqualizerPreset.ROCK.name)
        startController()

        playingPlaylist.value = "road-trip"
        runCurrent()
        assertEquals(EqualizerPreset.ROCK.bandLevels, manager.settings.value.bandLevelsDb)
        assertTrue(manager.settings.value.equalizerEnabled)
        assertFalse(manager.personalSettings.value.equalizerEnabled)
        assertEquals(personalCurve(), manager.personalSettings.value.bandLevelsDb)

        playingPlaylist.value = null
        runCurrent()
        assertNull(manager.playlistPreset.value)
        assertEquals(manager.personalSettings.value, manager.settings.value)

        playingPlaylist.value = "other"
        runCurrent()
        assertEquals(manager.personalSettings.value, manager.settings.value)

        playingPlaylist.value = "road-trip"
        runCurrent()
        assertEquals(EqualizerPreset.ROCK.bandLevels, manager.settings.value.bandLevelsDb)
    }

    @Test
    fun `using personal settings lasts until the playlist is entered again`() = runTest {
        manager.setEnabled(true)
        manager.applyPreset(EqualizerPreset.VOCAL)
        preferences.setPlaylistEqPreset("road-trip", EqualizerPreset.ROCK.name)
        startController()
        playingPlaylist.value = "road-trip"
        runCurrent()

        manager.setPlaylistPresetSuspended(true)
        assertEquals(personalCurve(), manager.settings.value.bandLevelsDb)

        // The next song of the same playlist keeps the user's choice.
        preferences.setPlaylistEqPreset("unrelated", EqualizerPreset.JAZZ.name)
        runCurrent()
        assertTrue(manager.playlistPreset.value!!.suspended)
        assertEquals(personalCurve(), manager.settings.value.bandLevelsDb)

        playingPlaylist.value = null
        runCurrent()
        playingPlaylist.value = "road-trip"
        runCurrent()
        assertFalse(manager.playlistPreset.value!!.suspended)
        assertEquals(EqualizerPreset.ROCK.bandLevels, manager.settings.value.bandLevelsDb)
    }

    @Test
    fun `deleting the assigned saved preset restores personal settings while playing`() = runTest {
        val saved = EqualizerPreset("Night", "Night", listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), isCustom = true)
        preferences.saveCustomPreset(saved)
        preferences.setPlaylistEqPreset("road-trip", saved.name)
        startController()
        playingPlaylist.value = "road-trip"
        runCurrent()
        assertEquals(saved.bandLevels, manager.settings.value.bandLevelsDb)

        preferences.updateCustomPresetBands(saved.name, List(10) { 3 })
        runCurrent()
        assertEquals(List(10) { 3 }, manager.settings.value.bandLevelsDb)

        preferences.deleteCustomPreset(saved.name)
        runCurrent()
        assertNull(manager.playlistPreset.value)
        assertEquals(manager.personalSettings.value, manager.settings.value)
    }
}
