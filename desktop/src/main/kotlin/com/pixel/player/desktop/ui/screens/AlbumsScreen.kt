package com.pixel.player.desktop.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.pixel.player.desktop.model.Album
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AlbumSort
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Corners
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.fadingColor
import com.pixel.player.desktop.ui.components.rememberAnchor
import kotlinx.coroutines.launch

/** All albums as a grid. Fills the library surface, whose width is `LocalContentWidth`. */
@Composable
fun AlbumsScreen(app: AppState) {
    val albums = app.albums ?: return
    val settings = app.settings.value
    val sorted = remember(albums, settings.albumSort) { albums.sortedFor(settings.albumSort) }
    Column(Modifier.fillMaxSize()) {
        ScreenHeading(Strings.Albums, Strings.albums(albums.size)) { AlbumActions(app, hasAlbums = albums.isNotEmpty()) }
        if (albums.isEmpty()) {
            Box(Modifier.fillMaxSize(), Alignment.Center) { Label(Strings.NoAlbums, Type.Body, ColorRole.Muted) }
        } else {
            AlbumGrid(app, sorted, settings.hasSmallAlbums)
        }
    }
}

@Composable
private fun AlbumActions(app: AppState, hasAlbums: Boolean) {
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
    ShuffleButton { scope.launch { app.playShuffled(app.library.tracks(), Strings.Albums) } }
}

@Composable
private fun AlbumGrid(app: AppState, albums: List<Album>, isSmall: Boolean) {
    val available = LocalContentWidth.current - GridInset * 2
    val smallest = if (isSmall) 132.dp else if (LocalMetrics.current.isWide) 204.dp else 172.dp
    val columns = ((available + GridGap) / (smallest + GridGap)).toInt().coerceAtLeast(1)
    val tile = (available - GridGap * (columns - 1)) / columns
    LazyVerticalGrid(
        GridCells.Fixed(columns),
        Modifier.fillMaxSize(),
        rememberLazyGridState(),
        PaddingValues(start = GridInset, top = 4.dp, end = GridInset, bottom = 24.dp),
        horizontalArrangement = Arrangement.spacedBy(GridGap),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        items(albums, key = { it.id }, contentType = { 0 }) { album -> AlbumTile(app, album, tile) }
    }
}

@Composable
private fun AlbumTile(app: AppState, album: Album, side: Dp) {
    val interactions = remember { MutableInteractionSource() }
    val isHovered by interactions.collectIsHoveredAsState()
    val hover = animateFloatAsState(if (isHovered) 1f else 0f, tween(Motion.ALBUM_HOVER, easing = Motion.Easing))
    val ink = ColorRole.Ink.producer()
    Column(
        Modifier
            .hoverable(interactions)
            .control({ app.go(Screen.Album(album.id)) }, ink, corners = TileCorners, hasSurface = false),
    ) {
        Cover(
            album.coverTrackId,
            side,
            radius = { lerp(16.dp, 30.dp, hover.value) },
            shade = { HOVER_SHADE * hover.value },
            Modifier.fillMaxWidth().aspectRatio(1f),
        )
        NameLabel(
            album.title,
            Type.GridTitle,
            fadingColor(if (isHovered) ColorRole.Primary else ColorRole.Ink),
            Modifier.padding(start = 2.dp, top = 10.dp, end = 2.dp, bottom = 2.dp),
        )
        NameLabel(Strings.artist(album.artist), Type.GridArtist, ColorRole.Text.producer(), Modifier.padding(horizontal = 3.dp))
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

private const val HOVER_SHADE = 0.12f
private val GridInset = 26.dp
private val GridGap = 18.dp
private val TileCorners = Corners(15.dp)
