package com.lostf1sh.pixelplayeross.data.backup.module

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.GsonBuilder
import com.lostf1sh.pixelplayeross.data.equalizer.EqualizerPreset
import com.lostf1sh.pixelplayeross.data.preferences.EqualizerPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.PreferenceBackupEntry
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class EqualizerModuleHandlerTest {

    private class MemoryStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private val json = Json { ignoreUnknownKeys = true }
    private val gson = GsonBuilder().serializeNulls().create()
    private val store = MemoryStore()
    private val equalizerPreferences = EqualizerPreferencesRepository(store, json)

    // Writes string entries into the same store the equalizer preferences read, like the real one.
    private val userPreferences = mockk<UserPreferencesRepository> {
        coEvery { clearPreferencesByKeys(any()) } coAnswers {
            val keys = firstArg<Set<String>>()
            store.updateData { prefs ->
                prefs.toMutablePreferences().apply { keys.forEach { remove(stringPreferencesKey(it)) } }
            }
        }
        coEvery { importPreferencesFromBackup(any(), any()) } coAnswers {
            val entries = firstArg<List<PreferenceBackupEntry>>()
            store.updateData { prefs ->
                prefs.toMutablePreferences().apply {
                    entries.forEach { this[stringPreferencesKey(it.key)] = it.stringValue!! }
                }
            }
        }
    }
    private val handler = EqualizerModuleHandler(userPreferences, equalizerPreferences, gson)

    @Test
    fun `restoring a backup from before stable ids keeps pins and playlist presets on their preset`() = runTest {
        val legacy = EqualizerPreset("Night", "Night", List(10) { 2 }, isCustom = true)
        val payload = gson.toJson(
            listOf(
                PreferenceBackupEntry("custom_presets_json", "string", stringValue = json.encodeToString(listOf(legacy))),
                PreferenceBackupEntry("pinned_presets_json", "string", stringValue = json.encodeToString(listOf("flat", "Night"))),
                PreferenceBackupEntry(
                    EqualizerPreferencesRepository.PLAYLIST_EQ_PRESETS_KEY,
                    "string",
                    stringValue = json.encodeToString(mapOf("p" to "Night", "q" to "rock"))
                ),
            )
        )

        handler.restore(payload)

        val id = EqualizerPreset.legacySavedId("Night")
        assertEquals(listOf(legacy.copy(name = id)), equalizerPreferences.customPresetsFlow.first())
        assertEquals(listOf("flat", id), equalizerPreferences.pinnedPresetsFlow.first())
        val assignments = equalizerPreferences.playlistEqAssignmentsFlow.first()
        assertEquals(mapOf("p" to id, "q" to "rock"), assignments.presetNames)
        assertEquals("Night", assignments.presetFor("p")?.displayName)

        // The same old backup restored again lands on the same ids.
        handler.restore(payload)
        assertEquals(listOf(legacy.copy(name = id)), equalizerPreferences.customPresetsFlow.first())
    }
}
