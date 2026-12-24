package com.pixel.player.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException

private val Context.damagedSettings by crashSafePreferencesDataStore(
    name = "settings",
    afterDamage = { UserPreferencesRepository.settingsAfterDamage() }
)
private val Context.damagedStore by crashSafePreferencesDataStore(name = "smart_mix")

class CrashSafePreferencesStoreTest {

    /** Reads fine, but the storage has no room for a change. */
    private class FullStorage : DataStore<Preferences> {
        override val data: Flow<Preferences> = flowOf(emptyPreferences())
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences {
            transform(emptyPreferences())
            throw IOException("No space left on device")
        }
    }

    private val fullStorage = CrashSafePreferencesStore(FullStorage())

    @Test
    fun `the day's mixes and settings survive a full storage`() = runTest {
        val preferences = UserPreferencesRepository(fullStorage, Json)

        preferences.saveDailyMixSongIds(listOf("1"))
        preferences.saveYourMixSongIds(listOf("2"))
        preferences.saveLastDailyMixUpdateTimestamp(1L)
        preferences.setShuffleOn(true)

        assertThat(preferences.isShuffleOnFlow.first()).isFalse()
    }

    @Test
    fun `restoring a backup still learns that nothing was saved`() = runTest {
        val preferences = UserPreferencesRepository(fullStorage, Json)

        assertThrows<IOException> { preferences.importPreferencesFromBackup(emptyList()) }
    }

    @Test
    fun `a file that cannot be read gives the defaults`() = runTest {
        val unreadable = object : DataStore<Preferences> {
            override val data: Flow<Preferences> = flow { throw IOException("I/O error") }
            override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
                throw IOException("I/O error")
        }

        val preferences = UserPreferencesRepository(CrashSafePreferencesStore(unreadable), Json)
        preferences.setShuffleOn(true)

        assertThat(preferences.isShuffleOnFlow.first()).isFalse()
    }

    @Test
    fun `a damaged settings file starts over without the setup and says so once`(@TempDir filesDir: File) = runTest {
        val preferences = UserPreferencesRepository(damagedFile(filesDir, "settings").damagedSettings, Json)

        assertThat(preferences.initialSetupDoneFlow.first()).isTrue()
        assertThat(preferences.consumeSettingsResetNotice()).isTrue()
        assertThat(preferences.consumeSettingsResetNotice()).isFalse()
        assertThat(preferences.exportPreferencesForBackup()).isEmpty()
    }

    @Test
    fun `any other damaged store is empty and can be written again`(@TempDir filesDir: File) = runTest {
        val preferences = MixPreferences(damagedFile(filesDir, "smart_mix").damagedStore)

        assertThat(preferences.mixExclusions().isEmpty).isTrue()
        preferences.toggleSongExcludedFromMix("1")
        assertThat(preferences.mixExclusions().songIds).containsExactly("1")
    }

    private fun damagedFile(filesDir: File, name: String): Context {
        File(filesDir, "datastore").mkdirs()
        File(filesDir, "datastore/$name.preferences_pb").writeBytes(ByteArray(512))
        val context = mockk<Context>()
        every { context.applicationContext } returns context
        every { context.filesDir } returns filesDir
        return context
    }
}
