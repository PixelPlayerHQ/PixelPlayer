package com.pixel.player.presentation.components.scoped

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class SheetThemeStateTest {

    private val systemScheme = lightColorScheme(primary = Color(0xFF336699))
    private val activeAlbumScheme = lightColorScheme(primary = Color(0xFFAA2244))
    private val previousAlbumScheme = lightColorScheme(primary = Color(0xFF228855))

    @Test
    fun amoled_keepsAlbumAccentsAndBlackSurfacesInPlayerSheet() {
        val darkAlbum = darkColorScheme(primary = Color(0xFFFFAA66))
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = true,
            currentSongActiveScheme = darkAlbum,
            lastAlbumScheme = null,
            systemColorScheme = systemScheme,
            isDarkTheme = true,
            isAmoledTheme = true,
        )
        assertThat(resolved.primary).isEqualTo(darkAlbum.primary)
        assertThat(resolved.background).isEqualTo(Color.Black)
        assertThat(resolved.surface).isEqualTo(Color.Black)
    }

    @Test
    fun amoled_withoutArtwork_keepsFallbackAccentsAndBlackSurfaces() {
        val fallback = darkColorScheme(primary = Color(0xFF75CCAA))
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = false,
            currentSongActiveScheme = null,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = fallback,
            isDarkTheme = true,
            isAmoledTheme = true,
        )
        assertThat(resolved.primary).isEqualTo(fallback.primary)
        assertThat(resolved.background).isEqualTo(Color.Black)
    }

    @Test
    fun resolvePlayerSheetTargetScheme_withoutAlbumArt_usesSystemScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = false,
            currentSongActiveScheme = null,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme,
            isDarkTheme = false
        )

        assertThat(resolved).isSameInstanceAs(systemScheme)
    }

    @Test
    fun resolvePlayerSheetTargetScheme_withPendingAlbumPalette_reusesPreviousAlbumScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = true,
            currentSongActiveScheme = null,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme,
            isDarkTheme = false
        )

        assertThat(resolved).isSameInstanceAs(previousAlbumScheme)
    }

    @Test
    fun resolvePlayerSheetTargetScheme_withReadyAlbumPalette_usesCurrentAlbumScheme() {
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = true,
            hasAlbumArt = true,
            currentSongActiveScheme = activeAlbumScheme,
            lastAlbumScheme = previousAlbumScheme,
            systemColorScheme = systemScheme,
            isDarkTheme = false
        )

        assertThat(resolved).isSameInstanceAs(activeAlbumScheme)
    }

    @Test
    fun darkTheme_withGrayscaleSystemColors_keepsThePlayerDark() {
        // The roles of a Material monochrome dark scheme.
        val grayscale = darkColorScheme(
            primary = Color.White,
            onPrimary = Color(0xFF1B1B1B),
            primaryContainer = Color(0xFFD4D4D4),
            onPrimaryContainer = Color.Black,
            surfaceVariant = Color(0xFF474747),
            onSurface = Color(0xFFE2E2E2),
        )
        for (amoled in listOf(false, true)) {
            val resolved = resolvePlayerSheetTargetScheme(
                isAlbumArtTheme = false,
                hasAlbumArt = true,
                currentSongActiveScheme = null,
                lastAlbumScheme = null,
                systemColorScheme = grayscale,
                isDarkTheme = true,
                isAmoledTheme = amoled,
            )
            assertThat(resolved.primaryContainer).isEqualTo(Color(0xFF474747))
            assertThat(resolved.onPrimaryContainer).isEqualTo(Color(0xFFE2E2E2))
        }
    }

    @Test
    fun darkTheme_withADarkBackgroundAlready_keepsTheScheme() {
        val scheme = darkColorScheme()
        val resolved = resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = false,
            hasAlbumArt = true,
            currentSongActiveScheme = null,
            lastAlbumScheme = null,
            systemColorScheme = scheme,
            isDarkTheme = true,
        )
        assertThat(resolved).isSameInstanceAs(scheme)
    }
}
