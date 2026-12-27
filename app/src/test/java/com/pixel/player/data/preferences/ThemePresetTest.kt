package com.pixel.player.data.preferences

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path

class ThemePresetTest {

    @Test
    fun `known presets are kept`() {
        (ThemePreset.named.keys + ThemePreset.DEFAULT + ThemePreset.AMOLED + "custom:12ABef").forEach {
            assertEquals(it, ThemePreset.sanitize(it))
        }
    }

    @Test
    fun `unknown presets and broken custom colors fall back to the default`() {
        listOf(
            null, "", "Ocean", "custom", "custom:", "custom:12345", "custom:1234567", "custom:12345G",
            "custom:-12345", "custom:+12345", "custom:#12345"
        ).forEach {
            assertEquals(ThemePreset.DEFAULT, ThemePreset.sanitize(it), "sanitize($it)")
            assertNull(ThemePreset.seedColor(it), "seedColor($it)")
        }
    }

    @Test
    fun `a custom color survives the way through its text form as an opaque color`() {
        assertEquals(0xFF00000A.toInt(), ThemePreset.customColor(ThemePreset.custom(0xFF00000A.toInt())))
        assertEquals(0xFFFEDCBA.toInt(), ThemePreset.customColor(ThemePreset.custom(0x00FEDCBA)))
    }

    @Test
    fun `the custom color is remembered while another preset is in use`(@TempDir tempDir: Path) = runTest {
        val repository = ThemePreferencesRepository(
            PreferenceDataStoreFactory.create(
                scope = backgroundScope,
                produceFile = { tempDir.resolve("settings.preferences_pb").toFile() }
            )
        )
        assertEquals(ThemePreset.DEFAULT, repository.themePresetFlow.first())
        assertNull(repository.customThemeColorFlow.first())

        val custom = ThemePreset.custom(0x336699)
        repository.setThemePreset(custom)
        assertEquals(custom, repository.themePresetFlow.first())

        repository.setThemePreset(ThemePreset.ROSE)
        assertEquals(ThemePreset.ROSE, repository.themePresetFlow.first())
        assertEquals(0xFF336699.toInt(), repository.customThemeColorFlow.first())
    }
}
