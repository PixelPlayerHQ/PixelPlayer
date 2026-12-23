package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.mutablePreferencesOf
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import java.nio.file.Files

class BlurPreferencesTest {

    @Test
    fun `defaults allow blur with player expansion blur on and navigation blur off`() {
        val blur = BlurPreferences.from(emptyPreferences())

        assertThat(blur).isEqualTo(BlurPreferences())
        assertThat(blur.playerExpansionBlurActive).isTrue()
        assertThat(blur.navigationBlurActive).isFalse()
        assertThat(blur.playerCoverBackgroundActive).isFalse()
    }

    @Test
    fun `stored disable flag from earlier builds turns every effect off but keeps the toggles`() {
        val blur = BlurPreferences.from(
            mutablePreferencesOf(
                booleanPreferencesKey("disable_blur_all_over") to true,
                booleanPreferencesKey("player_expansion_blur") to true,
                booleanPreferencesKey("navigation_blur_enabled") to true,
                booleanPreferencesKey("player_cover_background") to true,
            )
        )

        assertThat(blur.blurEnabled).isFalse()
        assertThat(blur.playerExpansionBlur).isTrue()
        assertThat(blur.navigationBlur).isTrue()
        assertThat(blur.playerCoverBackground).isTrue()
        assertThat(blur.playerExpansionBlurActive).isFalse()
        assertThat(blur.playerCoverBackgroundActive).isFalse()
        assertThat(blur.navigationBlurActive).isFalse()
    }

    @Test
    fun `blur settings persist and are part of the settings backup`() = runTest {
        val tempDir = Files.createTempDirectory("blur-preferences-test")
        try {
            val dataStore = PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
            )
            val themeRepository = ThemePreferencesRepository(dataStore)
            val userRepository = UserPreferencesRepository(dataStore = dataStore, json = Json)

            themeRepository.setBlurEnabled(false)
            themeRepository.setPlayerExpansionBlur(false)
            themeRepository.setNavigationBlur(true)
            themeRepository.setPlayerCoverBackground(true)

            assertThat(themeRepository.blurPreferencesFlow.first()).isEqualTo(
                BlurPreferences(
                    blurEnabled = false,
                    playerExpansionBlur = false,
                    navigationBlur = true,
                    playerCoverBackground = true
                )
            )
            val backedUp = userRepository.exportPreferencesForBackup().associate { it.key to it.booleanValue }
            assertThat(backedUp).containsAtLeast(
                "disable_blur_all_over", true,
                "player_expansion_blur", false,
                "navigation_blur_enabled", true,
                "player_cover_background", true,
            )
        } finally {
            tempDir.toFile().deleteRecursively()
        }
    }
}
