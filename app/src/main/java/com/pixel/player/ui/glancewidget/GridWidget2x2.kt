package com.pixel.player.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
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
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import com.pixel.player.MainActivity
import com.pixel.player.data.model.PlayerInfo

class GridWidget2x2 : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentPlayerInfo()
            WidgetTheme(playerInfo.themeColors) {
                GridWidget2x2Content(playerInfo = playerInfo, context = context)
            }
        }
    }

    @Composable
    private fun GridWidget2x2Content(
        playerInfo: PlayerInfo,
        context: Context
    ) {
        val isPlaying = playerInfo.isPlaying
        val colors = playerInfo.getWidgetColors()

        val itemCornerRadius = 16.dp

        val size = LocalSize.current
        val minSide = min(size.width, size.height)
        val dynamicIconSize = minSide * 0.14f
        val dynamicPlayIconSize = minSide * 0.16f

        Box(
            modifier = GlanceModifier
                .fillMaxSize()
                .clickable(actionStartActivity<MainActivity>()),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = GlanceModifier
                    .size(minSide)
                    .roundedBackground(colors.surface, 28.dp)
                    .padding(16.dp)
            ) {
                Column(
                    modifier = GlanceModifier.fillMaxSize()
                ) {
                    Row(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxWidth()
                    ) {
                        AlbumArtImage(cover = rememberCover(playerInfo), shape = gridCoverShape(size))

                        Spacer(GlanceModifier.width(GRID_GAP))

                        PlayPauseButton(
                            modifier = GlanceModifier
                                .defaultWeight()
                                .fillMaxHeight(),
                            isPlaying = isPlaying,
                            backgroundColor = colors.playPauseBackground,
                            iconColor = colors.playPauseIcon,
                            cornerRadius = itemCornerRadius,
                            iconSize = dynamicPlayIconSize
                        )
                    }

                    Spacer(GlanceModifier.height(GRID_GAP))

                    LeftToRightRow(
                        modifier = GlanceModifier
                            .defaultWeight()
                            .fillMaxWidth(),
                        gap = GRID_GAP,
                        items = listOf(
                            {
                                PreviousButton(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .fillMaxHeight(),
                                    backgroundColor = colors.prevNextBackground,
                                    iconColor = colors.prevNextIcon,
                                    cornerRadius = itemCornerRadius,
                                    iconSize = dynamicIconSize
                                )
                            },
                            {
                                NextButton(
                                    modifier = GlanceModifier
                                        .defaultWeight()
                                        .fillMaxHeight(),
                                    backgroundColor = colors.prevNextBackground,
                                    iconColor = colors.prevNextIcon,
                                    cornerRadius = itemCornerRadius,
                                    iconSize = dynamicIconSize
                                )
                            }
                        )
                    )
                }
            }
        }
    }
}
