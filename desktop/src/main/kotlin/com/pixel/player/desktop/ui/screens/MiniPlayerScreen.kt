package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.captionEnd
import com.pixel.player.desktop.ui.components.FadingCover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.HeartButton
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.LeftToRight
import com.pixel.player.desktop.ui.components.PlayingText
import com.pixel.player.desktop.ui.components.SeekBar
import com.pixel.player.desktop.ui.components.SeekBarSize
import com.pixel.player.desktop.ui.components.TimeLabel
import com.pixel.player.desktop.ui.components.TransportGroup
import com.pixel.player.desktop.ui.components.TransportSizes
import com.pixel.player.desktop.ui.components.rememberSongDirection

/** The content of the small window, which is exactly `WindowMetrics.MiniWindow`. */
@Composable
fun MiniPlayerScreen(app: AppState) {
    val playback by app.player.state.collectAsState()
    val palette = LocalPalette.current
    Row(Modifier.fillMaxSize().drawBehind { drawRect(palette[ColorRole.Hero]) }) {
        FadingCover(
            playback.current?.let(app::coverOf),
            WindowMetrics.MiniWindow.height,
            0.dp,
            Modifier.width(126.dp).fillMaxHeight().then(LocalWindowDrag.current),
            ArtCrop,
            rememberSongDirection(playback),
        )
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(start = 15.dp, top = 12.dp, end = 15.dp, bottom = 8.dp),
            Arrangement.SpaceBetween,
        ) {
            Identity(app, playback)
            val hasSong = playback.current != null
            LeftToRight {
                if (Host.isMac) {
                    Transport(app, playback, hasSong, Modifier.align(Alignment.CenterHorizontally))
                } else {
                    // The buttons of the window are where a Mac has these two.
                    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                        Box(Modifier.size(MiniTarget)) { Favorite(app, playback) }
                        Transport(app, playback, hasSong, Modifier)
                        ReturnButton(app)
                    }
                }
                Progress(app, playback)
            }
        }
    }
}

@Composable
private fun Identity(app: AppState, playback: PlayerState) {
    val text = ColorRole.StageText.producer()
    // Without the edge of 15 that the column has already.
    val beside = if (Host.isMac) 0.dp else (captionEnd(0.dp) - 4.dp - 15.dp).coerceAtLeast(0.dp)
    Row(Modifier.fillMaxWidth().then(LocalWindowDrag.current).padding(end = beside), verticalAlignment = Alignment.CenterVertically) {
        PlayingText(playback, app.clock, Type.MiniTitle, Type.QueueArtist, text, text, Modifier.weight(1f), distance = 5.dp)
        if (Host.isMac) {
            Favorite(app, playback)
            ReturnButton(app)
        }
    }
}

@Composable
private fun Transport(app: AppState, playback: PlayerState, hasSong: Boolean, modifier: Modifier) = TransportGroup(
    playback.isPlaying && hasSong, hasSong, MiniTransport,
    app.player::previous, app::togglePlay, app.player::next, modifier,
)

@Composable
private fun Favorite(app: AppState, playback: PlayerState) {
    val track = playback.current ?: return
    val library by app.library.state.collectAsState()
    HeartButton(
        track.id in library.favorites, { app.toggleFavorite(track.id) },
        size = MiniTarget, iconSize = 18.dp, quiet = ColorRole.StageText, saved = ColorRole.StageAccent,
    )
}

@Composable
private fun ReturnButton(app: AppState) =
    IconButton(Glyph.Expand, Strings.RestoreWindow, app::restore, size = MiniTarget, iconSize = 17.dp, color = ColorRole.StageText.producer())

@Composable
private fun Progress(app: AppState, playback: PlayerState) {
    val track = playback.current
    if (track == null) {
        Spacer(Modifier.height(SeekBarSize().height))
        return
    }
    val text = ColorRole.StageText.producer()
    val duration = track.durationMs
    val total = Strings.time(duration)
    val measurer = rememberTextMeasurer(cacheSize = 1)
    val density = LocalDensity.current
    // The figures have one width, so the elapsed time never needs more than the whole song.
    val width = remember(total, density) { with(density) { measurer.measure(total, MiniTime).size.width.toDp() } }
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
        val background = ColorRole.Hero.producer()
        TimeLabel(app.clock, MiniTime, text, background, width, isEndAligned = true)
        SeekBar(app.clock, duration, playback.isPlaying, text, background, Modifier.weight(1f))
        Label(total, MiniTime, text)
    }
}

private val ArtCrop = BiasAlignment(horizontalBias = -0.34f, verticalBias = 0f)
private val MiniTime = Type.SmallTime.copy(fontSize = 11.sp)
private val MiniTarget = DpSize(30.dp, 30.dp)
private val MiniTransport = TransportSizes(
    skip = DpSize(48.dp, 34.dp), play = DpSize(62.dp, 38.dp), skipIcon = 19.dp, playIcon = 19.dp, pauseRadius = 12.dp, push = 5.dp,
)
