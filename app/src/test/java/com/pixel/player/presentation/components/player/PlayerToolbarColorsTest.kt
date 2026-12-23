package com.pixel.player.presentation.components.player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.preferences.AlbumArtPaletteStyle
import com.pixel.player.ui.theme.generateColorSchemeFromSeed
import org.junit.jupiter.api.Test

class PlayerToolbarColorsTest {

    // Coloured covers only: grayscale palettes go through android.graphics.Color, a stub here.
    private val seeds = listOf(Color(0xFF3366CC), Color(0xFFB3261E), Color(0xFF2E7D32), Color(0xFFE8A54B))

    @Test
    fun `controls that are on stand out from the player and from controls that are off`() {
        forEachScheme { name, colors, background ->
            listOf(colors.primary, colors.secondary, colors.tertiary).forEach { on ->
                assertWithMessage("$name against the player").that(contrast(on.container, background)).isAtLeast(3f)
                assertWithMessage("$name against off").that(contrast(on.container, colors.container)).isAtLeast(3f)
                assertWithMessage("$name icon").that(contrast(on.content, on.container)).isAtLeast(4.5f)
            }
        }
    }

    @Test
    fun `controls that are off keep a visible shape on the player`() {
        forEachScheme { name, colors, background ->
            assertWithMessage(name).that(contrast(colors.container, background)).isAtLeast(1.2f)
        }
    }

    private fun forEachScheme(check: (String, PlayerToolbarColors, Color) -> Unit) {
        listOf(AlbumArtPaletteStyle.TONAL_SPOT, AlbumArtPaletteStyle.VIBRANT).forEach { style ->
            seeds.forEach { seed ->
                val schemes = generateColorSchemeFromSeed(seed, style)
                check("$style $seed light", PlayerToolbarColors(schemes.light), schemes.light.primaryContainer)
                check("$style $seed dark", PlayerToolbarColors(schemes.dark), schemes.dark.primaryContainer)
            }
        }
    }

    private fun contrast(a: Color, b: Color): Float {
        val first = a.luminance() + 0.05f
        val second = b.luminance() + 0.05f
        return maxOf(first, second) / minOf(first, second)
    }
}
