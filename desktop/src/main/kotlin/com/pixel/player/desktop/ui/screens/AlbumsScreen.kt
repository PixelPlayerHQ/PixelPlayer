package com.pixel.player.desktop.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AlbumSort
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Contact
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.CutNames
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.LocalCoverFlight
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.coverSpot
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor
import com.pixel.player.desktop.ui.components.rememberEntrance
import com.pixel.player.desktop.ui.components.tooltip
import kotlinx.coroutines.launch

/** All albums as a grid. Fills the library surface, whose width is `LocalContentWidth`. */
@Composable
fun AlbumsScreen(app: AppState) {
    val albums = app.albums ?: return
    val settings = app.settings.value
    val sorted = remember(albums, settings.albumSort) { albums.sortedFor(settings.albumSort) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeading(Strings.Albums, Strings.albums(albums.size)) { AlbumActions(app, hasAlbums = albums.isNotEmpty(), isTight = it > 0) }
        if (albums.isEmpty()) {
            EmptyMessage(Strings.NoAlbums)
        } else {
            AlbumGrid(app, sorted, settings.hasSmallAlbums)
        }
    }
}

@Composable
private fun AlbumActions(app: AppState, hasAlbums: Boolean, isTight: Boolean) {
    val width = LocalContentWidth.current
    val isTiny = width <= 474.dp
    val padding = if (width <= 690.dp) 12.dp else 17.dp
    val height = if (isTiny) 34.dp else 38.dp
    val raised = ColorRole.Raised.producer()
    val text = ColorRole.Text.producer()
    val settings = app.settings.value
    val anchor = rememberAnchor()
    PillButton(
        settings.albumSort.label,
        onClick = {
            val choices = AlbumSort.entries.map { sort ->
                MenuEntry.Item(sort.label, isChecked = sort == app.settings.value.albumSort) { app.settings.update { copy(albumSort = sort) } }
            }
            app.menus.open(anchor.bounds, listOf(MenuEntry.Title(Strings.SortAlbums)) + choices)
        },
        color = text,
        modifier = anchor.modifier,
        glyph = Glyph.Sort,
        fill = raised,
        height = height,
        padding = padding,
    )
    IconButton(
        Glyph.Grid,
        Strings.GridSize,
        { app.settings.update { copy(hasSmallAlbums = !hasSmallAlbums) } },
        size = if (isTiny) DpSize(30.dp, 38.dp) else DpSize(38.dp, 38.dp),
        color = text,
        fill = raised,
    )
    if (!hasAlbums) return
    val scope = rememberCoroutineScope()
    ShuffleButton(isTight) { scope.launch { app.playShuffled(app.library.tracks(), Strings.Albums) } }
}

/** Distances and type of the grid. */
@Immutable
private class GridStyle(
    val inset: Dp,
    val gap: Dp,
    val rowGap: Dp,
    /** The side that no cover goes below, which decides the number of columns. */
    val smallest: Dp,
    val titleGap: Dp,
    val title: TextStyle,
    val artist: TextStyle,
    /** Room for the title and the artist below a cover. Zero takes what they need. */
    val names: Dp = 0.dp,
    val titleLines: Int = 1,
) {
    companion object {
        fun of(width: Dp, metrics: WindowMetrics, isSmall: Boolean): GridStyle {
            val title = if (isSmall) Type.GridTitle.copy(lineHeight = 20.sp) else Type.GridTitle
            val lines = if (isSmall) 2 else 1
            // Two whole rows where the larger covers would leave room for one.
            if (width <= 584.dp && metrics.isVeryShort) {
                return GridStyle(
                    inset = 20.dp, gap = 12.dp, rowGap = 12.dp,
                    smallest = if (isSmall) 100.dp else 132.dp,
                    titleGap = 6.dp,
                    title = title.copy(fontSize = 14.sp, lineHeight = 18.sp),
                    artist = Type.GridArtist.copy(fontSize = 13.sp, lineHeight = 16.sp),
                    titleLines = lines,
                )
            }
            return GridStyle(
                inset = 26.dp, gap = 18.dp, rowGap = 24.dp,
                smallest = if (isSmall) 132.dp else if (metrics.isWide) 204.dp else 172.dp,
                titleGap = 10.dp,
                title = title,
                artist = Type.GridArtist,
                // Two lines of the title, 2, and the artist: every row of the grid is equally high.
                names = if (isSmall) 71.dp else 0.dp,
                titleLines = lines,
            )
        }
    }
}

@Composable
private fun AlbumGrid(app: AppState, albums: List<Album>, isSmall: Boolean) {
    val width = LocalContentWidth.current
    val metrics = LocalMetrics.current
    val style = remember(width, metrics, isSmall) { GridStyle.of(width, metrics, isSmall) }
    val available = width - style.inset * 2
    val columns = ((available + style.gap) / (style.smallest + style.gap)).toInt().coerceAtLeast(1)
    val tile = (available - style.gap * (columns - 1)) / columns
    val entrance = rememberEntrance(isLoaded = true)
    val surface = ColorRole.Surface.producer()
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxSize(),
        rememberLazyGridState(),
        PaddingValues(start = style.inset, top = 4.dp, end = style.inset, bottom = style.rowGap),
        horizontalArrangement = Arrangement.spacedBy(style.gap),
        verticalArrangement = Arrangement.spacedBy(style.rowGap),
    ) {
        itemsIndexed(albums, key = { _, album -> album.id }, contentType = { _, _ -> 0 }) { index, album ->
            AlbumTile(app, album, tile, style, if (index < columns) entrance.row(0, surface) else Modifier)
        }
    }
}

@Composable
private fun AlbumTile(app: AppState, album: Album, side: Dp, style: GridStyle, modifier: Modifier) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val contact = remember { Contact() }
    val round = animateFloatAsState(if (isHovered) 1f else 0f, Motion.travel)
    val radius = { lerp(16.dp, 30.dp, round.value) }
    val ink = ColorRole.Ink.producer()
    val cut = remember { CutNames(size = 2) }
    Column(
        modifier
            .tooltip(followsFocus = true) { cut.text }
            .hoverable(interactions)
            .control(
                { app.go(Screen.Album(album.id)) },
                ink,
                corners = TileCorners,
                feedback = Feedback.None,
                contact = contact,
                onContextMenu = { app.menus.openAt(it, app.playlists.menuOf(album.title, TrackFilter.OfAlbum(album.id))) },
            ),
    ) {
        Box {
            Cover(
                album.coverTrackId,
                side,
                radius,
                hover = { contact.hover },
                Modifier
                    .drawWithContent { scale(1f - 0.02f * contact.press) { this@drawWithContent.drawContent() } }
                    .coverSpot(LocalCoverFlight.current, AlbumSpot(album.id, isPage = false), side, radius)
                    .fillMaxWidth()
                    .aspectRatio(1f),
            )
            if (album.coverTrackId == null) {
                Label(
                    remember(album.title) { Strings.initials(album.title) },
                    Type.Monogram,
                    ColorRole.Text,
                    Modifier.align(Alignment.BottomStart).padding(14.dp).clearAndSetSemantics {},
                )
            }
        }
        Column(Modifier.heightIn(min = style.names)) {
            NameLabel(
                album.title,
                style.title,
                fadingColor(if (isHovered) ColorRole.Primary else ColorRole.Ink),
                cut,
                Modifier.padding(start = 2.dp, top = style.titleGap, end = 2.dp, bottom = 2.dp),
                maxLines = style.titleLines,
            )
            NameLabel(
                Strings.artist(album.artist), style.artist, ColorRole.Text.producer(), cut, Modifier.padding(horizontal = 3.dp), place = 1,
            )
        }
    }
}

private val AlbumSort.label: String
    get() = when (this) {
        AlbumSort.Library -> Strings.LibraryOrder
        AlbumSort.Album -> Strings.Album
        AlbumSort.Artist -> Strings.Artist
        AlbumSort.Year -> Strings.Year
    }

/** Equal albums stay in the order of the library. */
private fun List<Album>.sortedFor(sort: AlbumSort): List<Album> = when (sort) {
    AlbumSort.Library -> this
    AlbumSort.Album -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
    AlbumSort.Artist -> sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist })
    AlbumSort.Year -> sortedBy { it.year }
}

private val TileCorners = Corners(15.dp)
