package com.pixel.player.desktop.ui.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.settings.AboutScreen
import com.pixel.player.desktop.ui.settings.LicenseScreen
import com.pixel.player.desktop.ui.settings.SettingsScreen
import com.pixel.player.desktop.ui.folders.FolderScreen
import com.pixel.player.desktop.ui.playlists.PlaylistScreen
import com.pixel.player.desktop.ui.playlists.SmartListScreen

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
    if (app.query.isNotBlank()) {
        SongsScreen(app, Strings.SearchResults, TrackFilter.All, query = app.query.trim())
        return
    }
    val entry = app.navigator.current
    saved.SaveableStateProvider(entry.key) {
        when (val screen = entry.screen) {
            Screen.Songs -> SongsScreen(app, Strings.Songs, TrackFilter.All)
            Screen.Favorites -> SongsScreen(app, Strings.Favorites, TrackFilter.Favorites)
            is Screen.Artist -> SongsScreen(app, Strings.artist(screen.name), TrackFilter.OfArtist(screen.name))
            Screen.Albums -> AlbumsScreen(app)
            is Screen.Album -> AlbumScreen(app, screen.albumId)
            Screen.Artists -> ArtistsScreen(app)
            Screen.Equalizer -> EqualizerScreen(app)
            Screen.Settings -> SettingsScreen(app)
            Screen.About -> AboutScreen(app)
            is Screen.LicenseText -> LicenseScreen(screen.license, screen.notice)
            is Screen.Folder -> FolderScreen(app, screen.path)
            is Screen.Playlist -> PlaylistScreen(app, screen.id)
            is Screen.Smart -> SmartListScreen(app, screen.list)
        }
    }
}
