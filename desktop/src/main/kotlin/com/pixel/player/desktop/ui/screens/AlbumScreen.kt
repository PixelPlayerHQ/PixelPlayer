package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.TrackColumn
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.TrackSort
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.AnimatedFloat
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.ColorSeed
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Palette
import com.pixel.player.desktop.theme.PlayerColors
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.LocalCoverFlight
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.coverSpot
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.isDark
import com.pixel.player.desktop.ui.songs.SongColumns
import com.pixel.player.desktop.ui.songs.SongTable
import com.pixel.player.desktop.ui.songs.SongTableState

/** One album with its songs. Its header has the colours of the album's own cover. */
@Composable
fun AlbumScreen(app: AppState, albumId: Long) {
    val library by app.library.state.collectAsState()
    var content: AlbumContent? by remember(albumId) { mutableStateOf(null) }
    LaunchedEffect(albumId, library.revision) { content = app.loadAlbum(albumId) }
    val loaded = content ?: return
    val list = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        AlbumColors(app, loaded.seed) { AlbumHeader(app, loaded) }
        val table = remember(app, list, loaded.copies) { SongTableState(app, list, loaded.songs, loaded.album.title, loaded.copies) }
        SideEffect { table.update(loaded.songs, loaded.album.title) }
        val metrics = LocalMetrics.current
        val width = LocalContentWidth.current
        val columns = remember(width, metrics) { SongColumns.album(width, metrics) }
        SongTable(app, table, columns, sort = null, onSort = {}, Modifier.padding(top = 12.dp).weight(1f)) { song ->
            CopiesButton(app, loaded, song)
        }
    }
}

/** An album as it is shown: identical files of one song are one of the [songs], with all of them in [copies]. */
@Immutable
private class AlbumContent(val album: Album, val songs: List<Track>, val copies: Map<Long, List<Track>>, val seed: ColorSeed) {
    val durationMs = songs.sumOf { it.durationMs }
}

/** Everything at once, so that the header never changes its colours after it appeared. */
private suspend fun AppState.loadAlbum(albumId: Long): AlbumContent? {
    val album = library.albums().firstOrNull { it.id == albumId } ?: return null
    val files = library.tracks(sort = TrackSort(TrackColumn.TrackNumber), filter = TrackFilter.OfAlbum(albumId))
    val groups = files.groupBy(::SongKey)
    val songs = groups.values.map { it.first() }
    val copies = groups.values.filter { it.size > 1 }.associateBy { it.first().id }
    return AlbumContent(album, songs, copies, seedOf(album.coverTrackId))
}

/** Files of an album that agree in all of this are copies. Another encoding is not. */
private data class SongKey(
    val disc: Int,
    val number: Int,
    val title: String,
    val codec: String,
    val sampleRate: Int,
    val bitDepth: Int,
    val seconds: Long,
) {
    constructor(track: Track) : this(
        track.discNumber, track.trackNumber, track.title, track.format.codec, track.format.sampleRate, track.format.bitDepth,
        track.durationMs / 1000,
    )
}

/** One file of each song, like the page of its album shows it. */
fun List<Track>.withoutCopies(): List<Track> = distinctBy { it.albumId to SongKey(it) }

@Composable
private fun AlbumColors(app: AppState, seed: ColorSeed, content: @Composable () -> Unit) {
    val isDark = isDark(app)
    val colors = remember(seed, isDark) { PlayerColors.of(seed, isDark) }
    val palette = remember { Palette(colors) }
    LaunchedEffect(colors) { palette.fadeTo(colors) }
    CompositionLocalProvider(LocalPalette provides palette, content = content)
}

@Composable
private fun AlbumHeader(app: AppState, content: AlbumContent) {
    val album = content.album
    val metrics = LocalMetrics.current
    val width = LocalContentWidth.current
    val isNarrow = width <= 670.dp
    val inset = if (isNarrow) 18.dp else (width * 0.032f).coerceIn(22.dp, 46.dp)
    val art = if (isNarrow) width * 0.26f else minOf(width * 0.24f, metrics.window.height * 0.31f).coerceIn(170.dp, 320.dp)
    val title = if (isNarrow) 30.sp else (width.value * 0.057f).coerceIn(34f, 76f).sp
    Row(
        Modifier.fillMaxWidth().wash(degrees = 110.0).padding(horizontal = inset, vertical = if (metrics.isShort) 19.dp else inset),
        Arrangement.spacedBy(if (isNarrow) 16.dp else (width * 0.03f).coerceIn(22.dp, 42.dp)),
        Alignment.CenterVertically,
    ) {
        val spot = AlbumSpot(album.id, isPage = true)
        val flight = LocalCoverFlight.current
        Cover(album.coverTrackId, art, 18.dp, Modifier.coverSpot(flight, spot, art) { 18.dp }.size(art))
        // Beside a cover that flies in, the words come up from a little below.
        val below = remember { AnimatedFloat(if (flight.isOnWayTo(spot)) 1f else 0f) }
        LaunchedEffect(below) { below.animateTo(0f, Motion.enter(150, after = 85)) }
        Column(Modifier.weight(1f).graphicsLayer { translationY = 8.dp.toPx() * below.value }) {
            ArtistLink(app, album.artist, isNarrow)
            Label(
                album.title,
                Type.AlbumHeading.copy(fontSize = title),
                ColorRole.StageText,
                Modifier.padding(top = 7.dp, bottom = 12.dp).semantics { heading() },
                maxLines = 2,
            )
            Label(
                Strings.albumFacts(album.year, content.songs.size, content.durationMs),
                Type.Summary.copy(fontSize = if (isNarrow) 12.sp else 14.sp),
                ColorRole.StageSub,
            )
            AlbumActions(app, content, isNarrow, Modifier.padding(top = if (metrics.isShort) 16.dp else if (isNarrow) 12.dp else 29.dp))
        }
    }
}

@Composable
private fun ArtistLink(app: AppState, artist: String, isNarrow: Boolean) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val color = ColorRole.StageAlt.producer()
    Row(
        Modifier.hoverable(interactions).control({ app.go(Screen.Artist(artist)) }, color, feedback = Feedback.None),
        Arrangement.spacedBy(8.dp),
        Alignment.CenterVertically,
    ) {
        val decoration = if (isHovered) TextDecoration.Underline else TextDecoration.None
        Label(
            Strings.artist(artist),
            Type.Action.copy(fontSize = if (isNarrow) 15.sp else 18.sp, textDecoration = decoration),
            color,
            Modifier.weight(1f, fill = false),
        )
        Icon(Glyph.Forward, 16.dp, color)
    }
}

@Composable
private fun AlbumActions(app: AppState, content: AlbumContent, isNarrow: Boolean, modifier: Modifier) {
    val padding = if (isNarrow) 12.dp else 17.dp
    val source = content.album.title
    Row(modifier, Arrangement.spacedBy(7.dp), Alignment.CenterVertically) {
        PillButton(
            Strings.PlayAll,
            { app.play(content.songs, 0, source) },
            ColorRole.OnPrimary.producer(),
            glyph = Glyph.Play,
            fill = ColorRole.Primary.producer(),
            padding = padding,
        )
        val onAccent = ColorRole.OnAccent.producer()
        val accent = ColorRole.Accent.producer()
        val shuffle = { app.playShuffled(content.songs, source) }
        if (isNarrow) {
            IconButton(Glyph.Shuffle, Strings.Shuffle, shuffle, size = DpSize(40.dp, 38.dp), iconSize = 18.dp, color = onAccent, fill = accent)
        } else {
            PillButton(Strings.Shuffle, shuffle, onAccent, glyph = Glyph.Shuffle, fill = accent, padding = padding)
        }
        val anchor = rememberAnchor()
        IconButton(
            Glyph.More,
            Strings.AlbumOptions,
            { app.menus.open(anchor.bounds, listOf(
                    MenuEntry.Item(Strings.PlayNext, glyph = Glyph.Queue) { app.player.playNext(content.songs) },
                    MenuEntry.Item(Strings.AddToQueue, glyph = Glyph.AddSong) { app.player.addToQueue(content.songs) },
                    MenuEntry.Item(Strings.AddToPlaylist, glyph = Glyph.Add) { app.playlists.choose(content.songs) },
                )) },
            anchor.modifier,
            DpSize(38.dp, 38.dp),
            fill = ColorRole.StageButton.producer(),
        )
    }
}

/** How many files there are of [song], and a menu to play a certain one of them. */
@Composable
private fun CopiesButton(app: AppState, content: AlbumContent, song: Track) {
    val files = content.copies[song.id] ?: return
    val anchor = rememberAnchor()
    PillButton(
        Strings.files(files.size),
        onClick = {
            val choices = files.map { file ->
                MenuEntry.Item(Strings.fileInFolder(file.path)) {
                    app.play(content.songs.map { if (it.id == song.id) file else it }, content.songs.indexOf(song), content.album.title)
                }
            }
            app.menus.open(anchor.bounds, listOf(MenuEntry.Title(Strings.MatchingFiles)) + choices)
        },
        color = ColorRole.Primary.producer(),
        modifier = anchor.modifier,
        fill = ColorRole.Ink.producer(SHADE_ALPHA),
        height = 26.dp,
        padding = 8.dp,
        style = CopiesText,
    )
}

private val CopiesText = Type.Shortcut.copy(fontSize = 12.sp)
