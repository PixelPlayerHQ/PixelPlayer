package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.pixel.player.data.worker.shouldClearArtistSettingsRescan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class ArtistSeparationPreferencesTest {
    private suspend fun TestScope.withRepository(block: suspend (UserPreferencesRepository) -> Unit) {
        val directory = Files.createTempDirectory("artist-separation-test")
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { directory.resolve("settings.preferences_pb").toFile() }
            )
            block(UserPreferencesRepository(store, Json))
        } finally {
            directory.toFile().deleteRecursively()
        }
    }

    @Test
    fun `new libraries use safe defaults and album artist tags`() = runTest {
        withRepository { repository ->
            assertEquals(listOf(";", ",", "&"), repository.artistDelimitersFlow.first())
            assertFalse(repository.artistWordDelimitersFlow.first().contains("with"))
            assertTrue(repository.groupByAlbumArtistFlow.first())
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
        }
    }

    @Test
    fun `old saved defaults upgrade but custom separators and album preference survive`() = runTest {
        withRepository { repository ->
            repository.setArtistDelimiters(listOf("/", ";", ",", "+", "&"))
            repository.setArtistWordDelimiters(listOf("featuring", "feat.", "feat", "ft.", "ft", "vs.", "vs", "versus", "with", "prod.", "prod"))
            assertEquals(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS, repository.artistDelimitersFlow.first())
            assertEquals(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS, repository.artistWordDelimitersFlow.first())
            repository.setArtistDelimiters(listOf("/", ";"))
            repository.setArtistWordDelimiters(listOf("with"))
            repository.setGroupByAlbumArtist(false)
            assertEquals(listOf("/", ";"), repository.artistDelimitersFlow.first())
            assertEquals(listOf("with"), repository.artistWordDelimitersFlow.first())
            assertFalse(repository.groupByAlbumArtistFlow.first())
        }
    }

    @Test
    fun `existing library reparses once after parser upgrade and again after user changes`() = runTest {
        withRepository { repository ->
            repository.setLastSyncTimestamp(123L)
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())
            repository.markArtistSettingsApplied(repository.getArtistSettings())
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
            repository.setExtractArtistsFromTitle(false)
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())
        }
    }

    @Test
    fun `a separator added while a scan runs still needs a rescan`() = runTest {
        withRepository { repository ->
            repository.setLastSyncTimestamp(123L)
            repository.setArtistDelimiters(listOf("/"))
            val usedByScan = repository.getArtistSettings()
            repository.setArtistDelimiters(listOf("/", ";"))

            repository.markArtistSettingsApplied(usedByScan)
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())

            repository.markArtistSettingsApplied(repository.getArtistSettings())
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
        }
    }

    @Test
    fun `restoring a backup with other scan settings asks for a rescan`() = runTest {
        withRepository { repository ->
            repository.setLastSyncTimestamp(123L)
            repository.setArtistDelimiters(listOf("/"))
            repository.updateDirectorySelections(allowedPaths = emptySet(), blockedPaths = setOf("/Music/Calls"))
            val backup = repository.exportPreferencesForBackup()
            assertTrue(backup.none { it.key == "last_sync_timestamp" || it.key == "artist_settings_rescan_required" })

            // The library is then scanned with other settings.
            repository.setArtistDelimiters(listOf(";"))
            repository.updateDirectorySelections(allowedPaths = emptySet(), blockedPaths = emptySet())
            repository.markArtistSettingsApplied(repository.getArtistSettings())
            repository.markDirectoryRulesVersionApplied(repository.getDirectoryRulesVersion())
            repository.setLastSyncTimestamp(456L)

            val before = repository.getLibraryScanSettings()
            repository.importPreferencesFromBackup(backup)
            repository.requestRescanIfChanged(before)

            assertEquals(456L, repository.getLastSyncTimestamp())
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())
            assertNotEquals(
                repository.getLastAppliedDirectoryRulesVersion(),
                repository.getDirectoryRulesVersion()
            )
        }
    }

    @Test
    fun `restoring a backup with the same scan settings asks for nothing`() = runTest {
        withRepository { repository ->
            repository.markArtistSettingsApplied(repository.getArtistSettings())
            repository.setLastSyncTimestamp(123L)
            val before = repository.getLibraryScanSettings()

            repository.importPreferencesFromBackup(repository.exportPreferencesForBackup())
            repository.requestRescanIfChanged(before)

            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
            assertEquals(repository.getLastAppliedDirectoryRulesVersion(), repository.getDirectoryRulesVersion())
        }
    }

    @Test
    fun `lyrics offsets follow songs whose ids swap`() = runTest {
        withRepository { repository ->
            repository.setLyricsSyncOffset("5", 100)
            repository.setLyricsSyncOffset("7", 200)
            repository.setLyricsSyncOffset("8", 300)

            repository.moveLyricsSyncOffsets(mapOf("5" to "7", "7" to "9"))

            assertEquals(
                listOf(0, 100, 300, 200),
                listOf("5", "7", "8", "9").map { repository.getLyricsSyncOffset(it) }
            )
        }
    }

    @Test
    fun `fresh install sync stamps parser version so next sync does not rescan`() = runTest {
        assertTrue(shouldClearArtistSettingsRescan(rescanRequired = false, forceProcessAll = false, isFreshInstall = true))
        assertTrue(shouldClearArtistSettingsRescan(rescanRequired = false, forceProcessAll = true, isFreshInstall = false))
        assertFalse(shouldClearArtistSettingsRescan(rescanRequired = false, forceProcessAll = false, isFreshInstall = false))

        withRepository { repository ->
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
            // Fresh install completes sync and stamps parser version before recording timestamp.
            repository.markArtistSettingsApplied(repository.getArtistSettings())
            repository.setLastSyncTimestamp(123L)
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
        }
    }
}
