package com.pixel.player.desktop.theme

import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember

/**
 * Provides [colors] to everything below, as a crossfade whenever they change. Material components
 * get the new colours at once, since theirs are read in composition.
 */
@Composable
fun PlayerTheme(colors: PlayerColors, content: @Composable () -> Unit) {
    val palette = remember { Palette(colors) }
    LaunchedEffect(colors) { palette.fadeTo(colors) }
    val scheme = remember(colors) { colors.toMaterial() }
    val selection = remember(colors) {
        TextSelectionColors(colors[ColorRole.Primary], colors[ColorRole.Primary].copy(alpha = 0.3f))
    }
    MaterialTheme(colorScheme = scheme, typography = MaterialType) {
        CompositionLocalProvider(
            LocalPalette provides palette,
            LocalTextSelectionColors provides selection,
            content = content,
        )
    }
}

private val MaterialType = Typography(
    headlineMedium = Type.Section,
    titleLarge = Type.DialogTitle,
    titleMedium = Type.UpNext,
    bodyLarge = Type.Navigation,
    bodyMedium = Type.Body,
    bodySmall = Type.MenuHint,
    labelLarge = Type.Action,
    labelMedium = Type.Tab,
    labelSmall = Type.Shortcut,
)

private fun PlayerColors.toMaterial(): ColorScheme {
    val base = if (isDark) darkColorScheme() else lightColorScheme()
    return base.copy(
        primary = this[ColorRole.Primary],
        onPrimary = this[ColorRole.OnPrimary],
        primaryContainer = this[ColorRole.Tonal],
        onPrimaryContainer = this[ColorRole.OnTonal],
        secondary = this[ColorRole.StageSub],
        onSecondary = this[ColorRole.Stage],
        secondaryContainer = this[ColorRole.Select],
        onSecondaryContainer = this[ColorRole.Ink],
        tertiary = this[ColorRole.Accent],
        onTertiary = this[ColorRole.OnAccent],
        background = this[ColorRole.Shell],
        onBackground = this[ColorRole.Ink],
        surface = this[ColorRole.Surface],
        onSurface = this[ColorRole.Ink],
        surfaceVariant = this[ColorRole.Raised],
        onSurfaceVariant = this[ColorRole.Text],
        surfaceTint = this[ColorRole.Primary],
        surfaceContainerLowest = this[ColorRole.Surface],
        surfaceContainerLow = this[ColorRole.Shell],
        surfaceContainer = this[ColorRole.Raised],
        surfaceContainerHigh = this[ColorRole.Popup],
        surfaceContainerHighest = this[ColorRole.Popup],
        outline = this[ColorRole.Muted],
        outlineVariant = this[ColorRole.Line],
    )
}
