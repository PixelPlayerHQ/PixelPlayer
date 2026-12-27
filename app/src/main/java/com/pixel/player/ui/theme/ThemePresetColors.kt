package com.pixel.player.ui.theme

import android.content.Context
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import com.pixel.player.data.preferences.ThemePreset
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

/** By seed color. Holds the presets shown so far and the few colors picked while the app runs. */
private val presetSchemes = ConcurrentHashMap<Int, ColorSchemePair>()

/**
 * The colors of a preset with a seed color, null for the default and AMOLED. The first call for a
 * color generates them, so call it off the main thread before anything is drawn with the preset.
 */
internal fun themePresetSchemePair(preset: String): ColorSchemePair? =
    ThemePreset.seedColor(preset)?.let { seed ->
        presetSchemes.getOrPut(seed) {
            val pair = generateColorSchemeFromSeed(Color(seed))
            // A gray seed also turns the error colors gray, but the app needs its warnings red.
            ColorSchemePair(
                light = pair.light.withErrorColorsOf(LightColorScheme),
                dark = pair.dark.withErrorColorsOf(DarkColorScheme)
            )
        }
    }

private fun ColorScheme.withErrorColorsOf(other: ColorScheme): ColorScheme = copy(
    error = other.error,
    onError = other.onError,
    errorContainer = other.errorContainer,
    onErrorContainer = other.onErrorContainer
)

/** Passes a preset on once its colors are generated, so that no frame has to wait for them. */
internal fun Flow<String>.withPresetSchemeReady(): Flow<String> = onEach { preset ->
    if (ThemePreset.seedColor(preset) != null) {
        withContext(Dispatchers.Default) { themePresetSchemePair(preset) }
    }
}

/** What [PixelPlayerTheme] shows for [preset] while no song colors the app. */
internal fun getPresetColorScheme(context: Context, preset: String, darkTheme: Boolean): ColorScheme {
    if (isAmoledThemePreset(preset)) return getAmoledColorScheme(context)
    val pair = themePresetSchemePair(preset) ?: return getDefaultColorScheme(context, darkTheme)
    return if (darkTheme) pair.dark else pair.light
}
