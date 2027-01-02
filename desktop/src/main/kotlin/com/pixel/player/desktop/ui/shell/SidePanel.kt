package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.FadingCover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.OnQuietPhoto
import com.pixel.player.desktop.ui.components.PlayingTitle
import com.pixel.player.desktop.ui.components.QuietPhoto
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.rememberTooltipObstacle
import com.pixel.player.desktop.ui.lyrics.LyricsStyle
import com.pixel.player.desktop.ui.lyrics.LyricsView
import com.pixel.player.desktop.ui.lyrics.rememberLyrics
import com.pixel.player.desktop.ui.queue.QueueList
import com.pixel.player.desktop.ui.queue.QueueSizes
import com.pixel.player.desktop.ui.queue.UpNextHeader
import com.pixel.player.desktop.ui.queue.rememberIsRound
import kotlin.math.roundToInt

/** The queue under the cover of the playing song, or its lyrics under a small header. */
@Composable
fun SidePanel(app: AppState, tab: PanelTab, modifier: Modifier = Modifier) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val playback by app.player.state.collectAsState()
    val track = playback.current
    Column(
        modifier.clip(RoundedCornerShape(metrics.corner)).drawBehind { drawRect(palette[ColorRole.Dock]) },
    ) {
        when (tab) {
            PanelTab.Queue -> {
                QueueHeader(app, track)
                val isNarrow = metrics.isNarrowPanel
                UpNextHeader(
                    app,
                    Type.UpNext,
                    Modifier
                        .fillMaxWidth()
                        .height(if (isNarrow) 41.dp else 48.dp)
                        .padding(start = if (isNarrow) 16.dp else 20.dp, end = 14.dp),
                )
                QueueList(app, queueSizes(metrics), Modifier.weight(1f).padding(horizontal = 10.dp))
            }
            PanelTab.Lyrics -> {
                LyricsHeader(app, track)
                LyricsView(app, rememberLyrics(app, track), LyricsStyle.Panel, Modifier.weight(1f).fillMaxWidth())
            }
        }
    }
}

private val WindowMetrics.isNarrowPanel get() = panel <= 268.dp

private fun queueSizes(metrics: WindowMetrics): QueueSizes {
    val isNarrow = metrics.isNarrowPanel
    return QueueSizes(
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
    val palette = LocalPalette.current
    // In whole dp, so that the rows below it start on one too.
    val height = (metrics.panel * 0.98f).coerceAtMost(metrics.contentHeight * 0.44f).value.roundToInt().dp
    val cover = track?.let(app::coverOf)
    Box(Modifier.fillMaxWidth().height(height)) {
        if (rememberIsRound(app, cover)) {
            val side = height * 0.88f
            FadingCover(cover, side, side / 2, Modifier.align(Alignment.TopCenter).offset(y = metrics.panel * 0.06f).size(side))
        } else {
            FadingCover(cover, metrics.panel, 0.dp, Modifier.fillMaxSize(), PanelCrop)
        }
        Spacer(
            Modifier.fillMaxSize().drawWithCache {
                val dock = palette[ColorRole.Dock]
                val blend = Brush.verticalGradient(
                    0.40f to dock.copy(alpha = 0f),
                    0.54f to dock.copy(alpha = 0.16f),
                    0.80f to dock.copy(alpha = 0.93f),
                    0.98f to dock,
                )
                onDrawBehind { drawRect(blend) }
            },
        )
        PanelTools(app, PanelTab.Queue)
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
    val cover = track?.let(app::coverOf)
    Box(Modifier.fillMaxWidth().height(136.dp)) {
        PanelTools(app, PanelTab.Lyrics)
        FadingCover(
            cover,
            54.dp,
            if (rememberIsRound(app, cover)) 27.dp else 12.dp,
            Modifier.align(Alignment.BottomStart).padding(start = 18.dp, bottom = 14.dp).size(54.dp),
        )
        PanelTitle(
            app,
            track,
            title = Type.FooterTitle,
            artistSize = if (metrics.isNarrowPanel) 13.dp else 15.dp,
            Modifier.align(Alignment.BottomStart).padding(start = 84.dp, end = 15.dp, bottom = 14.dp).height(54.dp),
        )
    }
}

/** The tabs and the close button, over the cover or on the plain panel. */
@Composable
private fun PanelTools(app: AppState, tab: PanelTab) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val isOverPhoto = tab == PanelTab.Queue
    val isNarrow = metrics.isNarrowPanel
    val shade = ColorProducer { palette[ColorRole.Ink].copy(alpha = SHADE_ALPHA) }
    val ink = ColorRole.Ink.producer()
    val inset = if (isNarrow) 10.dp else 15.dp
    Row(
        Modifier.fillMaxWidth().padding(start = inset, end = inset, top = if (isNarrow) 10.dp else 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Tabs(
            PanelTabs,
            tab,
            app::showPanel,
            rememberTooltipObstacle().modifier,
            isOverPhoto = isOverPhoto,
            padding = if (isNarrow) 12.dp else 16.dp,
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
            color = if (isOverPhoto) OnQuietPhoto else ink,
            fill = if (isOverPhoto) QuietPhoto else shade,
        )
    }
}

private val PanelTabs = listOf(PanelTab.Queue to Strings.Queue, PanelTab.Lyrics to Strings.Lyrics)
private const val SHADE_ALPHA = 0.08f

@Composable
private fun PanelTitle(app: AppState, track: Track?, title: TextStyle, artistSize: Dp, modifier: Modifier) {
    val palette = LocalPalette.current
    Row(
        modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (track != null) {
                val playback by app.player.state.collectAsState()
                PlayingTitle(
                    track.title, playback.currentKey, app.clock,
                    title, ColorRole.Ink.producer(), rank = 1,
                )
                Label(Strings.artist(track), Type.FooterArtist.copy(fontSize = artistSize.value.sp), ColorRole.Text)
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
