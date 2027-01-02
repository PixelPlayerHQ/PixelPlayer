package com.pixel.player.desktop.ui

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.LayoutDirection
import com.pixel.player.desktop.server.serverId
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.ColorSeed
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.PlayerColors
import com.pixel.player.desktop.theme.PlayerTheme
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.components.LocalCovers
import com.pixel.player.desktop.ui.components.LocalMenus
import com.pixel.player.desktop.ui.components.LocalTooltips
import com.pixel.player.desktop.ui.components.MenuHost
import com.pixel.player.desktop.ui.components.NoticeHost
import com.pixel.player.desktop.ui.components.TooltipHost
import com.pixel.player.desktop.ui.language.appLanguage
import com.pixel.player.desktop.ui.playlists.PlaylistDialogs
import com.pixel.player.desktop.ui.servers.ServerDialogs
import com.pixel.player.desktop.ui.screens.FirstRunScreen
import com.pixel.player.desktop.ui.screens.MiniPlayerScreen
import com.pixel.player.desktop.ui.screens.NowPlayingScreen
import com.pixel.player.desktop.ui.shell.LibraryScreen
import com.pixel.player.desktop.ui.shell.SongInfoDialog
import com.pixel.player.desktop.ui.sleep.SleepPopover

/** True for the dark theme, by choice or because the system has it. */
@Composable
fun isDark(app: AppState): Boolean = when (app.settings.value.appearance) {
    Appearance.System -> isSystemInDarkTheme()
    Appearance.Light -> false
    Appearance.Dark -> true
}

/** The colours of the song that plays, or the ones of the app: without a cover, or when a person wants those. */
@Composable
fun playingColors(app: AppState): PlayerColors {
    val playback by app.player.state.collectAsState()
    val coverId = playback.current?.takeIf { app.settings.value.hasAlbumColors }?.let(app::coverOf)
    var seed by remember { mutableStateOf(ColorSeed.Default) }
    LaunchedEffect(coverId) { seed = app.seedOf(coverId) }
    val isDark = isDark(app)
    return remember(seed, isDark) { PlayerColors.of(seed, isDark) }
}

/** Theme and services for everything that is drawn in a window of this app. */
@Composable
fun AppTheme(app: AppState, colors: PlayerColors = playingColors(app), content: @Composable () -> Unit) {
    PlayerTheme(colors) {
        CompositionLocalProvider(
            LocalApp provides app,
            LocalCovers provides app.covers,
            LocalMenus provides app.menus,
            LocalTooltips provides app.tooltips,
            LocalLayoutDirection provides if (appLanguage.isRightToLeft) LayoutDirection.Rtl else LayoutDirection.Ltr,
            content = content,
        )
    }
}

/** The content of whichever window is open, below the theme. */
@Composable
fun AppContent(app: AppState) {
    val library by app.library.state.collectAsState()
    val playback by app.player.state.collectAsState()
    val focus = LocalFocusManager.current
    val palette = LocalPalette.current
    val smallest = if (app.mode == WindowMode.Mini) WindowMetrics.MiniWindow else WindowMetrics.MinWindow
    val window = LocalWindowInfo.current.containerDpSize.let { DpSize(maxOf(it.width, smallest.width), maxOf(it.height, smallest.height)) }
    val isCollapsed = app.settings.value.isSidebarCollapsed
    RunPlaybackClock(app.clock, playback.isPlaying && !playback.isLoading, playback.currentKey)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(palette[ColorRole.Shell]) }
            .pointerInput(app) {
                awaitEachGesture {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Press) return@awaitEachGesture
                    val isInEditor = app.editor?.place?.bounds?.contains(event.changes.first().position) == true
                    if (!isInEditor) focus.clearFocus()
                }
            }
            .atLeast(smallest),
    ) {
        CompositionLocalProvider(LocalMetrics provides remember(window, isCollapsed) { WindowMetrics.of(window, isCollapsed) }) {
            when {
                app.mode == WindowMode.Mini -> MiniPlayerScreen(app)
                !library.isReady -> Unit
                !app.hasMusic() -> FirstRunScreen(app)
                app.mode == WindowMode.NowPlaying -> NowPlayingScreen(app)
                else -> LibraryScreen(app)
            }
            app.info?.let { SongInfoDialog(it, app.library.servers.state.value[it.serverId]?.server, onDismiss = { app.info = null }) }
            PlaylistDialogs(app)
            ServerDialogs(app)
            SleepPopover(app)
            NoticeHost(app.notices)
            MenuHost(app.menus)
            TooltipHost(app.tooltips)
        }
    }
}

/**
 * Measures the content with room for [size] and cuts off what the window doesn't show. While the main
 * window and the mini player change places, one of them draws the content of the other in its own size.
 */
private fun Modifier.atLeast(size: DpSize) = clipToBounds().layout { measurable, constraints ->
    val width = maxOf(constraints.maxWidth, size.width.roundToPx())
    val height = maxOf(constraints.maxHeight, size.height.roundToPx())
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
}
