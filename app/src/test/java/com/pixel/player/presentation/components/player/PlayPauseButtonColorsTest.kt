package com.pixel.player.presentation.components.player

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlayPauseButtonColorsTest {

    // Grayscale covers are converted with android.graphics.Color, which is a stub on the JVM, so
    // the palettes are spelled out here.
    private fun scheme(tertiaryFixedDim: Color, tertiary: Color): ColorScheme = lightColorScheme(
        primary = Color.Black,
        onPrimary = Color.White,
        tertiaryFixedDim = tertiaryFixedDim,
        onTertiaryFixed = Color(0xFF111111),
        tertiary = tertiary,
        onTertiary = Color(0xFFEEEEEE)
    )

    @Test
    fun `keeps the fixed colour while it stands out from the background`() {
        val colors = playPauseButtonColors(
            scheme(tertiaryFixedDim = Color(0xFFD6BEE4), tertiary = Color(0xFF6B587A)),
            background = Color(0xFF2B4678)
        )

        assertThat(colors).isEqualTo(TransportButtonColors(Color(0xFFD6BEE4), Color(0xFF111111)))
    }

    @Test
    fun `uses tertiary when the fixed colour matches a gray background`() {
        val colors = playPauseButtonColors(
            scheme(tertiaryFixedDim = Color(0xFFCCCCCC), tertiary = Color(0xFF5F5F5F)),
            background = Color(0xFFCFCFCF)
        )

        assertThat(colors).isEqualTo(TransportButtonColors(Color(0xFF5F5F5F), Color(0xFFEEEEEE)))
    }

    @Test
    fun `falls back to primary when both tertiary colours match the background`() {
        val colors = playPauseButtonColors(
            scheme(tertiaryFixedDim = Color(0xFFCCCCCC), tertiary = Color(0xFFD0D0D0)),
            background = Color(0xFFCFCFCF)
        )

        assertThat(colors).isEqualTo(TransportButtonColors(Color.Black, Color.White))
    }
}
