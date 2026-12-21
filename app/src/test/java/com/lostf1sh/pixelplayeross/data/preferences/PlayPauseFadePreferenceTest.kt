package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.file.Files

class PlayPauseFadePreferenceTest {

    @Test
    fun `play pause fade defaults to the previous fixed fade and persists`() = runTest {
        val tempDir = Files.createTempDirectory("play-pause-fade-preference-test")
        try {
            val repository = UserPreferencesRepository(
                dataStore = PreferenceDataStoreFactory.create(
                    scope = backgroundScope,
                    produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
                ),
                json = Json
            )

            assertEquals(
                DEFAULT_PLAY_PAUSE_FADE_DURATION_MS,
                repository.playPauseFadeDurationMsFlow.first()
            )

            // 0 is the disabled setting, not a missing value.
            repository.setPlayPauseFadeDurationMs(0)
            assertEquals(0, repository.playPauseFadeDurationMsFlow.first())

            repository.setPlayPauseFadeDurationMs(300)
            assertEquals(300, repository.playPauseFadeDurationMsFlow.first())
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }

    @Test
    fun `play pause fade duration is coerced into the supported range`() {
        assertEquals(0, sanitizePlayPauseFadeDurationMs(-100))
        assertEquals(0, sanitizePlayPauseFadeDurationMs(0))
        assertEquals(500, sanitizePlayPauseFadeDurationMs(500))
        assertEquals(
            MAX_PLAY_PAUSE_FADE_DURATION_MS,
            sanitizePlayPauseFadeDurationMs(MAX_PLAY_PAUSE_FADE_DURATION_MS + 1000)
        )
    }
}
