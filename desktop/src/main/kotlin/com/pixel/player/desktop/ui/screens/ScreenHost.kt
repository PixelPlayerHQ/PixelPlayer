package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.HistoryEntry
import com.pixel.player.desktop.ui.PageStep
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.CoverFlight
import com.pixel.player.desktop.ui.components.CoverFlightHost
import com.pixel.player.desktop.ui.components.LocalCoverFlight
import com.pixel.player.desktop.ui.components.Swap
import com.pixel.player.desktop.ui.components.SwapMotion
import com.pixel.player.desktop.ui.folders.FolderScreen
import com.pixel.player.desktop.ui.playlists.PlaylistScreen
import com.pixel.player.desktop.ui.playlists.SmartListScreen
import com.pixel.player.desktop.ui.servers.ServersSection
import com.pixel.player.desktop.ui.servers.SourceSongs
import com.pixel.player.desktop.ui.settings.AboutScreen
import com.pixel.player.desktop.ui.settings.LicenseScreen
import com.pixel.player.desktop.ui.settings.SettingsScreen

/** The width of the library surface. It jumps to its final value when the side panel opens or closes. */
val LocalContentWidth = staticCompositionLocalOf<Dp> { error("Outside of the library surface") }

/**
 * The current screen, or the results while there is a query. `rememberSaveable` and
 * `rememberLazyListState` in a screen come back with it through Back and Forward.
 */
@Composable
fun ScreenHost(app: AppState) {
    val saved = rememberSaveableStateHolder()
    DisposableEffect(app, saved) {
        app.navigator.onForget = { keys -> keys.forEach(saved::removeState) }
        onDispose { app.navigator.onForget = {} }
    }
    val page = if (app.query.isNotBlank()) Page.Results(app.query.trim()) else Page.Entry(app.navigator.current)
    val flight = remember { CoverFlight() }
    CompositionLocalProvider(LocalCoverFlight provides flight) {
        Swap(page, { from, to -> app.motionOf(from, to, flight) }, Modifier.fillMaxSize(), keyOf = { it.key }, ground = ColorRole.Surface) { shown ->
            when (shown) {
                is Page.Results -> SongsScreen(app, Strings.SearchResults, TrackFilter.All, query = shown.query)
                is Page.Entry -> saved.SaveableStateProvider(shown.entry.key) { Screen(app, shown.entry.screen) }
            }
        }
        CoverFlightHost(flight)
    }
}

@Composable
private fun Screen(app: AppState, screen: Screen) {
    when (screen) {
        Screen.Songs -> SourceSongs(app)
        Screen.Favorites -> SongsScreen(app, Strings.Favorites, TrackFilter.Favorites)
        is Screen.Artist -> SongsScreen(app, Strings.artist(screen.name), TrackFilter.OfArtist(screen.name))
        Screen.Albums -> AlbumsScreen(app)
        is Screen.Album -> AlbumScreen(app, screen.albumId)
        Screen.Artists -> ArtistsScreen(app)
        Screen.Equalizer -> EqualizerScreen(app)
        Screen.Settings -> SettingsScreen(app, servers = { ServersSection(app) })
        Screen.About -> AboutScreen(app)
        is Screen.LicenseText -> LicenseScreen(screen.license, screen.notice)
        is Screen.Folder -> FolderScreen(app, screen.path)
        is Screen.Playlist -> PlaylistScreen(app, screen.id)
        is Screen.Smart -> SmartListScreen(app, screen.list)
    }
}

@Immutable
private sealed interface Page {
    val key: Any

    data class Results(val query: String) : Page {
        override val key get() = "results"
    }

    data class Entry(val entry: HistoryEntry) : Page {
        override val key get() = entry.key
    }
}

/** What a [CoverFlight] calls the cover of an album in the grid and on its own page. */
internal data class AlbumSpot(val albumId: Long, val isPage: Boolean)

private fun AppState.motionOf(from: Page, to: Page, flight: CoverFlight): SwapMotion = when {
    to.isGrid() && startFlight(flight, from.album(), isBack = true) -> SwapMotion.FlightBack
    from.isGrid() && startFlight(flight, to.album(), isBack = false) -> SwapMotion.Flight
    from is Page.Results || to is Page.Results -> SwapMotion.Results
    navigator.lastStep == PageStep.Deeper -> SwapMotion.Deeper
    navigator.lastStep == PageStep.Back -> SwapMotion.Back
    else -> SwapMotion.Peer
}

private fun Page.isGrid() = this is Page.Entry && entry.screen == Screen.Albums

private fun Page.album(): Long? = ((this as? Page.Entry)?.entry?.screen as? Screen.Album)?.albumId

private fun AppState.startFlight(flight: CoverFlight, albumId: Long?, isBack: Boolean): Boolean {
    val album = albums?.firstOrNull { it.id == albumId } ?: return false
    return flight.start(AlbumSpot(album.id, isPage = isBack), AlbumSpot(album.id, isPage = !isBack), album.coverTrackId, isBack)
}
