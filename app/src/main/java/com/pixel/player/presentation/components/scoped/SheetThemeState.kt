package com.pixel.player.presentation.components.scoped

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.ThemePreference
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import com.pixel.player.ui.theme.withAmoledSurfaces

/**
 * Theme state for the player sheet.
 *
 * [albumColorScheme] changes once per song and nothing in it is animated: everything in the player
 * and in the queue uses it, so a scheme that changes on every frame recomposes all of them on every
 * frame. Only large surfaces fade to their new color, see [animatePlayerColorAsState].
 */
@Stable
internal data class SheetThemeState(
    val albumColorScheme: ColorScheme,
    val isPreparingPlayback: Boolean,
    val miniAppearProgress: Animatable<Float, AnimationVector1D>,
    /** Fades to the scheme's primaryContainer. Read it only while drawing. */
    val playerAreaBackground: State<Color>
)

/** [albumColorSchemePair] is null while there are no cover colors to show, see ThemeStateHolder. */
internal fun resolvePlayerSheetTargetScheme(
    isAlbumArtTheme: Boolean,
    albumColorSchemePair: ColorSchemePair?,
    systemColorScheme: ColorScheme,
    isDarkTheme: Boolean,
    isAmoledTheme: Boolean = false,
): ColorScheme {
    val albumScheme = albumColorSchemePair
        ?.takeIf { isAlbumArtTheme }
        ?.let { if (isDarkTheme) it.dark else it.light }
    val themed = (albumScheme ?: systemColorScheme).withPlayerBackgroundFor(isDarkTheme)
    return if (isAmoledTheme) themed.withAmoledSurfaces() else themed
}

/**
 * The player fills the screen with primaryContainer. In a grayscale Material scheme that role is
 * light in the dark theme and dark in the light theme, so a neutral role takes its place. In the
 * light theme that is outlineVariant, because surfaceVariant would hide the player's buttons.
 */
private fun ColorScheme.withPlayerBackgroundFor(isDarkTheme: Boolean): ColorScheme {
    val hasDarkBackground = primaryContainer.luminance() <= onPrimaryContainer.luminance()
    if (hasDarkBackground == isDarkTheme) return this
    return copy(
        primaryContainer = if (isDarkTheme) surfaceVariant else outlineVariant,
        onPrimaryContainer = onSurface
    )
}

@Composable
internal fun rememberSheetThemeState(
    albumColorSchemePair: ColorSchemePair?,
    isDarkTheme: Boolean,
    playerThemePreference: String,
    currentSong: Song?,
    preparingSongId: String?,
    systemColorScheme: ColorScheme,
    isAmoledTheme: Boolean = false
): SheetThemeState {
    val isAlbumArtTheme = playerThemePreference == ThemePreference.ALBUM_ART

    val isPreparingPlayback = remember(preparingSongId, currentSong?.id) {
        preparingSongId != null && preparingSongId == currentSong?.id
    }

    // Remembered so the copies for grayscale and AMOLED keep their identity.
    val albumColorScheme = remember(
        isAlbumArtTheme,
        albumColorSchemePair,
        systemColorScheme,
        isDarkTheme,
        isAmoledTheme
    ) {
        resolvePlayerSheetTargetScheme(
            isAlbumArtTheme = isAlbumArtTheme,
            albumColorSchemePair = albumColorSchemePair,
            systemColorScheme = systemColorScheme,
            isDarkTheme = isDarkTheme,
            isAmoledTheme = isAmoledTheme
        )
    }

    val miniAppearProgress = remember { Animatable(0f) }
    LaunchedEffect(currentSong?.id) {
        if (currentSong == null) {
            miniAppearProgress.snapTo(0f)
        } else if (miniAppearProgress.value < 1f) {
            miniAppearProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing)
            )
        }
    }

    return SheetThemeState(
        albumColorScheme = albumColorScheme,
        isPreparingPlayback = isPreparingPlayback,
        miniAppearProgress = miniAppearProgress,
        playerAreaBackground = animatePlayerColorAsState(albumColorScheme.primaryContainer)
    )
}

/**
 * Fades to [target], a color of the playing song, whenever it changes. The result changes on every
 * frame of the fade, so read it only while drawing.
 *
 * A switch between the light and the dark theme does not fade: the texts on top take their new
 * color at once and could not be read on the old one.
 */
@Composable
internal fun animatePlayerColorAsState(target: Color): State<Color> =
    key(LocalPixelPlayerDarkTheme.current) {
        animateColorAsState(
            targetValue = target,
            animationSpec = spring(stiffness = Spring.StiffnessLow),
            label = "playerColor"
        )
    }
