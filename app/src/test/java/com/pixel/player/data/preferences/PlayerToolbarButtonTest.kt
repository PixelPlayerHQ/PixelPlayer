package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.data.preferences.PlayerToolbarButton.EQUALIZER
import com.pixel.player.data.preferences.PlayerToolbarButton.FAVORITE
import com.pixel.player.data.preferences.PlayerToolbarButton.LYRICS
import com.pixel.player.data.preferences.PlayerToolbarButton.QUEUE
import com.pixel.player.data.preferences.PlayerToolbarButton.REPEAT
import com.pixel.player.data.preferences.PlayerToolbarButton.SHUFFLE
import java.nio.file.Files
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlayerToolbarButtonTest {

    @Test
    fun `the sleep timer and equalizer start in the menu`() {
        assertEquals(listOf(SHUFFLE, REPEAT, FAVORITE, LYRICS, QUEUE), PlayerToolbarButton.DEFAULT)
    }

    @Test
    fun `unknown and repeated keys are skipped, and nothing usable means the default`() {
        assertEquals(
            listOf(LYRICS, SHUFFLE),
            PlayerToolbarButton.fromStorageKeys(listOf("lyrics", "karaoke", "shuffle", "lyrics"))
        )
        assertEquals(PlayerToolbarButton.DEFAULT, PlayerToolbarButton.fromStorageKeys(listOf("")))
        assertEquals(PlayerToolbarButton.DEFAULT, PlayerToolbarButton.fromStorageKeys(listOf("karaoke")))
    }

    @Test
    fun `the chosen buttons keep their order until they are reset`() = runTest {
        val tempDir = Files.createTempDirectory("player-toolbar-button-test")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
            )
            val repository = UserPreferencesRepository(dataStore = dataStore, json = Json)
            suspend fun stored() = repository.nowPlayingControlsFlow.first().toolbarButtons

            assertEquals(PlayerToolbarButton.DEFAULT, stored())

            repository.setPlayerToolbarButtons(listOf(EQUALIZER, FAVORITE, SHUFFLE))
            assertEquals(listOf(EQUALIZER, FAVORITE, SHUFFLE), stored())

            repository.resetPlayerToolbarButtons()
            assertEquals(PlayerToolbarButton.DEFAULT, stored())

            // Saved by a newer version with a button this one does not know.
            dataStore.edit { it[stringPreferencesKey("player_toolbar_buttons")] = "queue,karaoke,repeat" }
            assertEquals(listOf(QUEUE, REPEAT), stored())
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }
}
