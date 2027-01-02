package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.StartTrace
import com.pixel.player.desktop.library.Library
import com.pixel.player.desktop.library.LibraryState
import com.pixel.player.desktop.library.TrackColumn
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.library.TrackSort
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.SongColumn
import com.pixel.player.desktop.ui.SongSort
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.UiSettings
import com.pixel.player.desktop.ui.components.FittingRow
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.rememberTooltipObstacle
import com.pixel.player.desktop.ui.songs.SongColumns
import com.pixel.player.desktop.ui.songs.SongTable
import com.pixel.player.desktop.ui.songs.SongTableState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The heading of a library screen: title, a quiet count behind it, and [actions] at the end. */
@Composable
fun ScreenHeading(title: String, summary: String, actions: @Composable (shrunk: Int) -> Unit) {
    val metrics = LocalMetrics.current
    val width = LocalContentWidth.current
    val isNarrow = width <= 690.dp
    FittingRow(
        steps = 2,
        Modifier
            .fillMaxWidth()
            .height(if (metrics.isWide) 96.dp else if (metrics.isShort) 66.dp else 82.dp)
            .padding(
                start = if (metrics.isWide) 32.dp else if (isNarrow) 20.dp else 27.dp,
                end = if (metrics.isWide) 24.dp else if (isNarrow) 13.dp else 20.dp,
            ),
        Arrangement.spacedBy(if (isNarrow) 5.dp else 8.dp),
    ) { shrunk ->
        val size = when {
            width <= 474.dp -> 28.sp
            isNarrow -> 33.sp
            metrics.isWide -> 43.sp
            else -> 38.sp
        }
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 11.dp else 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val style = Type.Section.copy(fontSize = size)
            NameLabel(title, style, ColorRole.Ink.producer(), Modifier.weight(1f, fill = false).semantics { heading() })
            if (width > 584.dp) Label(summary, Type.Summary, ColorRole.Muted, Modifier.padding(top = 7.dp))
        }
        Row(
            rememberTooltipObstacle().modifier,
            horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 5.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { actions(shrunk) }
    }
}

/** A table of songs: the library, favorites, one artist or the results for [query]. */
@Composable
fun SongsScreen(app: AppState, title: String, filter: TrackFilter, query: String = "") {
    val library by app.library.state.collectAsState()
    val settings = app.settings.value
    val sort = settings.sort
    var loaded by remember { mutableStateOf<LoadedSongs?>(null) }
    // Only these two lists change with a heart.
    val favorites = if (filter == TrackFilter.Favorites || sort.column == SongColumn.Favorite) library.favorites else null
    val files by app.library.servers.files.collectAsState()
    val downloaded = if (filter == TrackFilter.Downloaded) files.downloaded else null
    LaunchedEffect(library.revision, query, filter, sort, favorites, downloaded) {
        loaded = LoadedSongs(app.library.sortedTracks(query, filter, sort, library.favorites), query, sort)
        StartTrace.mark("songs")
    }
    val songs = loaded
    val tracks = songs?.tracks
    val list = rememberLazyListState()
    Column(Modifier.fillMaxSize()) {
        ScreenHeading(title, summary(library, tracks)) { shrunk ->
            if (!tracks.isNullOrEmpty()) {
                PlayAllButton(isSmall = shrunk > 1) { app.play(tracks, 0, title) }
                ShuffleButton(isSmall = shrunk > 0) { app.playShuffled(tracks, title) }
            }
            ViewOptions(app)
        }
        if (songs == null) return@Column
        val table = remember(app, list) { SongTableState(app, list, songs.tracks, title) }
        SideEffect { table.update(songs.tracks, title) }
        ScrollToTopOn(list, songs)
        val metrics = LocalMetrics.current
        val width = LocalContentWidth.current
        val digits = songs.tracks.size.toString().length
        val columns = remember(width, metrics, digits, settings.showsAlbum, settings.showsYear, settings.showsFormat) {
            SongColumns.songs(width, metrics, settings, digits)
        }
        SongTable(
            app, table, columns, sort,
            onSort = { app.settings.update { copy(sort = this.sort.next(it)) } },
            Modifier.weight(1f),
            empty = { NoSongs(app, songs.query, filter) },
        )
    }
}

@Composable
private fun NoSongs(app: AppState, query: String, filter: TrackFilter) = when {
    query.isNotEmpty() -> EmptyMessage(Strings.noMatches(query), action = Strings.ClearSearch, onAction = { app.search("") })
    filter == TrackFilter.Favorites -> EmptyMessage(Strings.NoFavorites, Strings.FavoritesHint)
    filter == TrackFilter.Downloaded -> EmptyMessage(Strings.NoDownloads, Strings.DownloadsHint)
    else -> EmptyMessage(Strings.NoSongs)
}

private fun summary(library: LibraryState, tracks: List<Track>?): String {
    val scan = library.scan
    return when {
        scan != null -> Strings.scanning(scan.done, scan.total)
        tracks != null -> Strings.songs(tracks.size)
        else -> ""
    }
}

/** Songs and what they are the answer to. */
private class LoadedSongs(val tracks: List<Track>, val query: String, val sort: SongSort)

/** A new order or search starts at the top. Coming back to a screen or a scan doesn't. */
@Composable
private fun ScrollToTopOn(list: LazyListState, songs: LoadedSongs) {
    val shown = remember { arrayOf(songs) }
    SideEffect {
        val before = shown[0]
        shown[0] = songs
        if (before.query != songs.query || before.sort != songs.sort) list.requestScrollToItem(0)
    }
}

/** The first click on a column sorts upwards, the next one the other way round. */
private fun SongSort.next(column: SongColumn) = when {
    column == this.column -> copy(isDescending = !isDescending)
    column == SongColumn.Added -> SongSort()
    else -> SongSort(column, isDescending = false)
}

private suspend fun Library.sortedTracks(query: String, filter: TrackFilter, sort: SongSort, favorites: Set<Long>): List<Track> {
    val column = when (sort.column) {
        SongColumn.Added -> TrackColumn.Added
        SongColumn.Title -> TrackColumn.Title
        SongColumn.Artist -> TrackColumn.Artist
        SongColumn.Album -> TrackColumn.Album
        SongColumn.Year -> TrackColumn.Year
        SongColumn.Duration -> TrackColumn.Duration
        SongColumn.Format, SongColumn.Favorite -> null
    }
    if (column != null) return tracks(query, TrackSort(column, sort.isDescending), filter)
    val tracks = tracks(query, filter = filter)
    return withContext(Dispatchers.Default) {
        // Ascending puts the favorites first: that is what a click on the heart is for.
        val order: Comparator<Track> = if (sort.column == SongColumn.Favorite) {
            compareBy { it.id !in favorites }
        } else {
            compareBy({ it.format.codec }, { it.format.bitDepth }, { it.format.sampleRate })
        }
        tracks.sortedWith(if (sort.isDescending) order.reversed() else order)
    }
}

/** Starts the songs of a screen in their order. */
@Composable
fun PlayAllButton(isSmall: Boolean = false, onClick: () -> Unit) =
    HeadingButton(Glyph.Play, Strings.PlayAll, isSmall, ColorRole.OnPrimary, ColorRole.Primary, onClick)

/** Starts the songs of a screen in random order. Only an icon on a very narrow surface. */
@Composable
fun ShuffleButton(isSmall: Boolean = false, onClick: () -> Unit) =
    HeadingButton(Glyph.Shuffle, Strings.Shuffle, isSmall || LocalContentWidth.current <= 474.dp, ColorRole.OnAccent, ColorRole.Accent, onClick)

@Composable
private fun HeadingButton(glyph: Glyph, text: String, isSmall: Boolean, color: ColorRole, fill: ColorRole, onClick: () -> Unit) {
    if (isSmall) {
        IconButton(glyph, text, onClick, size = DpSize(38.dp, 34.dp), iconSize = 18.dp, color = color.producer(), fill = fill.producer())
    } else {
        PillButton(text, onClick, color.producer(), glyph = glyph, fill = fill.producer(), padding = headingPadding())
    }
}

@Composable
private fun headingPadding() = if (LocalContentWidth.current <= 690.dp) 12.dp else 17.dp

@Composable
private fun ViewOptions(app: AppState) {
    val anchor = rememberAnchor()
    IconButton(
        Glyph.More,
        Strings.ViewOptions,
        onClick = {
            val settings = app.settings.value
            fun column(text: String, isShown: Boolean, toggle: UiSettings.() -> UiSettings) =
                MenuEntry.Item(text, isChecked = isShown) { app.settings.update(toggle) }
            app.menus.open(
                anchor.bounds,
                listOf(
                    MenuEntry.Title(Strings.ColumnsWhenSpacePermits),
                    column(Strings.Album, settings.showsAlbum) { copy(showsAlbum = !showsAlbum) },
                    column(Strings.Year, settings.showsYear) { copy(showsYear = !showsYear) },
                    column(Strings.Format, settings.showsFormat) { copy(showsFormat = !showsFormat) },
                ),
            )
        },
        anchor.modifier,
        size = DpSize(38.dp, 38.dp),
        iconSize = 22.dp,
        color = ColorRole.Ink.producer(),
    )
}
