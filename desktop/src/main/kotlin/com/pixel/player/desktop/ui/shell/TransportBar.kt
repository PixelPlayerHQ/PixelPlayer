package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.engine.OutputDevice
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.player.RepeatMode
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.FadingCover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PlayButton
import com.pixel.player.desktop.ui.components.PlayingTitle
import com.pixel.player.desktop.ui.components.SeekBar
import com.pixel.player.desktop.ui.components.SeekBarSize
import com.pixel.player.desktop.ui.components.TimeLabel
import com.pixel.player.desktop.ui.components.ToggleIconButton
import com.pixel.player.desktop.ui.components.VolumeSlider
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.queue.rememberIsRound

/** The player at the bottom of the library: song, transport in the middle of the window, audio. */
@Composable
fun TransportBar(app: AppState, modifier: Modifier = Modifier) {
    val metrics = LocalMetrics.current
    val playback by app.player.state.collectAsState()
    val center = when {
        metrics.isNarrow -> metrics.window.width * 0.37f
        metrics.isMedium -> metrics.window.width * 0.40f
        else -> (metrics.window.width * 0.42f).coerceAtMost(720.dp)
    }
    val gap = if (metrics.isNarrow) 9.dp else if (metrics.isMedium) 13.dp else 22.dp
    Row(
        modifier.padding(horizontal = if (metrics.isMedium) 16.dp else 22.dp),
        horizontalArrangement = Arrangement.spacedBy(gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.weight(1f)) { playback.current?.let { PlayingSong(app, it, playback.currentKey) } }
        Column(
            Modifier.width(center),
            verticalArrangement = Arrangement.spacedBy(if (metrics.isNarrow || metrics.isShort) 3.dp else 7.dp),
        ) {
            TransportButtons(app, playback, Modifier.align(Alignment.CenterHorizontally))
            Progress(app, playback)
        }
        Box(Modifier.weight(1f), Alignment.CenterEnd) { AudioControls(app, playback) }
    }
}

@Composable
private fun PlayingSong(app: AppState, track: Track, songKey: Long?) {
    val metrics = LocalMetrics.current
    val library by app.library.state.collectAsState()
    val isFavorite = track.id in library.favorites
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (metrics.isNarrow) 8.dp else if (metrics.isMedium) 10.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CoverButton(app, track)
        Column(Modifier.weight(1f, fill = false), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val title = if (metrics.isNarrow) Type.FooterTitle.copy(fontSize = 15.sp) else Type.FooterTitle
            val artist = if (metrics.isNarrow) Type.FooterArtist.copy(fontSize = 13.sp) else Type.FooterArtist
            PlayingTitle(track.title, songKey, app.clock, title, ColorRole.Ink.producer())
            NameLabel(Strings.artist(track), artist, ColorRole.Text.producer())
        }
        IconButton(
            if (isFavorite) Glyph.HeartFilled else Glyph.Heart,
            if (isFavorite) Strings.RemoveFromFavorites else Strings.AddToFavorites,
            onClick = { app.toggleFavorite(track.id) },
            iconSize = 21.dp,
            color = fadingColor(if (isFavorite) ColorRole.Accent else ColorRole.Text),
        )
    }
}

/** The cover of the playing song. It opens the full window player. */
@Composable
private fun CoverButton(app: AppState, track: Track) {
    val metrics = LocalMetrics.current
    val side = if (metrics.isWide) 68.dp else if (metrics.isMedium) 54.dp else 62.dp
    val cover = app.coverOf(track)
    val radius = if (rememberIsRound(app, cover)) side / 2 else 14.dp
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    Box(
        Modifier
            .size(side)
            .hoverable(interactions)
            .control(
                app::openNowPlaying,
                White,
                Strings.NowPlaying,
                corners = remember(radius) { Corners(radius) },
                hasSurface = false,
            ),
        Alignment.Center,
    ) {
        FadingCover(cover, side, radius, Modifier.size(side))
        if (isHovered) {
            Box(
                Modifier.size(side).drawBehind {
                    drawRoundRect(Color.Black, cornerRadius = CornerRadius(radius.toPx()), alpha = 0.45f)
                },
                Alignment.Center,
            ) { Icon(Glyph.Expand, 24.dp, White) }
        }
    }
}

private val White = ColorProducer { Color.White }

@Composable
private fun TransportButtons(app: AppState, playback: PlayerState, modifier: Modifier) {
    val metrics = LocalMetrics.current
    val outside = Modifier.padding(horizontal = if (metrics.isMedium) 4.dp else 10.dp)
    val skip = if (metrics.isNarrow) DpSize(50.dp, 36.dp) else DpSize(59.dp, 41.dp)
    val onPrimary = ColorRole.OnPrimary.producer()
    val primary = ColorRole.Primary.producer()
    val hasSong = playback.current != null
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        ToggleIconButton(
            Glyph.Shuffle, Strings.Shuffle, playback.shuffle, { app.player.setShuffle(!playback.shuffle) }, outside, isEnabled = hasSong,
        )
        IconButton(
            Glyph.Previous, Strings.PreviousSong, app.player::previous,
            size = skip, iconSize = 22.dp, color = onPrimary, fill = primary, isEnabled = hasSong,
        )
        PlayButton(
            playback.isPlaying && hasSong, app::togglePlay,
            if (metrics.isNarrow) DpSize(68.dp, 40.dp) else DpSize(78.dp, 45.dp), isEnabled = hasSong,
        )
        IconButton(
            Glyph.Next, Strings.NextSong, app.player::next,
            size = skip, iconSize = 22.dp, color = onPrimary, fill = primary, isEnabled = hasSong,
        )
        ToggleIconButton(
            if (playback.repeat == RepeatMode.One) Glyph.RepeatOne else Glyph.Repeat,
            Strings.repeat(playback.repeat),
            playback.repeat != RepeatMode.Off,
            app.player::cycleRepeat,
            outside,
            isEnabled = hasSong,
        )
    }
}

@Composable
private fun Progress(app: AppState, playback: PlayerState) {
    val metrics = LocalMetrics.current
    val track = playback.current
    if (track == null) {
        // Keeps the buttons above where they are.
        Spacer(Modifier.height(SeekBarSize().height))
        return
    }
    val duration = track.durationMs
    val timeWidth = if (duration >= HOUR_MS) 50.dp else 32.dp
    val text = ColorRole.Text.producer()
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(if (metrics.isNarrow) 8.dp else 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val background = ColorRole.Shell.producer()
        TimeLabel(app.clock, Type.SmallTime, text, background, timeWidth, isEndAligned = true)
        SeekBar(app.clock, duration, playback.isPlaying, ColorRole.Primary.producer(), background, Modifier.weight(1f))
        Label(Strings.time(duration), Type.SmallTime, text, Modifier.width(timeWidth))
    }
}

private const val HOUR_MS = 3_600_000L

@Composable
private fun AudioControls(app: AppState, playback: PlayerState) {
    val metrics = LocalMetrics.current
    val settings by app.player.settings.collectAsState()
    val gap = when {
        metrics.isNarrow -> 5.dp
        metrics.isMedium -> 9.dp
        else -> (metrics.window.width * 0.015f).coerceIn(9.dp, 26.dp)
    }
    Row(horizontalArrangement = Arrangement.spacedBy(gap), verticalAlignment = Alignment.CenterVertically) {
        playback.current?.let { QualityChip(app, it, isSmall = metrics.isMedium) }
        Row(
            horizontalArrangement = Arrangement.spacedBy(if (metrics.isMedium) 0.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MuteButton(app, settings.volume)
            VolumeSlider(
                settings.volume,
                app.player::setVolume,
                ColorRole.Primary.producer(),
                Modifier.width(if (metrics.isNarrow) 56.dp else (metrics.window.width * 0.068f).coerceIn(64.dp, 118.dp)),
            )
        }
        OutputButton(app)
    }
}

/** Codec, depth and rate of [track]. Opens its facts. Nothing for an unknown format. */
@Composable
fun QualityChip(
    app: AppState,
    track: Track,
    isSmall: Boolean = false,
    color: ColorProducer = ColorRole.Text.producer(),
    fill: ColorProducer = ColorRole.Raised.producer(),
) {
    val text = Strings.quality(track.format)
    if (text.isEmpty()) return
    Row(
        Modifier
            .control({ app.info = track }, color, fill = fill)
            .height(25.dp)
            .padding(horizontal = if (isSmall) 7.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!isSmall) Icon(Glyph.Bars, 14.dp, color)
        Label(text, if (LocalMetrics.current.isNarrow) Type.Quality.copy(fontSize = 11.5.sp) else Type.Quality, color)
    }
}

@Composable
fun MuteButton(app: AppState, volume: Float, color: ColorProducer = ColorRole.Text.producer()) {
    val isMuted = volume == 0f
    IconButton(
        if (isMuted) Glyph.Mute else Glyph.Volume,
        if (isMuted) Strings.Unmute else Strings.Mute,
        app::toggleMute,
        color = color,
    )
}

@Composable
private fun OutputButton(app: AppState) {
    val playback by app.player.state.collectAsState()
    val anchor = rememberAnchor()
    IconButton(
        Glyph.Computer,
        Strings.output(playback.outputName),
        onClick = { app.menus.open(anchor.bounds, app.outputMenu()) },
        anchor.modifier,
        iconSize = 21.dp,
    )
}

/** What the sound goes to, by the name of the system's default when that is followed. */
val PlayerState.outputName: String
    get() {
        val device = if (selectedDeviceId == null) devices.firstOrNull { it.isDefault } else devices.firstOrNull { it.id == selectedDeviceId }
        return device?.name ?: Strings.SystemDefault
    }

/** The outputs to choose from, with a check on the one in use. */
fun AppState.outputMenu(): List<MenuEntry> {
    val playback = player.state.value
    return buildList {
        add(MenuEntry.Title(Strings.AudioOutput))
        val followsSystem = playback.selectedDeviceId == null
        val detail = playback.outputName.takeIf { followsSystem && playback.devices.any(OutputDevice::isDefault) }
        add(MenuEntry.Item(Strings.SystemDefault, isChecked = followsSystem, detail = detail) { player.selectOutput(null) })
        playback.devices.forEach { device ->
            add(MenuEntry.Item(device.name, isChecked = device.id == playback.selectedDeviceId) { player.selectOutput(device.id) })
        }
    }
}
