package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.model.SongIdMove
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.worker.shouldClearArtistSettingsRescan
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.nio.file.Files

class ArtistSeparationPreferencesTest {
    private suspend fun TestScope.withRepository(
        saved: (MutablePreferences) -> Unit = {},
        block: suspend (UserPreferencesRepository) -> Unit
    ) {
        val directory = Files.createTempDirectory("artist-separation-test")
        try {
            val store = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { directory.resolve("settings.preferences_pb").toFile() }
            )
            store.edit(saved)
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
        withRepository(
            saved = {
                it[stringPreferencesKey("artist_delimiters")] = """["/", ";", ",", "+", "&"]"""
                it[stringPreferencesKey("artist_word_delimiters")] =
                    """["featuring", "feat.", "feat", "ft.", "ft", "vs.", "vs", "versus", "with", "prod.", "prod"]"""
            }
        ) { repository ->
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
    fun `separators that happen to match the old defaults stay when the user adds them`() = runTest {
        withRepository { repository ->
            repository.setArtistDelimiters(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS + listOf("/", "+"))
            assertEquals(listOf(";", ",", "&", "/", "+"), repository.artistDelimitersFlow.first())
        }
    }

    @Test
    fun `separators removed right after each other all go away`() = runTest {
        withRepository { repository ->
            coroutineScope {
                launch { repository.updateArtistDelimiters { it - ";" } }
                launch { repository.updateArtistDelimiters { it - "&" } }
            }
            assertEquals(listOf(","), repository.artistDelimitersFlow.first())

            repository.updateArtistDelimiters { emptyList() }
            assertEquals(listOf(","), repository.artistDelimitersFlow.first())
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
    fun `restoring a backup with other artist settings asks for a rescan`() = runTest {
        withRepository { repository ->
            repository.setLastSyncTimestamp(123L)
            repository.setArtistDelimiters(listOf("/"))
            val backup = repository.exportPreferencesForBackup()
            assertTrue(backup.none { it.key == "last_sync_timestamp" || it.key == "artist_settings_rescan_required" })

            // The library is then scanned with other settings.
            repository.setArtistDelimiters(listOf(";"))
            repository.markArtistSettingsApplied(repository.getArtistSettings())
            repository.setLastSyncTimestamp(456L)

            val before = repository.getArtistSettings()
            repository.importPreferencesFromBackup(backup)
            repository.requestRescanIfArtistSettingsChanged(before)

            assertEquals(456L, repository.getLastSyncTimestamp())
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())
        }
    }

    @Test
    fun `lyrics offsets and saved mixes follow songs whose ids swap once`() = runTest {
        withRepository { repository ->
            repository.setLyricsSyncOffset("5", 100)
            repository.setLyricsSyncOffset("7", 200)
            repository.setLyricsSyncOffset("8", 300)
            repository.saveDailyMixSongIds(listOf("5", "8"))
            repository.saveYourMixSongIds(listOf("7"))
            val swap = SongIdMoveBatch("swap", listOf(SongIdMove("5", "7", "A", 1L), SongIdMove("7", "5", "B", 1L)))
            val later = SongIdMoveBatch("later", listOf(SongIdMove("8", "9", "C", 1L)))

            repository.moveSongIds(listOf(swap))
            // The sync was stopped before it could note that the swap is done.
            repository.moveSongIds(listOf(swap, later))

            assertEquals(
                listOf(200, 100, 0, 300),
                listOf("5", "7", "8", "9").map { repository.getLyricsSyncOffset(it) }
            )
            assertEquals(listOf("7", "9"), repository.dailyMixSongIdsFlow.first())
            assertEquals(listOf("5"), repository.yourMixSongIdsFlow.first())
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
