package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.ColorProducer
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.player.PlayerState
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.captionEnd
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.Swap
import com.pixel.player.desktop.ui.components.Tabs
import com.pixel.player.desktop.ui.components.VolumeSlider
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.veiled
import com.pixel.player.desktop.ui.lyrics.FollowButton
import com.pixel.player.desktop.ui.lyrics.LyricsSearchStyle
import com.pixel.player.desktop.ui.lyrics.LyricsStyle
import com.pixel.player.desktop.ui.lyrics.LyricsView
import com.pixel.player.desktop.ui.lyrics.rememberLyrics
import com.pixel.player.desktop.ui.queue.QueueList
import com.pixel.player.desktop.ui.queue.QueueSizes
import com.pixel.player.desktop.ui.queue.UpNextHeader
import com.pixel.player.desktop.ui.shell.MainMenuButton
import com.pixel.player.desktop.ui.shell.MuteButton
import com.pixel.player.desktop.ui.shell.ToLyrics
import com.pixel.player.desktop.ui.shell.ToQueue
import com.pixel.player.desktop.ui.shell.outputMenu
import com.pixel.player.desktop.ui.shell.outputName

/** The right half: lyrics or the queue on a flat background, with output and volume around it. */
@Composable
internal fun StageReading(app: AppState, playback: PlayerState, sizes: StageSizes, door: StageDoor, modifier: Modifier) {
    val palette = LocalPalette.current
    val lyrics = rememberLyrics(app, playback.current)
    // Until a person chooses, a song without lyrics shows the queue. What the song before had stays
    // until that is known, so that the tabs don't jump with every song.
    val fitting = remember { arrayOf(PanelTab.Lyrics) }
    if (!lyrics.isLoading) fitting[0] = if (lyrics.isEmpty) PanelTab.Queue else PanelTab.Lyrics
    val tab = app.nowPlayingTab ?: fitting[0]
    // Nothing says that there are none while the lines of the song before go.
    val held = remember { arrayOf(lyrics) }
    if (app.nowPlayingTab != null || !lyrics.isLoading && !lyrics.isEmpty) held[0] = lyrics
    val lines = held[0]
    // Below it the library is dark by then.
    val ground = ColorProducer { palette[ColorRole.Stage].copy(alpha = door.pane.value).compositeOver(palette[ColorRole.Shell]) }
    Column(modifier.drawBehind { drawRect(palette[ColorRole.Stage], alpha = door.pane.value) }.padding(start = sizes.edge * 1.12f, end = sizes.edge)) {
        Header(app, playback, tab, sizes, Modifier.veiled(ground) { door.header.value })
        Box(Modifier.weight(1f).fillMaxWidth().arriving(ground, door.words, door.rise)) {
            Swap(tab, { _, to -> if (to == PanelTab.Lyrics) ToLyrics else ToQueue }, Modifier.fillMaxSize(), ground = ColorRole.Stage) { shown ->
                when (shown) {
                    PanelTab.Lyrics -> LyricsView(app, lines, remember(sizes) { lyricsStyle(sizes) })
                    PanelTab.Queue -> StageQueue(app, sizes)
                }
            }
        }
        Row(
            Modifier.arriving(door.words, door.rise).fillMaxWidth().padding(bottom = sizes.bottom).height(sizes.transport),
            horizontalArrangement = Arrangement.spacedBy(if (sizes.metrics.isMedium) 6.dp else 18.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (tab == PanelTab.Lyrics && lyrics.isSynced && app.lyricsSearch == null) FollowButton(lyrics, height = 36.dp)
            Spacer(Modifier.weight(1f))
            SleepButton(app, isSet = playback.sleepTimer != null)
            Volume(app, sizes)
            IconButton(Glyph.Equalizer, Strings.Equalizer, { app.go(Screen.Equalizer) }, size = SmallTarget, color = ColorRole.StageText.producer())
        }
    }
}

@Composable
private fun Header(app: AppState, playback: PlayerState, tab: PanelTab, sizes: StageSizes, modifier: Modifier) {
    val text = ColorRole.StageText.producer()
    val fill = ColorRole.StageButton.producer()
    val isTight = !Host.isMac && sizes.metrics.isMedium
    val toolGap = if (isTight) 8.dp else 10.dp
    val beside = (captionEnd(sizes.edge) - sizes.edge).coerceAtLeast(0.dp)
    Row(
        modifier.fillMaxWidth().padding(end = beside).height(sizes.header).then(LocalWindowDrag.current),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Tabs(
            TabNames,
            tab,
            { app.nowPlayingTab = it },
            height = 40.dp,
            padding = if (isTight) 12.dp else if (sizes.metrics.isNarrow) 18.dp else 24.dp,
            style = Type.Tab.copy(fontSize = 15.sp),
            selectedStyle = Type.TabSelected.copy(fontSize = 15.sp),
        )
        val output = playback.outputName
        val anchor = rememberAnchor()
        val openOutputs = { app.menus.open(anchor.bounds, app.outputMenu()) }
        Row(Modifier.weight(1f), Arrangement.spacedBy(toolGap, Alignment.End), Alignment.CenterVertically) {
            if (sizes.metrics.isMedium) {
                IconButton(
                    Glyph.Computer, Strings.output(output), openOutputs, anchor.modifier,
                    size = DpSize(40.dp, 38.dp), iconSize = 18.dp, color = text, fill = fill,
                )
            } else {
                PillButton(output, openOutputs, text, anchor.modifier.weight(1f, fill = false).widthIn(max = if (Host.isMac) Dp.Unspecified else 190.dp), glyph = Glyph.Computer, fill = fill)
            }
            IconButton(Glyph.Mini, Strings.MiniPlayer, app::openMini, size = SmallTarget, iconSize = 21.dp, color = text, fill = fill)
            if (!Host.isMac) MainMenuButton(app, SmallTarget, app.stageMenuButton, text, fill)
        }
    }
}

/** The moon is filled while the timer runs, and while its settings are open. */
@Composable
private fun SleepButton(app: AppState, isSet: Boolean) {
    val anchor = rememberAnchor()
    val isOn = isSet || app.sleepAnchor != null
    IconButton(
        Glyph.Moon,
        Strings.SleepTimer,
        { app.openSleepTimer(anchor.bounds) },
        anchor.modifier,
        size = SmallTarget,
        iconSize = 21.dp,
        color = fadingColor(if (isOn) ColorRole.OnTonal else ColorRole.StageText),
        fill = fadingColor(if (isOn) ColorRole.Tonal else null),
        isSelected = isSet,
    )
}

@Composable
private fun Volume(app: AppState, sizes: StageSizes) {
    val settings by app.player.settings.collectAsState()
    Row(
        horizontalArrangement = Arrangement.spacedBy(if (sizes.metrics.isMedium) 0.dp else 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(SmallTarget), Alignment.Center) { MuteButton(app, settings.volume, ColorRole.StageText.producer()) }
        VolumeSlider(settings.volume, app.player::setVolume, ColorRole.Primary.producer(), Modifier.width((sizes.width * 0.1f).coerceIn(100.dp, 180.dp)))
    }
}

@Composable
private fun StageQueue(app: AppState, sizes: StageSizes) {
    val queue = remember(sizes) { queueSizes(sizes) }
    Column {
        UpNextHeader(app, UpNextTitle, Modifier.fillMaxWidth().height(48.dp))
        QueueList(app, queue, Modifier.weight(1f))
    }
}

private fun queueSizes(sizes: StageSizes) = QueueSizes(
    ground = ColorRole.Stage,
    row = (sizes.height * 0.09f).coerceIn(64.dp, 84.dp),
    rowRadius = 12.dp,
    rowStart = 0.dp,
    rowEnd = 6.dp,
    rowGap = 9.dp,
    art = 50.dp,
    artRadius = 10.dp,
    artGap = 11.dp,
    title = Type.QueueItem.copy(fontSize = 20.sp),
    artist = Type.QueueArtist.copy(fontSize = 16.sp),
    time = Type.SmallTime.copy(fontSize = 16.sp),
)

private fun lyricsStyle(sizes: StageSizes) = LyricsStyle(
    fontSize = (sizes.width.value * 0.0246f).coerceIn(24f, 54f).sp,
    inset = 0.dp,
    linePadding = (sizes.height * 0.022f).coerceIn(13.dp, 28.dp),
    background = ColorRole.Stage,
    hasButton = false,
    search = LyricsSearchStyle(
        top = if (sizes.isShort) 8.dp else (sizes.height * 0.05f).coerceAtMost(54.dp),
        inset = 0.dp,
        heading = (sizes.width.value * 0.026f).coerceIn(26f, 42f).sp,
        field = 48.dp,
        submit = 38.dp,
        text = 17.sp,
        gap = if (sizes.isShort) 16.dp else 30.dp,
        row = if (sizes.isShort) 62.dp else 76.dp,
        title = 16.5.sp,
        isNarrow = false,
    ),
)

private val UpNextTitle = Type.UpNext.copy(fontSize = 20.sp)
private val TabNames get() = listOf(PanelTab.Queue to Strings.Queue, PanelTab.Lyrics to Strings.Lyrics)
private val SmallTarget = DpSize(40.dp, 40.dp)
