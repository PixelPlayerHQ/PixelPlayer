package com.pixel.player.ui.glancewidget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalContext
import androidx.glance.LocalSize
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ColumnScope
import androidx.glance.layout.Row
import androidx.glance.layout.RowScope
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxHeight
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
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

/** The player in whatever size it is given; [playerWidgetLayout] picks what fits. */
class PixelPlayerGlanceWidget : GlanceAppWidget() {

    override val sizeMode = SizeMode.Exact
    override val stateDefinition = PlayerInfoStateDefinition

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val playerInfo = currentPlayerInfo()
            WidgetTheme(playerInfo.themeColors) { PlayerWidgetContent(playerInfo) }
        }
    }
}

@Composable
private fun PlayerWidgetContent(playerInfo: PlayerInfo) {
    val size = LocalSize.current
    val layout = playerWidgetLayout(size)
    val covers = playerWidgetCovers(size)
    val surfaceRadius = when (layout) {
        PlayerWidgetLayout.BUTTON,
        PlayerWidgetLayout.COLUMN,
        PlayerWidgetLayout.COVER_ROW,
        PlayerWidgetLayout.TEXT_ROW -> 60.dp
        else -> 28.dp
    }
    Box(
        modifier = GlanceModifier
            .fillMaxSize()
            .roundedBackground(GlanceTheme.colors.surface, surfaceRadius)
            .padding(if (layout == PlayerWidgetLayout.STACKED) STACKED_PADDING else PLAYER_WIDGET_PADDING)
            .clickable(actionStartActivity<MainActivity>()),
        contentAlignment = Alignment.Center
    ) {
        when (layout) {
            PlayerWidgetLayout.BUTTON -> PlayPauseControl(
                modifier = GlanceModifier.fillMaxSize(),
                isPlaying = playerInfo.isPlaying,
                iconSize = 36.dp,
                cornerRadius = 30.dp
            )
            PlayerWidgetLayout.COLUMN -> ColumnLayout(playerInfo, covers, columnButtonCount(size.height))
            PlayerWidgetLayout.COVER_ROW -> CoverRowLayout(playerInfo, covers, widgetRowHeight(size.height))
            PlayerWidgetLayout.TEXT_ROW -> TextRowLayout(playerInfo, covers, textRowMetrics(size))
            PlayerWidgetLayout.STACKED -> StackedLayout(playerInfo, covers, stackedMetrics(size).buttonHeight)
            PlayerWidgetLayout.MEDIUM -> MediumLayout(playerInfo, covers, mediumMetrics(size).textLines)
            PlayerWidgetLayout.LARGE -> LargeLayout(playerInfo, covers)
            PlayerWidgetLayout.QUEUE -> QueueLayout(playerInfo, covers, queueMetrics(size))
        }
    }
}

@Composable
private fun ColumnLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, buttonCount: Int) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CurrentCover(playerInfo, covers)
        Spacer(GlanceModifier.height(COLUMN_COVER_GAP))
        Column(modifier = GlanceModifier.defaultWeight().fillMaxWidth().cornerRadius(60.dp)) {
            if (buttonCount >= 3) {
                PreviousControl(columnButton(), iconSize = 26.dp, cornerRadius = 10.dp)
                Spacer(GlanceModifier.height(COLUMN_BUTTON_GAP))
            }
            PlayPauseControl(columnButton(), playerInfo.isPlaying, iconSize = 26.dp, cornerRadius = 10.dp)
            if (buttonCount >= 2) {
                Spacer(GlanceModifier.height(COLUMN_BUTTON_GAP))
                NextControl(columnButton(), iconSize = 26.dp, cornerRadius = 10.dp)
            }
        }
    }
}

private fun ColumnScope.columnButton() = GlanceModifier.defaultWeight().fillMaxWidth()

@Composable
private fun CoverRowLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, height: Dp) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(height).cornerRadius(60.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CurrentCover(playerInfo, covers)
        Spacer(GlanceModifier.width(COVER_ROW_GAP))
        PlayPauseControl(rowButton(), playerInfo.isPlaying, iconSize = 26.dp, cornerRadius = 10.dp)
    }
}

@Composable
private fun TextRowLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, metrics: TextRowMetrics) {
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(metrics.height).cornerRadius(60.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CurrentCover(playerInfo, covers)
        Spacer(GlanceModifier.width(ROW_COVER_GAP))
        Column(modifier = GlanceModifier.defaultWeight()) {
            SongTitle(playerInfo)
            if (playerInfo.artistName.isNotEmpty() && metrics.height >= 40.dp) {
                Text(
                    text = playerInfo.artistName,
                    style = TextStyle(fontSize = 14.sp, color = GlanceTheme.colors.onSurface),
                    maxLines = 1
                )
            }
        }
        Spacer(GlanceModifier.width(ROW_TEXT_GAP))
        val buttonModifier = GlanceModifier.width(ROW_BUTTON_WIDTH).fillMaxHeight()
        LeftToRightRow(
            modifier = GlanceModifier.fillMaxHeight(),
            gap = ROW_BUTTON_GAP,
            items = buildList {
                add { PlayPauseControl(buttonModifier, playerInfo.isPlaying, iconSize = 26.dp, cornerRadius = 10.dp) }
                if (metrics.showNext) {
                    add { NextControl(buttonModifier, iconSize = 26.dp, cornerRadius = 10.dp) }
                }
            }
        )
    }
}

@Composable
private fun StackedLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, buttonHeight: Dp) {
    Column(
        modifier = GlanceModifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CurrentCover(playerInfo, covers)
        Spacer(GlanceModifier.height(STACKED_GAP))
        PlayPauseControl(
            modifier = GlanceModifier.fillMaxWidth().height(buttonHeight),
            isPlaying = playerInfo.isPlaying,
            iconSize = 26.dp,
            cornerRadius = if (playerInfo.isPlaying) 12.dp else 60.dp
        )
        Spacer(GlanceModifier.height(STACKED_GAP))
        LeftToRightRow(
            modifier = GlanceModifier.fillMaxWidth().height(buttonHeight),
            gap = STACKED_GAP,
            items = listOf(
                { PreviousControl(rowButton(), iconSize = 26.dp, cornerRadius = 16.dp) },
                { NextControl(rowButton(), iconSize = 26.dp, cornerRadius = 16.dp) }
            )
        )
    }
}

@Composable
private fun MediumLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, textLines: Int) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurrentCover(playerInfo, covers)
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                SongTitle(playerInfo, maxLines = textLines)
                SongArtist(playerInfo, maxLines = textLines)
            }
        }
        Spacer(GlanceModifier.height(MEDIUM_GAP))
        ThreeControls(playerInfo.isPlaying, GlanceModifier.defaultWeight().fillMaxWidth())
    }
}

@Composable
private fun LargeLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes) {
    val context = LocalContext.current
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurrentCover(playerInfo, covers)
            Spacer(GlanceModifier.width(12.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                SongTitle(playerInfo)
                SongArtist(playerInfo)
            }
            Spacer(GlanceModifier.width(4.dp))
            Image(
                provider = ImageProvider(
                    if (playerInfo.isFavorite) R.drawable.round_favorite_24 else R.drawable.rounded_favorite_24
                ),
                contentDescription = context.getString(R.string.cd_favorite),
                modifier = GlanceModifier
                    .size(48.dp)
                    .clickable(playerAction(PlayerActions.FAVORITE))
                    .padding(12.dp),
                colorFilter = ColorFilter.tint(GlanceTheme.colors.onSurface)
            )
        }
        Spacer(GlanceModifier.height(20.dp))
        ThreeControls(playerInfo.isPlaying, GlanceModifier.defaultWeight().fillMaxWidth())
    }
}

@Composable
private fun QueueLayout(playerInfo: PlayerInfo, covers: WidgetCoverShapes, metrics: QueueMetrics) {
    Column(modifier = GlanceModifier.fillMaxSize()) {
        Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CurrentCover(playerInfo, covers)
            Spacer(GlanceModifier.width(16.dp))
            Column(modifier = GlanceModifier.defaultWeight()) {
                SongTitle(playerInfo, fontSize = 20, maxLines = metrics.titleLines)
                SongArtist(playerInfo, fontSize = 16)
            }
        }
        Spacer(GlanceModifier.height(metrics.controlsGap))
        ThreeControls(
            isPlaying = playerInfo.isPlaying,
            modifier = GlanceModifier.fillMaxWidth().height(metrics.controls),
            gap = 10.dp,
            iconSize = 28.dp
        )
        Spacer(GlanceModifier.defaultWeight())
        Box(modifier = GlanceModifier.fillMaxWidth().padding(horizontal = 30.dp)) {
            Spacer(
                GlanceModifier
                    .fillMaxWidth()
                    .height(QUEUE_DIVIDER_HEIGHT)
                    .background(GlanceTheme.colors.surfaceVariant)
                    .cornerRadius(60.dp)
            )
        }
        Spacer(GlanceModifier.height(QUEUE_DIVIDER_GAP))
        covers.queue?.let { QueueCovers(playerInfo, it) }
    }
}

private const val QUEUE_COVER_COUNT = 4

@Composable
private fun QueueCovers(playerInfo: PlayerInfo, shape: WidgetCoverShape) {
    val songs = playerInfo.queue.take(QUEUE_COVER_COUNT)
    Row(
        modifier = GlanceModifier.fillMaxWidth().height(shape.height),
        verticalAlignment = Alignment.CenterVertically
    ) {
        for (i in 0 until QUEUE_COVER_COUNT) {
            if (i > 0) Spacer(GlanceModifier.width(8.dp))
            Box(modifier = GlanceModifier.defaultWeight(), contentAlignment = Alignment.Center) {
                val song = songs.getOrNull(i)
                if (song != null) {
                    AlbumArtImage(
                        cover = song.albumArtUri?.let(WidgetCover::at),
                        shape = shape,
                        modifier = GlanceModifier.clickable(
                            actionRunCallback<PlayerControlActionCallback>(
                                actionParametersOf(
                                    PlayerActions.key to PlayerActions.PLAY_FROM_QUEUE,
                                    PlayerActions.mediaIdKey to song.mediaId,
                                    PlayerActions.songCopyKey to songs.take(i).count { it.mediaId == song.mediaId }
                                )
                            )
                        )
                    )
                } else {
                    Box(
                        GlanceModifier
                            .size(shape.width, shape.height)
                            .roundedBackground(GlanceTheme.colors.surfaceVariant, shape.cornerRadius)
                    ) {}
                }
            }
        }
    }
}

@Composable
private fun CurrentCover(playerInfo: PlayerInfo, covers: WidgetCoverShapes) {
    covers.current?.let { AlbumArtImage(cover = rememberCover(playerInfo), shape = it) }
}

@Composable
private fun SongTitle(playerInfo: PlayerInfo, fontSize: Int = 16, maxLines: Int = 1) {
    val context = LocalContext.current
    Text(
        text = playerInfo.songTitle.ifEmpty { context.getString(R.string.app_name) },
        style = TextStyle(
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Bold,
            color = GlanceTheme.colors.onSurface
        ),
        maxLines = maxLines
    )
}

@Composable
private fun SongArtist(playerInfo: PlayerInfo, fontSize: Int = 13, maxLines: Int = 1) {
    val context = LocalContext.current
    Text(
        text = playerInfo.artistName.ifEmpty { context.getString(R.string.widget_tap_to_open) },
        style = TextStyle(fontSize = fontSize.sp, color = GlanceTheme.colors.onSurface),
        maxLines = maxLines
    )
}

private fun RowScope.rowButton() = GlanceModifier.defaultWeight().fillMaxHeight()

@Composable
private fun ThreeControls(
    isPlaying: Boolean,
    modifier: GlanceModifier,
    gap: Dp = 8.dp,
    iconSize: Dp = 24.dp,
) {
    LeftToRightRow(
        modifier = modifier,
        gap = gap,
        items = listOf(
            { PreviousControl(rowButton(), iconSize = iconSize, cornerRadius = 60.dp) },
            {
                PlayPauseControl(
                    modifier = rowButton(),
                    isPlaying = isPlaying,
                    iconSize = iconSize,
                    cornerRadius = if (isPlaying) 14.dp else 60.dp
                )
            },
            { NextControl(rowButton(), iconSize = iconSize, cornerRadius = 60.dp) }
        )
    )
}

@Composable
private fun PlayPauseControl(modifier: GlanceModifier, isPlaying: Boolean, iconSize: Dp, cornerRadius: Dp) {
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.PLAY_PAUSE),
        backgroundColor = GlanceTheme.colors.primaryContainer,
        iconColor = GlanceTheme.colors.onPrimaryContainer,
        imageProvider = ImageProvider(if (isPlaying) R.drawable.rounded_pause_24 else R.drawable.rounded_play_arrow_24),
        contentDescription = LocalContext.current.getString(if (isPlaying) R.string.cd_pause else R.string.cd_play),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}

@Composable
private fun NextControl(modifier: GlanceModifier, iconSize: Dp, cornerRadius: Dp) {
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.NEXT),
        backgroundColor = GlanceTheme.colors.secondaryContainer,
        iconColor = GlanceTheme.colors.onSecondaryContainer,
        imageProvider = ImageProvider(R.drawable.rounded_skip_next_24),
        contentDescription = LocalContext.current.getString(R.string.next_track),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}

@Composable
private fun PreviousControl(modifier: GlanceModifier, iconSize: Dp, cornerRadius: Dp) {
    WidgetIconButton(
        modifier = modifier,
        action = playerAction(PlayerActions.PREVIOUS),
        backgroundColor = GlanceTheme.colors.secondaryContainer,
        iconColor = GlanceTheme.colors.onSecondaryContainer,
        imageProvider = ImageProvider(R.drawable.rounded_skip_previous_24),
        contentDescription = LocalContext.current.getString(R.string.previous_track),
        iconSize = iconSize,
        cornerRadius = cornerRadius
    )
}
