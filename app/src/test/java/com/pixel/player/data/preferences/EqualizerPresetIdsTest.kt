package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.equalizer.EqualizerManager
import com.pixel.player.data.equalizer.EqualizerPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class EqualizerPresetIdsTest {

    private class MemoryStore(initial: Preferences = emptyPreferences()) : DataStore<Preferences> {
        val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val json = Json { ignoreUnknownKeys = true }

    private fun legacyStore(vararg presets: EqualizerPreset, active: String, pinned: List<String>, playlists: Map<String, String>) =
        MemoryStore(
            mutablePreferencesOf(
                stringPreferencesKey("custom_presets_json") to json.encodeToString(presets.toList()),
                stringPreferencesKey("equalizer_preset") to active,
                stringPreferencesKey("pinned_presets_json") to json.encodeToString(pinned),
                stringPreferencesKey(EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY) to json.encodeToString(playlists),
            )
        )

    @Test
    fun `migration rewrites active pinned and playlist references and is repeatable`() = runBlocking {
        val legacy = EqualizerPreset("My headphones", "My headphones", List(10) { 4 }, isCustom = true)
        val store = legacyStore(
            legacy,
            active = legacy.name,
            pinned = listOf(legacy.name, "flat"),
            playlists = mapOf("p" to legacy.name, "q" to "rock"),
        )
        val repository = EqualizerPreferencesRepository(store, json)

        repository.migratePresetIdentifiers()

        val migrated = repository.customPresetsFlow.first().single()
        val id = migrated.name
        assertTrue(id.startsWith(EqualizerPreset.SAVED_ID_PREFIX))
        assertEquals(legacy.copy(name = id), migrated)
        assertEquals(id, repository.equalizerPresetFlow.first())
        assertEquals(listOf(id, "flat"), repository.pinnedPresetsFlow.first())
        val assignments = repository.playlistEqAssignmentsFlow.first()
        assertEquals(mapOf("p" to id, "q" to "rock"), assignments.presetNames)
        assertEquals(migrated, assignments.presetFor("p"))

        val afterFirstRun = store.state.value
        repository.migratePresetIdentifiers()
        assertEquals(afterFirstRun, store.state.value)
    }

    @Test
    fun `pinning a preset keeps the other pins and their order`() = runBlocking {
        val repository = EqualizerPreferencesRepository(MemoryStore(), json)
        repository.setPinnedPresets(listOf("rock", "flat"))

        repository.setPresetPinned("jazz", isPinned = true)
        repository.setPresetPinned("rock", isPinned = false)
        assertEquals(listOf("flat", "jazz"), repository.pinnedPresetsFlow.first())

        repository.setPresetPinned("jazz", isPinned = true)
        assertEquals(listOf("flat", "jazz"), repository.pinnedPresetsFlow.first())
    }

    @Test
    fun `renaming keeps the id and every reference to it`() = runBlocking {
        val repository = EqualizerPreferencesRepository(MemoryStore(), json)
        val preset = EqualizerPreset.saved("Night", List(10) { 2 })
        repository.saveCustomPreset(preset)
        repository.storeCurve(preset.name, List(10) { 0 })
        repository.setPinnedPresets(listOf("flat", preset.name))
        repository.setPlaylistEqPreset("p", preset.name)

        repository.renameCustomPreset(preset.name, "Late night")

        assertEquals(listOf(preset.copy(displayName = "Late night")), repository.customPresetsFlow.first())
        assertEquals(preset.name, repository.equalizerPresetFlow.first())
        assertEquals(listOf("flat", preset.name), repository.pinnedPresetsFlow.first())
        assertEquals("Late night", repository.playlistEqAssignmentsFlow.first().presetFor("p")?.displayName)
    }

    @Test
    fun `duplicate labels are rejected without replacing either preset`() = runBlocking {
        val repository = EqualizerPreferencesRepository(MemoryStore(), json)
        val first = EqualizerPreset.saved("My EQ", List(10) { 1 })
        repository.saveCustomPreset(first)

        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.saveCustomPreset(EqualizerPreset.saved(" my eq ", List(10) { 9 })) }
        }
        val second = EqualizerPreset.saved("Different", List(10) { 3 })
        repository.saveCustomPreset(second)
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking { repository.renameCustomPreset(second.name, "MY EQ") }
        }
        // Changing only the case of its own label is not a collision.
        repository.renameCustomPreset(second.name, "DIFFERENT")

        assertEquals(listOf(first, second.copy(displayName = "DIFFERENT")), repository.customPresetsFlow.first())
    }

    @Test
    fun `startup plays the saved preset and keeps the separate custom curve`() = runBlocking {
        val draft = listOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10)
        val legacy = EqualizerPreset("Car", "Car", List(10) { -3 }, isCustom = true)
        val store = legacyStore(legacy, active = legacy.name, pinned = listOf("flat"), playlists = emptyMap())
        val repository = EqualizerPreferencesRepository(store, json)
        repository.storeCurve(legacy.name, draft)
        val manager = EqualizerManager(repository)

        manager.restoreFromPreferences()

        assertEquals(legacy.bandLevels, manager.personalSettings.value.bandLevelsDb)
        assertNotEquals(legacy.name, repository.equalizerPresetFlow.first())
        assertEquals(draft, repository.equalizerCustomBandsFlow.first())
    }
}
