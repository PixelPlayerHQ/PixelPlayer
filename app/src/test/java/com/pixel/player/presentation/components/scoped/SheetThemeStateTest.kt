package com.pixel.player.presentation.components.scoped

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import org.junit.Test

class SheetThemeStateTest {

    private val systemScheme = lightColorScheme(primary = Color(0xFF336699))
    private val album = ColorSchemePair(
        light = lightColorScheme(primary = Color(0xFFAA2244)),
        dark = darkColorScheme(primary = Color(0xFFFFAA66))
    )

    // The roles of Material's monochrome schemes, which Android uses for grayscale system colors.
    private val grayscaleDark = darkColorScheme(
        primary = Color.White,
        onPrimary = Color(0xFF1B1B1B),
        primaryContainer = Color(0xFFD4D4D4),
        onPrimaryContainer = Color.Black,
        surfaceVariant = Color(0xFF474747),
        onSurface = Color(0xFFE2E2E2),
    )
    private val grayscaleLight = lightColorScheme(
        primary = Color.Black,
        onPrimary = Color(0xFFE2E2E2),
        primaryContainer = Color(0xFF3B3B3B),
        onPrimaryContainer = Color.White,
        outlineVariant = Color(0xFFC6C6C6),
        onSurface = Color(0xFF1B1B1B),
    )

    @Test
    fun amoled_keepsAlbumAccentsAndBlackSurfacesInPlayerSheet() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            albumColorSchemePair = album,
            systemColorScheme = systemScheme,
            isDarkTheme = true,
            isAmoledTheme = true,
        )
        assertThat(resolved.primary).isEqualTo(album.dark.primary)
        assertThat(resolved.background).isEqualTo(Color.Black)
        assertThat(resolved.surface).isEqualTo(Color.Black)
    }

    @Test
    fun amoled_withoutArtwork_keepsFallbackAccentsAndBlackSurfaces() {
        val fallback = darkColorScheme(primary = Color(0xFF75CCAA))
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            albumColorSchemePair = null,
            systemColorScheme = fallback,
            isDarkTheme = true,
            isAmoledTheme = true,
        )
        assertThat(resolved.primary).isEqualTo(fallback.primary)
        assertThat(resolved.background).isEqualTo(Color.Black)
    }

    @Test
    fun withoutAlbumColors_usesTheSystemScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            albumColorSchemePair = null,
            systemColorScheme = systemScheme,
            isDarkTheme = false
        )

        assertThat(resolved).isSameInstanceAs(systemScheme)
    }

    @Test
    fun albumColors_followTheLightAndDarkTheme() {
        for (isDark in listOf(false, true)) {
            val resolved = resolvePlayerSheetTargetScheme(
                isAlbumArtTheme = true,
                albumColorSchemePair = album,
                systemColorScheme = systemScheme,
                isDarkTheme = isDark
            )

            assertThat(resolved).isSameInstanceAs(if (isDark) album.dark else album.light)
        }
    }

    @Test
    fun darkTheme_withGrayscaleSystemColors_keepsThePlayerDark() {
        for (amoled in listOf(false, true)) {
            val resolved = resolvePlayerSheetTargetScheme(
                isAlbumArtTheme = false,
                albumColorSchemePair = null,
                systemColorScheme = grayscaleDark,
                isDarkTheme = true,
                isAmoledTheme = amoled,
            )
            assertThat(resolved.primaryContainer).isEqualTo(Color(0xFF474747))
            assertThat(resolved.onPrimaryContainer).isEqualTo(Color(0xFFE2E2E2))
        }
    }

    @Test
    fun lightTheme_withGrayscaleSystemColors_keepsThePlayerLight() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = false,
            albumColorSchemePair = null,
            systemColorScheme = grayscaleLight,
            isDarkTheme = false,
        )

        assertThat(resolved.primaryContainer).isEqualTo(Color(0xFFC6C6C6))
        assertThat(resolved.onPrimaryContainer).isEqualTo(Color(0xFF1B1B1B))
    }

    @Test
    fun darkTheme_withADarkBackgroundAlready_keepsTheScheme() {
        val scheme = darkColorScheme()
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = false,
            albumColorSchemePair = null,
            systemColorScheme = scheme,
            isDarkTheme = true,
        )
        assertThat(resolved).isSameInstanceAs(scheme)
    }
}
