package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class SettingsSearchHistoryTest {

    private suspend fun TestScope.withRepository(block: suspend (UserPreferencesRepository) -> Unit) {
        val tempDir = Files.createTempDirectory("settings-search-history-test")
        try {
            val repository = UserPreferencesRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
                ),
                json = Json
            )
            block(repository)
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `newest search comes first and a repeated one moves up instead of duplicating`() = runTest {
        withRepository { repository ->
            repository.addSettingsSearchHistory("theme")
            repository.addSettingsSearchHistory("  crossfade ")
            repository.addSettingsSearchHistory("Theme")
            repository.addSettingsSearchHistory("   ")

            assertEquals(listOf("Theme", "crossfade"), repository.settingsSearchHistoryFlow.first())
        }
    }

    @Test
    fun `history keeps only the latest searches`() = runTest {
        withRepository { repository ->
            (1..SETTINGS_SEARCH_HISTORY_LIMIT + 2).forEach { repository.addSettingsSearchHistory("query $it") }

            val history = repository.settingsSearchHistoryFlow.first()
            assertEquals(SETTINGS_SEARCH_HISTORY_LIMIT, history.size)
            assertEquals("query ${SETTINGS_SEARCH_HISTORY_LIMIT + 2}", history.first())
        }
    }

    @Test
    fun `searches can be removed one by one or cleared, and never travel in a backup`() = runTest {
        withRepository { repository ->
            repository.addSettingsSearchHistory("lyrics")
            repository.addSettingsSearchHistory("equalizer")

            assertTrue(repository.exportPreferencesForBackup().none { it.key == "settings_search_history" })

            repository.removeSettingsSearchHistory("LYRICS")
            assertEquals(listOf("equalizer"), repository.settingsSearchHistoryFlow.first())

            repository.clearSettingsSearchHistory()
            assertEquals(emptyList<String>(), repository.settingsSearchHistoryFlow.first())
        }
    }
}
