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
import androidx.glance.layout.RowScope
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
import androidx.media3.common.Player
import com.pixel.player.MainActivity
import com.pixel.player.R
import com.pixel.player.data.model.PlayerInfo

class ControlWidget4x2 : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentPlayerInfo()
            WidgetTheme(playerInfo.themeColors) {
                ControlWidget4x2Content(playerInfo = playerInfo, context = context)
            }
        }
    }

    @Composable
    private fun ControlWidget4x2Content(
        playerInfo: PlayerInfo,
        context: Context
    ) {
        val metrics = controlMetrics(LocalSize.current)
        val colors = playerInfo.getWidgetColors()

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .roundedBackground(colors.surface, 28.dp)
                .padding(metrics.padding)
                .clickable(actionStartActivity<MainActivity>())
        ) {
            if (metrics.isSingleRow) {
                Row(modifier = GlanceModifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                    AlbumArtImage(cover = rememberCover(playerInfo), shape = metrics.coverShape)
                    Spacer(GlanceModifier.width(8.dp))
                    SongText(playerInfo, colors, metrics, context, GlanceModifier.defaultWeight())
                    Spacer(GlanceModifier.width(8.dp))
                    Controls(playerInfo, colors, GlanceModifier) {
                        GlanceModifier.size(width = 44.dp, height = metrics.buttonHeight)
                    }
                }
            } else {
                Column(
                    modifier = GlanceModifier.fillMaxSize(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = GlanceModifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AlbumArtImage(cover = rememberCover(playerInfo), shape = metrics.coverShape)
                        Spacer(GlanceModifier.width(8.dp))
                        SongText(playerInfo, colors, metrics, context, GlanceModifier.defaultWeight())
                    }

                    Spacer(GlanceModifier.defaultWeight())

                    Controls(playerInfo, colors, GlanceModifier.fillMaxWidth()) {
                        GlanceModifier.defaultWeight().height(metrics.buttonHeight)
                    }
                }
            }
        }
    }

    @Composable
    private fun SongText(
        playerInfo: PlayerInfo,
        colors: WidgetColors,
        metrics: ControlMetrics,
        context: Context,
        modifier: GlanceModifier,
    ) {
        Column(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = playerInfo.songTitle.ifEmpty { "PixelPlayer" },
                style = TextStyle(
                    fontSize = if (metrics.titleLines > 1) 16.sp else 14.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.onSurface
                ),
                maxLines = metrics.titleLines
            )
            if (metrics.showArtist) {
                Text(
                    text = playerInfo.artistName.ifEmpty { context.getString(R.string.widget_tap_to_open) },
                    style = TextStyle(
                        fontSize = if (metrics.titleLines > 1) 14.sp else 12.sp,
                        color = colors.artist
                    ),
                    maxLines = 1
                )
            }
        }
    }

    @Composable
    private fun Controls(
        playerInfo: PlayerInfo,
        colors: WidgetColors,
        modifier: GlanceModifier,
        buttonModifier: RowScope.() -> GlanceModifier,
    ) {
        val cornerRadius = 16.dp
        val isPlaying = playerInfo.isPlaying
        val isShuffleEnabled = playerInfo.isShuffleEnabled
        val isRepeating = playerInfo.repeatMode != Player.REPEAT_MODE_OFF

        LeftToRightRow(
            modifier = modifier,
            gap = 6.dp,
            items = listOf(
                {
                    ShuffleButton(
                        modifier = buttonModifier(),
                        backgroundColor = if (isShuffleEnabled) colors.onSurface else colors.prevNextBackground,
                        iconColor = if (isShuffleEnabled) colors.surface else colors.prevNextIcon,
                        cornerRadius = cornerRadius
                    )
                },
                {
                    PreviousButton(
                        modifier = buttonModifier(),
                        backgroundColor = colors.prevNextBackground,
                        iconColor = colors.prevNextIcon,
                        cornerRadius = cornerRadius
                    )
                },
                {
                    PlayPauseButton(
                        modifier = buttonModifier(),
                        isPlaying = isPlaying,
                        backgroundColor = colors.playPauseBackground,
                        iconColor = colors.playPauseIcon,
                        cornerRadius = if (isPlaying) 16.dp else 20.dp
                    )
                },
                {
                    NextButton(
                        modifier = buttonModifier(),
                        backgroundColor = colors.prevNextBackground,
                        iconColor = colors.prevNextIcon,
                        cornerRadius = cornerRadius
                    )
                },
                {
                    RepeatButton(
                        modifier = buttonModifier(),
                        backgroundColor = if (isRepeating) colors.onSurface else colors.prevNextBackground,
                        iconRes = if (playerInfo.repeatMode == Player.REPEAT_MODE_ONE) {
                            R.drawable.rounded_repeat_one_24
                        } else {
                            R.drawable.rounded_repeat_24
                        },
                        iconColor = if (isRepeating) colors.surface else colors.prevNextIcon,
                        cornerRadius = cornerRadius
                    )
                }
            )
        )
    }
}
