package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.FadingCover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PlayButton
import com.pixel.player.desktop.ui.components.PlayingTitle
import com.pixel.player.desktop.ui.components.SeekBar
import com.pixel.player.desktop.ui.components.SeekBarSize
import com.pixel.player.desktop.ui.components.TimeLabel
import com.pixel.player.desktop.ui.components.fadingColor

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
        )
        Column(
            Modifier.weight(1f).fillMaxHeight().padding(start = 15.dp, top = 12.dp, end = 15.dp, bottom = 8.dp),
            Arrangement.SpaceBetween,
        ) {
            Identity(app, playback)
            Transport(app, playback, Modifier.align(Alignment.CenterHorizontally))
            Progress(app, playback)
        }
    }
}

@Composable
private fun Identity(app: AppState, playback: PlayerState) {
    val text = ColorRole.StageText.producer()
    val track = playback.current
    Row(Modifier.fillMaxWidth().then(LocalWindowDrag.current), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            PlayingTitle(track?.title ?: Strings.NothingPlaying, playback.currentKey, app.clock, MiniTitle, text)
            NameLabel(track?.let(Strings::artist).orEmpty(), Type.QueueArtist, text)
        }
        if (track != null) {
            val library by app.library.state.collectAsState()
            val isFavorite = track.id in library.favorites
            IconButton(
                if (isFavorite) Glyph.HeartFilled else Glyph.Heart,
                if (isFavorite) Strings.RemoveFromFavorites else Strings.AddToFavorites,
                { app.toggleFavorite(track.id) },
                size = MiniTarget,
                iconSize = 18.dp,
                color = fadingColor(if (isFavorite) ColorRole.StageAccent else ColorRole.StageText),
                isSelected = isFavorite,
            )
        }
        IconButton(Glyph.Expand, Strings.RestoreWindow, app::restore, size = MiniTarget, iconSize = 17.dp, color = text)
    }
}

@Composable
private fun Transport(app: AppState, playback: PlayerState, modifier: Modifier) {
    val isEmpty = playback.current == null
    val onPrimary = ColorRole.OnPrimary.producer()
    val primary = ColorRole.Primary.producer()
    Row(modifier, Arrangement.spacedBy(5.dp), Alignment.CenterVertically) {
        IconButton(
            Glyph.Previous, Strings.PreviousSong, app.player::previous,
            size = SkipSize, iconSize = 19.dp, color = onPrimary, fill = primary, isEnabled = !isEmpty,
        )
        PlayButton(
            playback.isPlaying && !isEmpty, app::togglePlay, DpSize(62.dp, 38.dp),
            playingRadius = 12.dp, iconSize = 19.dp, isEnabled = !isEmpty,
        )
        IconButton(
            Glyph.Next, Strings.NextSong, app.player::next,
            size = SkipSize, iconSize = 19.dp, color = onPrimary, fill = primary, isEnabled = !isEmpty,
        )
    }
}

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
private val MiniTitle = Type.FooterTitle.copy(fontSize = 16.sp, letterSpacing = 0.sp)
private val MiniTime = Type.SmallTime.copy(fontSize = 11.sp)
private val MiniTarget = DpSize(30.dp, 30.dp)
private val SkipSize = DpSize(48.dp, 34.dp)
