package com.pixel.player.ui.theme

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.pixel.player.data.preferences.ThemePreset
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ThemePresetColorsTest {

    @Test
    fun `text is readable in every preset and with extreme custom colors`() {
        val customColors = listOf(0x000000, 0xFFFFFF, 0xFFFF00, 0x0000FF, 0x808080)
        val presets = ThemePreset.named.keys + customColors.map(ThemePreset::custom)

        presets.forEach { preset ->
            val pair = checkNotNull(themePresetSchemePair(preset))
            assertTextIsReadable("$preset light", pair.light)
            assertTextIsReadable("$preset dark", pair.dark)
            assertTrue(pair.light.background.luminance() > 0.8f, "$preset light is not light")
            assertTrue(pair.dark.background.luminance() < 0.1f, "$preset dark is not dark")
        }
    }

    @Test
    fun `every named preset has colors of its own`() {
        val primaries = ThemePreset.named.keys.map { checkNotNull(themePresetSchemePair(it)).light.primary }

        assertEquals(primaries.size, primaries.toSet().size)
        assertTrue(LightColorScheme.primary !in primaries)
    }

    @Test
    fun `errors stay red in the gray preset`() {
        val graphite = checkNotNull(themePresetSchemePair(ThemePreset.GRAPHITE))

        assertEquals(graphite.light.primary.red, graphite.light.primary.blue)
        assertEquals(LightColorScheme.error, graphite.light.error)
        assertEquals(DarkColorScheme.error, graphite.dark.error)
    }

    @Test
    fun `default and AMOLED are not generated from a color`() {
        assertNull(themePresetSchemePair(ThemePreset.DEFAULT))
        assertNull(themePresetSchemePair(ThemePreset.AMOLED))
        assertNotNull(themePresetSchemePair(ThemePreset.custom(0x123456)))
    }

    private fun assertTextIsReadable(name: String, scheme: ColorScheme) {
        with(scheme) {
            listOf(
                Triple("onPrimary", onPrimary, primary),
                Triple("onPrimaryContainer", onPrimaryContainer, primaryContainer),
                Triple("onSecondary", onSecondary, secondary),
                Triple("onSecondaryContainer", onSecondaryContainer, secondaryContainer),
                Triple("onTertiary", onTertiary, tertiary),
                Triple("onTertiaryContainer", onTertiaryContainer, tertiaryContainer),
                Triple("onError", onError, error),
                Triple("onErrorContainer", onErrorContainer, errorContainer),
                Triple("onBackground", onBackground, background),
                Triple("onSurface", onSurface, surfaceContainerHighest),
                Triple("onSurfaceVariant", onSurfaceVariant, surfaceContainerHighest),
                Triple("primary on surface", primary, surface),
                Triple("primary on container", primary, surfaceContainer),
                Triple("error on surface", error, surface)
            )
        }.forEach { (role, text, background) ->
            val contrast = contrast(text, background)
            assertTrue(contrast >= 4.5f, "$name: $role has a contrast of $contrast")
        }
    }

    private fun contrast(first: Color, second: Color): Float {
        val lighter = maxOf(first.luminance(), second.luminance())
        val darker = minOf(first.luminance(), second.luminance())
        return (lighter + 0.05f) / (darker + 0.05f)
    }
}
