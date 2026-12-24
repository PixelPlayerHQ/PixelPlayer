package com.pixel.player.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.LocalSize
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.provideContent
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.pixel.player.MainActivity
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo

class BarWidget4x1 : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentPlayerInfo()
            WidgetTheme(playerInfo.themeColors) {
                BarWidget4x1Content(playerInfo = playerInfo, context = context)
            }
        }
    }

    @Composable
    private fun BarWidget4x1Content(
        playerInfo: PlayerInfo,
        context: Context
    ) {
        val title = playerInfo.songTitle.ifEmpty { "PixelPlayer" }
        val artist = playerInfo.artistName.ifEmpty { context.getString(R.string.widget_tap_to_open) }
        val isPlaying = playerInfo.isPlaying
        val metrics = barMetrics(LocalSize.current)
        val colors = playerInfo.getWidgetColors()
        val controlButtonCornerRadius = 16.dp

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .roundedBackground(colors.surface, 28.dp)
                .padding(horizontal = BarMetrics.PADDING, vertical = metrics.verticalPadding)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            Row(
                modifier = GlanceModifier.fillMaxSize(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalAlignment = Alignment.Horizontal.Start
            ) {
                AlbumArtImage(cover = rememberCover(playerInfo), shape = BarMetrics.COVER_SHAPE)

                Spacer(GlanceModifier.width(BarMetrics.TEXT_GAP))

                Column(
                    modifier = GlanceModifier
                        .defaultWeight()
                        .fillMaxHeight(),
                    verticalAlignment = Alignment.Vertical.CenterVertically
                ) {
                    Text(
                        text = title,
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.onSurface
                        ),
                        maxLines = 1
                    )
                    Spacer(GlanceModifier.height(2.dp))
                    Text(
                        text = artist,
                        style = TextStyle(
                            fontSize = 12.sp,
                            color = colors.artist
                        ),
                        maxLines = 1
                    )
                }

                Spacer(GlanceModifier.width(BarMetrics.TEXT_GAP))

                LeftToRightRow(
                    modifier = GlanceModifier,
                    gap = BarMetrics.BUTTON_GAP,
                    items = buildList {
                        if (metrics.showPrevious) {
                            add {
                                PreviousButton(
                                    modifier = GlanceModifier.size(BarMetrics.BUTTON),
                                    backgroundColor = colors.prevNextBackground,
                                    iconColor = colors.prevNextIcon,
                                    cornerRadius = controlButtonCornerRadius
                                )
                            }
                        }
                        add {
                            PlayPauseButton(
                                modifier = GlanceModifier.size(BarMetrics.BUTTON),
                                isPlaying = isPlaying,
                                backgroundColor = colors.playPauseBackground,
                                iconColor = colors.playPauseIcon,
                                cornerRadius = if (isPlaying) 16.dp else 20.dp
                            )
                        }
                        add {
                            NextButton(
                                modifier = GlanceModifier.size(BarMetrics.BUTTON),
                                backgroundColor = colors.prevNextBackground,
                                iconColor = colors.prevNextIcon,
                                cornerRadius = controlButtonCornerRadius
                            )
                        }
                    }
                )
            }
        }
    }
}
