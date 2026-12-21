package com.lostf1sh.pixelplayeross.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.model.PlayerInfo

/**
 * Now-playing pill in the style of the Pixel Weather pill: a fully rounded bar with the artwork
 * in a circle, the title, and a round play/pause button. Two picker entries share it,
 * [PillWidget] (2×1) and [PillWidgetWide] (4×1, adds the artist); both follow the real size.
 */
open class PillWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentState<PlayerInfo>()
            val albumColors = remember(playerInfo.themeColors) { playerInfo.themeColors?.toGlanceColorProviders() }
            if (albumColors != null) {
                GlanceTheme(colors = albumColors) { PillContent(context, playerInfo) }
            } else {
                GlanceTheme { PillContent(context, playerInfo) }
            }
        }
    }
}

class PillWidgetWide : PillWidget()

class PillWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PillWidget()
}

class PillWidgetWideReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = PillWidgetWide()
}

@Composable
private fun PillContent(context: Context, playerInfo: PlayerInfo) {
    val size = LocalSize.current
    val colors = GlanceTheme.colors
    val dimensions = resolvePillDimensions(size.height)
    val pillHeight = dimensions.pillHeight
    val inset = PILL_INSET
    val circle = dimensions.circleSize
    val showArtist = size.width >= WIDE_WIDTH && playerInfo.artistName.isNotEmpty()

    Box(
        modifier = GlanceModifier.fillMaxSize(),
        contentAlignment = Alignment.Center
    ) {
        Row(
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(pillHeight)
                .background(colors.surface)
                .cornerRadius(pillHeight / 2)
                .padding(inset)
                .clickable(openPlayerAction(context)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            AlbumArtImage(
                modifier = GlanceModifier.size(circle),
                bitmapData = playerInfo.albumArtBitmapData,
                albumArtUri = playerInfo.albumArtUri,
                size = circle,
                context = context,
                cornerRadius = circle / 2
            )
            Spacer(GlanceModifier.width(10.dp))
            Column(
                modifier = GlanceModifier.defaultWeight(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = playerInfo.songTitle.ifEmpty { context.getString(R.string.app_name) },
                    style = TextStyle(
                        fontSize = if (showArtist) 15.sp else 14.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.onSurface
                    ),
                    maxLines = 1
                )
                if (showArtist) {
                    Text(
                        text = playerInfo.artistName,
                        style = TextStyle(fontSize = 12.sp, color = colors.onSurfaceVariant),
                        maxLines = 1
                    )
                }
            }
            Spacer(GlanceModifier.width(8.dp))
            PlayPauseButton(
                modifier = GlanceModifier.size(circle),
                isPlaying = playerInfo.isPlaying,
                backgroundColor = colors.primary,
                iconColor = colors.onPrimary,
                cornerRadius = circle / 2
            )
        }
    }
}

internal data class PillDimensions(val pillHeight: Dp, val circleSize: Dp)

/** Clamps launcher-reported heights so degenerate/initial sizes never produce non-positive artwork or button sizes. */
internal fun resolvePillDimensions(availableHeight: Dp): PillDimensions {
    val pillHeight = availableHeight.coerceIn(MIN_PILL_HEIGHT, MAX_PILL_HEIGHT)
    val circleSize = (pillHeight - PILL_INSET * 2).coerceAtLeast(MIN_CIRCLE_SIZE)
    return PillDimensions(pillHeight = pillHeight, circleSize = circleSize)
}

private val PILL_INSET = 6.dp
private val MIN_PILL_HEIGHT = 36.dp
private val MAX_PILL_HEIGHT = 64.dp
private val MIN_CIRCLE_SIZE = 16.dp
private val WIDE_WIDTH = 240.dp
