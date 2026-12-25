package com.pixel.player.ui.glancewidget

import android.content.Context
import android.graphics.Bitmap
import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.glance.ColorFilter
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.action.Action
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.unit.ColorProvider
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo
import com.pixel.player.utils.AppLocaleManager

/** The current song's cover, for [AlbumArtImage]. */
@Composable
internal fun rememberCover(playerInfo: PlayerInfo): WidgetCover? =
    remember(playerInfo.albumArt) { playerInfo.albumArt?.let(WidgetCover::of) }

@Composable
internal fun AlbumArtImage(
    cover: WidgetCover?,
    shape: WidgetCoverShape,
    modifier: GlanceModifier = GlanceModifier,
) {
    val context = LocalContext.current
    val bitmap = cover?.let { rememberCoverBitmap(context, it, shape) }
    val sizedModifier = modifier.size(shape.width, shape.height)
    if (bitmap != null) {
        Image(
            provider = ImageProvider(bitmap),
            contentDescription = context.getString(R.string.widget_album_art),
            modifier = sizedModifier.cornerRadius(shape.cornerRadius),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = sizedModifier.roundedBackground(GlanceTheme.colors.surfaceVariant, shape.cornerRadius),
            contentAlignment = Alignment.Center
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_music_placeholder),
                contentDescription = context.getString(R.string.widget_album_art_placeholder),
                modifier = GlanceModifier.size(min(shape.width, shape.height) * 0.6f),
                contentScale = ContentScale.Fit,
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurfaceVariant)
            )
        }
    }
}

/**
 * The covers of an update are normally loaded before the widgets are drawn. After a restart of the
 * process, in a new size or when loading takes long, they come in here.
 */
@Composable
private fun rememberCoverBitmap(context: Context, cover: WidgetCover, shape: WidgetCoverShape): Bitmap? {
    val request = widgetCoverRequest(cover, shape, context.resources.displayMetrics.density)
    // Kept while the same cover loads in another size, but never for another song.
    val bitmap = remember(cover.id) { mutableStateOf(WidgetCovers.cached(request)) }
    LaunchedEffect(request.key) {
        WidgetCovers.load(context, request)?.let { bitmap.value = it }
    }
    return bitmap.value
}

/** Android 11 ignores [cornerRadius]; a tinted shape takes its place there. */
internal fun GlanceModifier.roundedBackground(color: ColorProvider, radius: Dp): GlanceModifier =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        background(color).cornerRadius(radius)
    } else {
        background(ImageProvider(shapeWithRadius(radius)), colorFilter = ColorFilter.tint(color))
    }

private fun shapeWithRadius(radius: Dp): Int = when {
    radius < 13.dp -> R.drawable.widget_shape_10
    radius < 20.dp -> R.drawable.widget_shape_16
    radius in 26.dp..29.dp -> R.drawable.widget_shape_28
    else -> R.drawable.widget_shape_pill
}

/**
 * Lays [items] out from left to right in every language, like the playback buttons in the app. The
 * launcher mirrors rows when the device language, not the app's, runs from right to left.
 */
@Composable
internal fun LeftToRightRow(
    modifier: GlanceModifier,
    gap: Dp,
    items: List<@Composable RowScope.() -> Unit>,
) {
    val context = LocalContext.current
    val isMirrored = remember { AppLocaleManager.isDeviceRightToLeft(context) }
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        (if (isMirrored) items.asReversed() else items).forEachIndexed { index, item ->
            if (index > 0) Spacer(GlanceModifier.width(gap))
            item()
        }
    }
}

@Composable
fun WidgetIconButton(
    modifier: GlanceModifier,
    action: Action,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    imageProvider: ImageProvider,
    contentDescription: String,
    iconSize: Dp = 20.dp,
    cornerRadius: Dp
) {
    Box(
        modifier = modifier
            .roundedBackground(backgroundColor, cornerRadius)
            .clickable(action),
        contentAlignment = Alignment.Center
    ) {
        Image(
            provider = imageProvider,
            contentDescription = contentDescription,
            modifier = GlanceModifier.size(iconSize),
            colorFilter = ColorFilter.tint(iconColor)
        )
    }
}

/** The tap on a button that sends one of [PlayerActions] to the player. */
internal fun playerAction(action: String): Action =
    actionRunCallback<PlayerControlActionCallback>(actionParametersOf(PlayerActions.key to action))

@Composable
fun PreviousButton(
    modifier: GlanceModifier,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    cornerRadius: Dp,
    iconSize: Dp = 20.dp
) {
    val context = LocalContext.current
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.PREVIOUS),
        backgroundColor = backgroundColor,
        iconColor = iconColor,
        imageProvider = ImageProvider(R.drawable.rounded_skip_previous_filled_24),
        contentDescription = context.getString(R.string.previous_track),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}

@Composable
fun NextButton(
    modifier: GlanceModifier,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    cornerRadius: Dp,
    iconSize: Dp = 20.dp
) {
    val context = LocalContext.current
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.NEXT),
        backgroundColor = backgroundColor,
        iconColor = iconColor,
        imageProvider = ImageProvider(R.drawable.rounded_skip_next_filled_24),
        contentDescription = context.getString(R.string.next_track),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}

@Composable
fun PlayPauseButton(
    modifier: GlanceModifier,
    isPlaying: Boolean,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    cornerRadius: Dp,
    iconSize: Dp = 22.dp
) {
    val context = LocalContext.current
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.PLAY_PAUSE),
        backgroundColor = backgroundColor,
        iconColor = iconColor,
        imageProvider = ImageProvider(
            if (isPlaying) R.drawable.rounded_pause_filled_24
            else R.drawable.rounded_play_arrow_filled_24
        ),
        contentDescription = context.getString(
            if (isPlaying) R.string.cd_pause else R.string.cd_play
        ),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}

@Composable
fun ShuffleButton(
    modifier: GlanceModifier,
    backgroundColor: ColorProvider,
    iconColor: ColorProvider,
    cornerRadius: Dp
) {
    val context = LocalContext.current
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.SHUFFLE),
        backgroundColor = backgroundColor,
        iconColor = iconColor,
        imageProvider = ImageProvider(R.drawable.rounded_shuffle_24),
        contentDescription = context.getString(R.string.shortcut_shuffle_short),
        cornerRadius = cornerRadius
    )
}

@Composable
fun RepeatButton(
    modifier: GlanceModifier,
    backgroundColor: ColorProvider,
    iconRes: Int,
    iconColor: ColorProvider,
    cornerRadius: Dp
) {
    val context = LocalContext.current
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.REPEAT),
        backgroundColor = backgroundColor,
        iconColor = iconColor,
        imageProvider = ImageProvider(iconRes),
        contentDescription = context.getString(R.string.cd_repeat),
        cornerRadius = cornerRadius
    )
}
