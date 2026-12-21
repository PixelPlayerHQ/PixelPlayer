package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaylistEqPreferencesTest {

    private class MemoryStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val store = MemoryStore()
    private val repository = EqualizerPreferencesRepository(store, json)
    private val night = EqualizerPreset("Night", "Night", List(10) { 2 }, isCustom = true)

    private suspend fun presetNames() = repository.playlistEqAssignmentsFlow.first().presetNames

    @Test
    fun `assignments survive repository recreation and clearing the last one removes the key`() = runBlocking {
        repository.setPlaylistEqPreset("a", EqualizerPreset.ROCK.name)
        repository.setPlaylistEqPreset("b", EqualizerPreset.JAZZ.name)
        repository.setPlaylistEqPreset("a", EqualizerPreset.POP.name)

        val reopened = EqualizerPreferencesRepository(store, json)
        assertEquals(
            mapOf("a" to EqualizerPreset.POP.name, "b" to EqualizerPreset.JAZZ.name),
            reopened.playlistEqAssignmentsFlow.first().presetNames
        )

        repository.setPlaylistEqPreset("a", null)
        repository.setPlaylistEqPreset("b", null)
        assertTrue(presetNames().isEmpty())
        val key = stringPreferencesKey(EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY)
        assertNull(store.state.value[key])
    }

    @Test
    fun `deleting a saved preset drops only the assignments that use it`() = runBlocking {
        repository.saveCustomPreset(night)
        repository.setPlaylistEqPreset("a", night.name)
        repository.setPlaylistEqPreset("b", EqualizerPreset.ROCK.name)
        repository.setPlaylistEqPreset("c", night.name)

        repository.deleteCustomPreset(night.name)

        assertEquals(mapOf("b" to EqualizerPreset.ROCK.name), presetNames())
        assertTrue(repository.customPresetsFlow.first().isEmpty())
    }

    @Test
    fun `renaming a saved preset keeps it assigned`() = runBlocking {
        repository.saveCustomPreset(night)
        repository.setPlaylistEqPreset("a", night.name)

        repository.renameCustomPreset(night.name, "Late night")

        val assignments = repository.playlistEqAssignmentsFlow.first()
        assertEquals(mapOf("a" to night.name), assignments.presetNames)
        assertEquals(night.copy(displayName = "Late night"), assignments.presetFor("a"))
    }

    @Test
    fun `saved presets shadow built-ins and unknown names resolve to nothing`() = runBlocking {
        val shadowing = night.copy(name = EqualizerPreset.ROCK.name)
        repository.saveCustomPreset(shadowing)
        repository.setPlaylistEqPreset("a", EqualizerPreset.ROCK.name)
        repository.setPlaylistEqPreset("b", "gone")

        val assignments = repository.playlistEqAssignmentsFlow.first()
        assertEquals(shadowing, assignments.presetFor("a"))
        assertNull(assignments.presetFor("b"))
        assertNull(assignments.presetFor(null))
    }
}
