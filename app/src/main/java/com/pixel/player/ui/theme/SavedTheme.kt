package com.pixel.player.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.data.preferences.AppThemeMode
import com.pixel.player.data.preferences.ThemePreferencesRepository
import kotlinx.coroutines.flow.combine

/**
 * [PixelPlayerTheme] as chosen in the app's settings, for the activities next to the main one.
 * Shows nothing until the settings are read, so a dark app doesn't open with a white screen.
 */
@Composable
fun SavedPixelPlayerTheme(
    themePreferencesRepository: ThemePreferencesRepository,
    content: @Composable () -> Unit
) {
    val settings by remember(themePreferencesRepository) {
        combine(
            themePreferencesRepository.appThemeModeFlow,
            themePreferencesRepository.themePresetFlow,
            themePreferencesRepository.interfaceAppearanceFlow
        ) { mode, preset, appearance -> Triple(mode, preset, appearance) }
    }.collectAsStateWithLifecycle(initialValue = null)
    val (mode, preset, appearance) = settings ?: return

    PixelPlayerTheme(
        darkTheme = when (mode) {
            AppThemeMode.DARK -> true
            AppThemeMode.LIGHT -> false
            else -> isSystemInDarkTheme()
        },
        themePreset = preset,
        interfaceAppearance = appearance,
        content = content
    )
}
