package com.pixel.player.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pixel.player.R
import com.pixel.player.data.preferences.AlbumCardStyle
import com.pixel.player.presentation.viewmodel.ColorSchemePair
import com.pixel.player.ui.theme.LocalPixelPlayerDarkTheme
import kotlin.math.ceil
import kotlinx.coroutines.flow.StateFlow

/**
 * The colors of an album card: the app's until those of its cover are made, which it then fades
 * into. Read them while drawing only, so the fade doesn't recompose the card.
 */
@Stable
internal class AlbumCardColors(
    private val app: ColorScheme,
    private val cover: ColorScheme,
    private val coverShare: State<Float>
) {
    val container: Color get() = mix(app.primaryContainer, cover.primaryContainer)
    val content: Color get() = mix(app.onPrimaryContainer, cover.onPrimaryContainer)

    private fun mix(appColor: Color, coverColor: Color): Color = when (val share = coverShare.value) {
        0f -> appColor
        1f -> coverColor
        else -> lerp(appColor, coverColor, share)
    }
}

@Composable
internal fun rememberAlbumCardColors(coverColors: StateFlow<ColorSchemePair?>): AlbumCardColors {
    val pair by coverColors.collectAsStateWithLifecycle()
    val isDark = LocalPixelPlayerDarkTheme.current
    val app = MaterialTheme.colorScheme
    // Starts at its target, so a card whose colors are known already has them at once.
    val coverShare = animateFloatAsState(
        targetValue = if (pair == null) 0f else 1f,
        animationSpec = tween(durationMillis = 200),
        label = "albumCardColors"
    )
    return remember(pair, isDark, app, coverShare) {
        AlbumCardColors(
            app = app,
            cover = pair?.let { if (isDark) it.dark else it.light } ?: app,
            coverShare = coverShare
        )
    }
}

internal fun Modifier.albumCardBackground(colors: AlbumCardColors, shape: Shape): Modifier = drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    onDrawBehind { drawOutline(outline, colors.container) }
}

/** Lets the artwork run out into the card's color, downwards or towards the title beside it. */
internal fun Modifier.albumArtworkFade(colors: AlbumCardColors, shape: Shape, downwards: Boolean): Modifier =
    drawWithCache {
        val outline = shape.createOutline(size, layoutDirection, this)
        val stops = listOf(Color.Transparent, colors.container)
        val brush = when {
            downwards -> Brush.verticalGradient(stops)
            layoutDirection == LayoutDirection.Rtl -> Brush.horizontalGradient(stops.asReversed())
            else -> Brush.horizontalGradient(stops)
        }
        onDrawBehind { drawOutline(outline, brush) }
    }

@get:StringRes
internal val AlbumCardStyle.labelRes: Int
    get() = when (this) {
        AlbumCardStyle.FADE -> R.string.album_card_style_fade
        AlbumCardStyle.CLEAN -> R.string.album_card_style_clean
        AlbumCardStyle.COVER_ONLY -> R.string.album_card_style_cover_only
    }

@get:StringRes
internal val AlbumCardStyle.descriptionRes: Int
    get() = when (this) {
        AlbumCardStyle.FADE -> R.string.album_card_style_fade_desc
        AlbumCardStyle.CLEAN -> R.string.album_card_style_clean_desc
        AlbumCardStyle.COVER_ONLY -> R.string.album_card_style_cover_only_desc
    }

/** Width to height of the cover on an album card in the grid, loaded or not. */
internal val AlbumCardStyle.coverAspectRatio: Float
    get() = if (this == AlbumCardStyle.FADE) 3f / 2f else 1f

/** Height of an album row, loaded or not: its paddings, the title and two lines under it. */
@Composable
internal fun albumRowHeight(): Dp {
    val details = MaterialTheme.typography.bodySmall
    return with(LocalDensity.current) {
        // The titles have several styles, all shown at 22 sp with lines of up to 32 sp.
        24.dp + lineHeight(22.sp, 32.sp) + lineHeight(details.fontSize, details.lineHeight) * 2
    }.coerceAtLeast(88.dp)
}

/** Height of the texts under the artwork of an album card in the grid, loaded or not. */
@Composable
internal fun albumCardTextHeight(): Dp {
    val title = MaterialTheme.typography.titleMedium
    val details = MaterialTheme.typography.bodySmall
    return with(LocalDensity.current) {
        24.dp + lineHeight(title.fontSize, title.lineHeight) + lineHeight(details.fontSize, details.lineHeight) * 2
    }.coerceAtLeast(84.dp)
}

/**
 * The height of one line of text. Android enlarges small sizes more than large ones, and Compose
 * keeps the ratio of line to font size, so a line grows with its font and not like
 * `lineHeight.toDp()`.
 */
private fun Density.lineHeight(fontSize: TextUnit, lineHeight: TextUnit): Dp =
    ceil(fontSize.toPx() * (lineHeight.value / fontSize.value)).toDp()
