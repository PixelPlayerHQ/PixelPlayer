package com.pixel.player.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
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
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo

/**
 * Now-playing pill in the style of the Pixel Weather pill: a fully rounded bar with the artwork
 * in a circle where there is room for it, the title, and a round play/pause button. Two picker
 * entries share it, [PillWidget] (2×1) and [PillWidgetWide] (4×1, adds the artist); both follow
 * the real size.
 */
open class PillWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentPlayerInfo()
            WidgetTheme(playerInfo.themeColors) { PillContent(context, playerInfo) }
        }
    }
}

class PillWidgetWide : PillWidget()

class PillWidgetReceiver : PlayerInfoWidgetReceiver(PillWidget())

class PillWidgetWideReceiver : PlayerInfoWidgetReceiver(PillWidgetWide())

@Composable
private fun PillContent(context: Context, playerInfo: PlayerInfo) {
    val size = LocalSize.current
    val colors = GlanceTheme.colors
    val dimensions = resolvePillDimensions(size)
    val pillHeight = dimensions.pillHeight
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
                .roundedBackground(colors.surface, pillHeight / 2)
                .padding(PILL_INSET)
                .clickable(openPlayerAction(context)),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (dimensions.showCover) {
                AlbumArtImage(cover = rememberCover(playerInfo), shape = dimensions.coverShape)
            }
            Spacer(GlanceModifier.width(PILL_COVER_GAP))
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
            Spacer(GlanceModifier.width(PILL_TEXT_GAP))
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

private val WIDE_WIDTH = 240.dp
