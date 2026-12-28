package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.nio.file.Files

class PlayPauseFadePreferenceTest {

    @Test
    fun `each fade keeps the length both had until it gets its own`() = runTest {
        val tempDir = Files.createTempDirectory("play-pause-fade-preference-test")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
            )
            val repository = UserPreferencesRepository(dataStore = dataStore, json = Json)
            suspend fun durations() = repository.playPauseFadeDurationsFlow.first()

            assertEquals(PlayPauseFadeDurations(playMs = 500, pauseMs = 500), durations())

            dataStore.edit { it[intPreferencesKey("play_pause_fade_duration_ms")] = 800 }
            assertEquals(PlayPauseFadeDurations(playMs = 800, pauseMs = 800), durations())

            // 0 is the disabled setting, not a missing value.
            repository.setPauseFadeDurationMs(0)
            assertEquals(PlayPauseFadeDurations(playMs = 800, pauseMs = 0), durations())

            repository.setPlayFadeDurationMs(300)
            assertEquals(PlayPauseFadeDurations(playMs = 300, pauseMs = 0), durations())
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
