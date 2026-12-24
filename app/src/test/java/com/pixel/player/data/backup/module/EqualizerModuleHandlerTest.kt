package com.pixel.player.data.backup.module

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.equalizer.CrossfeedLevel
import com.pixel.player.data.equalizer.EqualizerPreset
import com.pixel.player.data.equalizer.NightModePreset
import com.pixel.player.data.equalizer.ParametricEq
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.data.preferences.PreferenceBackupEntry
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class EqualizerModuleHandlerTest {

    @TempDir
    lateinit var tempDir: File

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

    @Test
    fun `a backup carries every equalizer setting and restores it`() = runTest {
        equalizerPreferences.setEqualizerEnabled(true)
        equalizerPreferences.setParametricEq(ParametricEq(enabled = true))
        equalizerPreferences.setCrossfeed(true, CrossfeedLevel.entries.last())
        val before = store.state.value
        val payload = handler.export()

        store.state.value = emptyPreferences()
        equalizerPreferences.setNightMode(true, NightModePreset.entries.last())
        handler.restore(payload)

        assertEquals(before, store.state.value)
    }

    @Test
    fun `restoring an older presets-only backup leaves the other equalizer settings alone`() = runTest {
        equalizerPreferences.setEqualizerEnabled(true)

        handler.restore(gson.toJson(listOf(PreferenceBackupEntry("pinned_presets_json", "string", stringValue = "[]"))))

        assertEquals(true, equalizerPreferences.equalizerEnabledFlow.first())
        assertEquals(emptyList<String>(), equalizerPreferences.pinnedPresetsFlow.first())
    }

    @Test
    fun `rolling back clears settings the snapshot did not have`() = runTest {
        val snapshot = handler.snapshot()
        equalizerPreferences.setEqualizerEnabled(true)

        handler.rollback(snapshot)

        assertEquals(emptyPreferences(), store.state.value)
    }

    @Test
    fun `equalizer settings in an older global settings backup reach the equalizer store`() = runTest {
        val sharedEntries = slot<List<PreferenceBackupEntry>>()
        val shared = mockk<UserPreferencesRepository>(relaxed = true) {
            coEvery { importPreferencesFromBackup(capture(sharedEntries), any(), any()) } returns Unit
            coEvery { exportPreferencesForBackup() } returns emptyList()
        }
        val global = GlobalSettingsModuleHandler(
            shared, equalizerPreferences, BackupSongResolver(mockk(relaxed = true)),
            PendingRestoreStore(mockk { every { filesDir } returns tempDir }), gson
        )
        equalizerPreferences.setNightMode(true, NightModePreset.entries.last())
        val snapshot = global.snapshot()

        global.restore(
            gson.toJson(
                listOf(
                    PreferenceBackupEntry("equalizer_enabled", "boolean", booleanValue = true),
                    PreferenceBackupEntry("haptics_enabled", "boolean", booleanValue = false),
                )
            )
        )

        assertEquals(true, equalizerPreferences.equalizerEnabledFlow.first())
        assertEquals(false, equalizerPreferences.nightModeEnabledFlow.first())
        assertEquals(listOf("haptics_enabled"), sharedEntries.captured.map { it.key })

        global.rollback(snapshot)
        assertEquals(false, equalizerPreferences.equalizerEnabledFlow.first())
        assertEquals(true, equalizerPreferences.nightModeEnabledFlow.first())

        // A current backup has no equalizer settings here, so restoring it must not reset them.
        global.restore("[]")
        assertEquals(true, equalizerPreferences.nightModeEnabledFlow.first())
    }
}
