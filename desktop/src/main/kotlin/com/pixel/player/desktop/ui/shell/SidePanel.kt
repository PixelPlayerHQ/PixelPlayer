package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.PhotoColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.CoverPlace
import com.pixel.player.desktop.ui.components.FadingCover
import com.pixel.player.desktop.ui.components.FittingRow
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Passage
import com.pixel.player.desktop.ui.components.PlayingText
import com.pixel.player.desktop.ui.components.SwapMotion
import com.pixel.player.desktop.ui.components.SwapParts
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.isMirrored
import com.pixel.player.desktop.ui.components.lerp
import com.pixel.player.desktop.ui.components.rememberSongDirection
import com.pixel.player.desktop.ui.components.rememberTooltipObstacle
import com.pixel.player.desktop.ui.components.veiled
import com.pixel.player.desktop.ui.lyrics.LyricsStyle
import com.pixel.player.desktop.ui.lyrics.LyricsView
import com.pixel.player.desktop.ui.lyrics.rememberLyrics
import com.pixel.player.desktop.ui.queue.QueueList
import com.pixel.player.desktop.ui.queue.QueueSizes
import com.pixel.player.desktop.ui.queue.UpNextHeader
import com.pixel.player.desktop.ui.queue.rememberIsRound
import kotlin.math.roundToInt

/** The queue under the cover of the playing song, or its lyrics under a small header. The cover moves between the two. */
@Composable
fun SidePanel(app: AppState, tab: PanelTab, modifier: Modifier = Modifier) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val playback by app.player.state.collectAsState()
    val track = playback.current
    val reading = remember { AnimatedFloat(if (tab == PanelTab.Lyrics) 1f else 0f) }
    LaunchedEffect(tab) { reading.animateTo(if (tab == PanelTab.Lyrics) 1f else 0f, Motion.move(190)) }
    Box(modifier.clip(RoundedCornerShape(metrics.corner)).drawBehind { drawRect(palette[ColorRole.Dock]) }) {
        PanelArt(app, track, reading, rememberSongDirection(playback))
        val dock = ColorRole.Dock.producer()
        // The names lie on the picture. What is below them is large and lies on the plain panel.
        SwapParts(tab, { _, to -> if (to == PanelTab.Lyrics) ToLyrics else ToQueue }, Modifier.fillMaxSize()) { shown, light, lightAlone ->
            val names = Modifier.graphicsLayer { alpha = light() }
            Column(Modifier.fillMaxSize()) {
                when (shown) {
                    PanelTab.Queue -> {
                        Box(names) { QueueHeader(app, track) }
                        val isNarrow = metrics.isNarrowPanel
                        UpNextHeader(
                            app,
                            Type.UpNext,
                            names
                                .fillMaxWidth()
                                .height(if (isNarrow) 41.dp else 48.dp)
                                .padding(start = if (isNarrow) 16.dp else 20.dp, end = 14.dp),
                        )
                        QueueList(app, queueSizes(metrics), Modifier.weight(1f).veiled(dock, light = lightAlone).padding(horizontal = 10.dp))
                    }
                    PanelTab.Lyrics -> {
                        Box(names) { LyricsHeader(app, track) }
                        LyricsView(app, rememberLyrics(app, track), LyricsStyle.Panel, Modifier.weight(1f).fillMaxWidth().veiled(dock, light = lightAlone))
                    }
                }
            }
        }
        PanelTools(app, tab) { 1f - reading.value }
    }
}

/** From the queue to the lyrics, and back. */
internal val ToLyrics = panelMotion(8.dp)
internal val ToQueue = panelMotion((-8).dp)

private fun panelMotion(from: Dp) = SwapMotion(
    Passage(move = { Motion.fade(75) }, fade = { Motion.fade(75) }),
    Passage(x = from, move = { Motion.enter(110, after = 70) }, fade = { Motion.fade(110, after = 70) }),
)

/** The cover of the playing song: at the top of the queue, and small beside the title over the lyrics. */
@Composable
private fun PanelArt(app: AppState, track: Track?, reading: AnimatedFloat, direction: Int) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val cover = track?.let(app::coverOf)
    val isRound = rememberIsRound(app, cover)
    val height = metrics.queueHeader
    val isMirrored = LocalLayoutDirection.current.isMirrored
    FadingCover(
        cover,
        metrics.panel,
        Modifier.fillMaxSize().drawWithCache {
            val dock = palette[ColorRole.Dock]
            val blend = Brush.verticalGradient(
                0.40f to dock.copy(alpha = 0f),
                0.54f to dock.copy(alpha = 0.16f),
                0.80f to dock.copy(alpha = 0.93f),
                0.98f to dock,
                endY = height.toPx(),
            )
            onDrawWithContent {
                drawContent()
                if (reading.value < 1f) drawRect(blend, size = size.copy(height = height.toPx()), alpha = 1f - reading.value)
            }
        },
        direction,
    ) { size ->
        val side = (height * 0.88f).toPx()
        val queue = if (isRound) {
            CoverPlace(Rect(Offset((size.width - side) / 2, (metrics.panel * 0.06f).toPx()), Size(side, side)), side / 2)
        } else {
            CoverPlace(Rect(0f, 0f, size.width, height.toPx()), 0f, PanelCrop)
        }
        val small = 54.dp.toPx()
        val left = if (isMirrored) size.width - 18.dp.toPx() - small else 18.dp.toPx()
        val lyrics = CoverPlace(Rect(Offset(left, 68.dp.toPx()), Size(small, small)), if (isRound) small / 2 else 12.dp.toPx())
        lerp(queue, lyrics, reading.value)
    }
}

/** In whole dp, so that the rows below it start on one too. */
private val WindowMetrics.queueHeader get() = (panel * 0.98f).coerceAtMost(contentHeight * 0.44f).value.roundToInt().dp

private val WindowMetrics.isNarrowPanel get() = panel <= 268.dp

private fun queueSizes(metrics: WindowMetrics): QueueSizes {
    val isNarrow = metrics.isNarrowPanel
    return QueueSizes(
        ground = ColorRole.Dock,
        row = if (metrics.isWide) 60.dp else if (isNarrow && !metrics.isVeryShort) 49.dp else 52.dp,
        rowRadius = 12.dp,
        rowStart = if (isNarrow) 6.dp else 10.dp,
        rowEnd = 6.dp,
        rowGap = if (isNarrow) 6.dp else 9.dp,
        art = if (metrics.isWide) 43.dp else if (isNarrow) 33.dp else 38.dp,
        artRadius = 7.dp,
        artGap = if (isNarrow) 8.dp else 11.dp,
        title = if (metrics.isWide) Type.QueueItem.copy(fontSize = 15.sp) else Type.QueueItem,
        artist = Type.QueueArtist,
        time = if (isNarrow) null else Type.SmallTime,
    )
}

@Composable
private fun QueueHeader(app: AppState, track: Track?) {
    val metrics = LocalMetrics.current
    Box(Modifier.fillMaxWidth().height(metrics.queueHeader)) {
        val isNarrow = metrics.isNarrowPanel
        PanelTitle(
            app,
            track,
            title = Type.QueueTitle.copy(fontSize = (metrics.panel.value * 0.076f).coerceIn(20f, 28f).sp),
            artistSize = if (isNarrow) 13.dp else 15.dp,
            Modifier
                .align(Alignment.BottomStart)
                .padding(
                    start = if (isNarrow) 15.dp else 20.dp,
                    end = 15.dp,
                    bottom = if (metrics.isWide) 17.dp else if (isNarrow) 2.dp else 12.dp,
                ),
        )
    }
}

private val PanelCrop = BiasAlignment(0f, -0.2f)

@Composable
private fun LyricsHeader(app: AppState, track: Track?) {
    val metrics = LocalMetrics.current
    Box(Modifier.fillMaxWidth().height(136.dp)) {
        PanelTitle(
            app,
            track,
            title = Type.FooterTitle,
            artistSize = if (metrics.isNarrowPanel) 13.dp else 15.dp,
            Modifier.align(Alignment.BottomStart).padding(start = 84.dp, end = 15.dp, bottom = 14.dp).height(54.dp),
        )
    }
}

/** The tabs and the close button, on the plain panel or as far as [overPhoto] says over the cover. */
@Composable
private fun PanelTools(app: AppState, tab: PanelTab, overPhoto: () -> Float) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val isNarrow = metrics.isNarrowPanel
    val shade = ColorProducer { palette[ColorRole.Ink].copy(alpha = SHADE_ALPHA) }
    val ink = ColorRole.Ink.producer()
    val inset = if (isNarrow) 10.dp else 15.dp
    FittingRow(
        steps = 1,
        Modifier.fillMaxWidth().padding(start = inset, end = inset, top = if (isNarrow) 10.dp else 14.dp),
        Arrangement.SpaceBetween,
    ) { shrunk ->
        Tabs(
            PanelTabs,
            tab,
            app::showPanel,
            rememberTooltipObstacle().modifier.weight(1f, fill = false).padding(end = 4.dp),
            overPhoto = overPhoto,
            padding = if (shrunk > 0) 8.dp else if (isNarrow) 12.dp else 16.dp,
            quietFill = shade,
            quietColor = ink,
        )
        IconButton(
            Glyph.Close,
            Strings.ClosePanel,
            app::togglePanel,
            rememberTooltipObstacle().modifier,
            size = DpSize(32.dp, 32.dp),
            iconSize = 18.dp,
            color = { lerp(ink(), PhotoColors.OnQuiet, overPhoto()) },
            fill = { lerp(shade(), PhotoColors.Quiet, overPhoto()) },
        )
    }
}

private val PanelTabs get() = listOf(PanelTab.Queue to Strings.Queue, PanelTab.Lyrics to Strings.LyricsTab)
private const val SHADE_ALPHA = 0.08f

@Composable
private fun PanelTitle(app: AppState, track: Track?, title: TextStyle, artistSize: Dp, modifier: Modifier) {
    val palette = LocalPalette.current
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val playback by app.player.state.collectAsState()
        Box(Modifier.weight(1f)) {
            if (track != null) {
                PlayingText(
                    playback, app.clock, title, Type.FooterArtist.copy(fontSize = artistSize.value.sp),
                    ColorRole.Ink.producer(), ColorRole.Text.producer(), rank = 1,
                )
            }
        }
        IconButton(
            Glyph.Expand,
            Strings.NowPlaying,
            app::openNowPlaying,
            iconSize = 21.dp,
            color = ColorRole.Ink.producer(),
            fill = ColorProducer { palette[ColorRole.Ink].copy(alpha = SHADE_ALPHA) },
        )
    }
}
