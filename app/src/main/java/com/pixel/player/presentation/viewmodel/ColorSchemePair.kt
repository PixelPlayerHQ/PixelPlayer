package com.pixel.player.presentation.viewmodel

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color

/**
 * Equal when all colors are. Material's [ColorScheme] only compares instances, so without this
 * every song of an album would count as a change of colors.
 */
data class ColorSchemePair(
    val light: ColorScheme,
    val dark: ColorScheme
) {
    override fun equals(other: Any?): Boolean =
        this === other ||
            other is ColorSchemePair &&
            light.hasSameColorsAs(other.light) &&
            dark.hasSameColorsAs(other.dark)

    override fun hashCode(): Int = 31 * light.primary.hashCode() + dark.primary.hashCode()
}

private fun ColorScheme.hasSameColorsAs(other: ColorScheme): Boolean =
    this === other || colors() == other.colors()

private fun ColorScheme.colors(): List<Color> = listOf(
    primary, onPrimary, primaryContainer, onPrimaryContainer, inversePrimary,
    secondary, onSecondary, secondaryContainer, onSecondaryContainer,
    tertiary, onTertiary, tertiaryContainer, onTertiaryContainer,
    background, onBackground, surface, onSurface, surfaceVariant, onSurfaceVariant, surfaceTint,
    inverseSurface, inverseOnSurface, error, onError, errorContainer, onErrorContainer,
    outline, outlineVariant, scrim, surfaceBright, surfaceDim,
    surfaceContainer, surfaceContainerHigh, surfaceContainerHighest,
    surfaceContainerLow, surfaceContainerLowest,
    primaryFixed, primaryFixedDim, onPrimaryFixed, onPrimaryFixedVariant,
    secondaryFixed, secondaryFixedDim, onSecondaryFixed, onSecondaryFixedVariant,
    tertiaryFixed, tertiaryFixedDim, onTertiaryFixed, onTertiaryFixedVariant
)
