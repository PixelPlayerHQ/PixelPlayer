package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.lostf1sh.pixelplayeross.data.worker.shouldClearArtistSettingsRescan
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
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
            repository.clearArtistSettingsRescanRequired()
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
            repository.setExtractArtistsFromTitle(false)
            assertTrue(repository.artistSettingsRescanRequiredFlow.first())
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
            repository.clearArtistSettingsRescanRequired()
            repository.setLastSyncTimestamp(123L)
            assertFalse(repository.artistSettingsRescanRequiredFlow.first())
        }
    }
}
