package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.model.Artist
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Cover
import com.pixel.player.desktop.ui.components.CutNames
import com.pixel.player.desktop.ui.components.Feedback
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.NameLabel
import com.pixel.player.desktop.ui.components.control
import com.pixel.player.desktop.ui.components.tooltip

/** All artists. One of them opens `Screen.Artist`, which is a song table. */
@Composable
fun ArtistsScreen(app: AppState) {
    val library by app.library.state.collectAsState()
    var artists: List<Artist>? by remember { mutableStateOf(null) }
    LaunchedEffect(library.revision) { artists = app.library.artists() }
    val loaded = artists ?: return
    Column(Modifier.fillMaxSize()) {
        ScreenHeading(Strings.Artists, Strings.artists(loaded.size)) {}
        if (loaded.isEmpty()) {
            EmptyMessage(Strings.NoArtists)
            return@Column
        }
        val columns = ((LocalContentWidth.current - Inset * 2 + Gap) / (SmallestTile + Gap)).toInt().coerceAtLeast(1)
        LazyVerticalGrid(
            GridCells.Fixed(columns),
            Modifier.fillMaxSize(),
            rememberLazyGridState(),
            PaddingValues(start = Inset, end = Inset, bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(Gap),
            verticalArrangement = Arrangement.spacedBy(Gap),
        ) {
            items(loaded, key = { it.name }, contentType = { 0 }) { artist -> ArtistTile(app, artist) }
        }
    }
}

@Composable
private fun ArtistTile(app: AppState, artist: Artist) {
    val ink = ColorRole.Ink.producer()
    val cut = remember { CutNames() }
    Row(
        Modifier
            .tooltip(followsFocus = true) { cut.text }
            .control(
                { app.go(Screen.Artist(artist.name)) },
                ink,
                feedback = Feedback.Row,
                onContextMenu = { app.menus.openAt(it, app.playlists.menuOf(Strings.artist(artist.name), TrackFilter.OfArtist(artist.name))) },
            )
            .fillMaxWidth()
            .height(56.dp)
            .padding(6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (artist.coverTrackId != null) {
            Cover(artist.coverTrackId, 42.dp, 21.dp, Modifier.size(42.dp))
        } else {
            val palette = LocalPalette.current
            Box(Modifier.size(42.dp).drawBehind { drawCircle(palette[ColorRole.Tonal]) }, Alignment.Center) {
                Label(remember(artist.name) { Strings.initials(artist.name) }, Type.Initials, ColorRole.OnTonal, Modifier.clearAndSetSemantics {})
            }
        }
        NameLabel(Strings.artist(artist.name), Type.ArtistName, ink, cut, Modifier.weight(1f), maxLines = 2)
    }
}

private val Inset = 24.dp
private val Gap = 10.dp
private val SmallestTile = 215.dp
