package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException

class EqualizerPreferencesMigrationTest {

    private class FlakyLegacyStore(
        initial: Preferences,
        var failReads: Boolean = false
    ) : DataStore<Preferences> {
        val state = MutableStateFlow(initial)
        override val data: Flow<Preferences> = flow {
            if (failReads) throw IOException("simulated read failure")
            emit(state.value)
        }
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    @Test
    fun `legacy read failure propagates without marking migrated and retry copies all EQ keys`() = runTest {
        val eqPresetKey = stringPreferencesKey("equalizer_preset")
        val customPresetsKey = stringPreferencesKey("custom_presets_json")
        val unrelatedKey = booleanPreferencesKey("unrelated_setting")

        val legacyStore = FlakyLegacyStore(
            initial = preferencesOf(
                eqPresetKey to "rock",
                customPresetsKey to """[{"name":"saved:1"}]""",
                unrelatedKey to true
            ),
            failReads = true
        )
        val migration = EqualizerPreferencesMigration(legacyStore)
        val emptyTarget = emptyPreferences()

        assertThat(migration.shouldMigrate(emptyTarget)).isTrue()
        assertThrows<IOException> {
            migration.migrate(emptyTarget)
        }
        // Legacy keys remain intact because migrate() failed and cleanUp() did not run.
        assertThat(legacyStore.state.value[eqPresetKey]).isEqualTo("rock")
        assertThat(legacyStore.state.value[customPresetsKey]).isEqualTo("""[{"name":"saved:1"}]""")

        // Next attempt succeeds once the transient IOException clears.
        legacyStore.failReads = false
        val migrated = migration.migrate(emptyTarget)
        assertThat(migrated[EQUALIZER_MIGRATED_FLAG]).isTrue()
        assertThat(migrated[eqPresetKey]).isEqualTo("rock")
        assertThat(migrated[customPresetsKey]).isEqualTo("""[{"name":"saved:1"}]""")
        assertThat(migrated.contains(unrelatedKey)).isFalse()
        assertThat(migration.shouldMigrate(migrated)).isFalse()

        migration.cleanUp()
        assertThat(legacyStore.state.value.contains(eqPresetKey)).isFalse()
        assertThat(legacyStore.state.value.contains(customPresetsKey)).isFalse()
        assertThat(legacyStore.state.value[unrelatedKey]).isTrue()
    }
}
