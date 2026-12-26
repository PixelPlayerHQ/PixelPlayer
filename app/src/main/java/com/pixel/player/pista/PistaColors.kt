package com.pixel.player.pista

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance

private class BaseTones(val page: Color, val card: Color, val chip: Color, val text: Color, val muted: Color)

private fun PistaBase.tones(): BaseTones = when (this) {
    PistaBase.TINTA -> BaseTones(Color(0xFF0E1016), Color(0xFF151821), Color(0xFF262C3B), Color(0xFFF3EFE6), Color(0xFFA5A9B7))
    PistaBase.NEGRO -> BaseTones(Color(0xFF000000), Color(0xFF111111), Color(0xFF262626), Color(0xFFF3EFE6), Color(0xFFA8A8A8))
    PistaBase.NOCHE -> BaseTones(Color(0xFF0B1530), Color(0xFF121F42), Color(0xFF22335F), Color(0xFFEEF2FB), Color(0xFFA6B3D1))
    PistaBase.PAPEL -> BaseTones(Color(0xFFF3EFE6), Color(0xFFFBF9F4), Color(0xFFE2DCCD), Color(0xFF14161D), Color(0xFF5C5F6B))
}

internal val PistaBase.pageColor: Color get() = tones().page
internal val PistaBase.textColor: Color get() = tones().text

internal fun contrast(a: Color, b: Color): Float {
    val high = maxOf(a.luminance(), b.luminance())
    val low = minOf(a.luminance(), b.luminance())
    return (high + 0.05f) / (low + 0.05f)
}

private val InkOnAccent = Color(0xFF120A08)

internal fun onAccent(accent: Color): Color =
    if (contrast(accent, InkOnAccent) >= contrast(accent, Color.White)) InkOnAccent else Color.White

/** Moves [color] towards [target] until it can be read on [background]. */
private fun readable(color: Color, background: Color, target: Color): Color {
    var result = color
    var step = 0f
    while (contrast(result, background) < 4.5f && step < 1f) {
        step += 0.05f
        result = lerp(color, target, step)
    }
    return result
}

/**
 * The app's colors from the chosen accent and page. A page of the wrong lightness gives way to
 * the usual one when the app's light or dark mode was changed elsewhere.
 */
internal fun pistaColorScheme(look: PistaLook, dark: Boolean): ColorScheme {
    val base = when {
        look.base.isDark == dark -> look.base
        dark -> PistaBase.TINTA
        else -> PistaBase.PAPEL
    }
    val t = base.tones()
    val primary = readable(Color(look.accent), t.page, t.text)
    val onPrimary = onAccent(primary)
    val primaryContainer = lerp(t.chip, primary, if (dark) 0.28f else 0.35f)
    val onPrimaryContainer = readable(lerp(t.text, primary, 0.1f), primaryContainer, t.text)
    val secondary = lerp(t.muted, primary, 0.35f).let { readable(it, t.page, t.text) }
    val tertiary = readable(lerp(primary, t.text, 0.45f), t.page, t.text)
    val high = lerp(t.card, t.chip, 0.6f)
    val seed = if (dark) darkColorScheme() else lightColorScheme()
    return seed.copy(
        primary = primary,
        onPrimary = onPrimary,
        primaryContainer = primaryContainer,
        onPrimaryContainer = onPrimaryContainer,
        inversePrimary = lerp(primary, t.page, 0.4f),
        secondary = secondary,
        onSecondary = onAccent(secondary),
        secondaryContainer = t.chip,
        onSecondaryContainer = t.text,
        tertiary = tertiary,
        onTertiary = onAccent(tertiary),
        tertiaryContainer = lerp(t.chip, tertiary, 0.2f),
        onTertiaryContainer = t.text,
        background = t.page,
        onBackground = t.text,
        surface = t.page,
        onSurface = t.text,
        surfaceVariant = t.chip,
        onSurfaceVariant = t.muted,
        surfaceTint = primary,
        inverseSurface = t.text,
        inverseOnSurface = t.page,
        outline = lerp(t.muted, t.page, 0.3f),
        outlineVariant = lerp(t.chip, t.muted, 0.2f),
        surfaceBright = lerp(t.chip, t.text, 0.08f),
        surfaceDim = t.page,
        surfaceContainerLowest = t.page,
        surfaceContainerLow = lerp(t.page, t.card, 0.6f),
        surfaceContainer = t.card,
        surfaceContainerHigh = high,
        surfaceContainerHighest = t.chip,
        primaryFixed = primary,
        primaryFixedDim = lerp(primary, t.page, 0.2f),
        onPrimaryFixed = onPrimary,
        onPrimaryFixedVariant = onPrimary,
        secondaryFixed = t.chip,
        secondaryFixedDim = high,
        onSecondaryFixed = t.text,
        onSecondaryFixedVariant = t.muted,
        tertiaryFixed = tertiary,
        tertiaryFixedDim = lerp(tertiary, t.page, 0.2f),
        onTertiaryFixed = onAccent(tertiary),
        onTertiaryFixedVariant = onAccent(tertiary),
    )
}
