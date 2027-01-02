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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.PlayerColors
import com.pixel.player.desktop.theme.PlayerTheme
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.components.LocalCovers
import com.pixel.player.desktop.ui.components.LocalMenus
import com.pixel.player.desktop.ui.components.LocalTooltips
import com.pixel.player.desktop.ui.components.MenuHost
import com.pixel.player.desktop.ui.components.TooltipHost
import com.pixel.player.desktop.ui.screens.FirstRunScreen
import com.pixel.player.desktop.ui.screens.MiniPlayerScreen
import com.pixel.player.desktop.ui.screens.NowPlayingScreen
import com.pixel.player.desktop.ui.shell.LibraryScreen
import com.pixel.player.desktop.ui.shell.SongInfoDialog

/** True for the dark theme, by choice or because the system has it. */
@Composable
fun isDark(app: AppState): Boolean = when (app.settings.value.appearance) {
    Appearance.System -> isSystemInDarkTheme()
    Appearance.Light -> false
    Appearance.Dark -> true
}

/** The colours of the song that plays, or the default ones. */
@Composable
fun playingColors(app: AppState): PlayerColors {
    val playback by app.player.state.collectAsState()
    val coverId = playback.current?.let(app::coverOf)
    var seed by remember { mutableIntStateOf(PlayerColors.DEFAULT_SEED) }
    LaunchedEffect(coverId) { seed = coverId?.let { app.covers.seedColor(it) } ?: PlayerColors.DEFAULT_SEED }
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
    val window = LocalWindowInfo.current.containerDpSize
    val isCollapsed = app.settings.value.isSidebarCollapsed
    RunPlaybackClock(app.clock, playback.isPlaying, playback.queue.getOrNull(playback.index)?.key)
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(palette[ColorRole.Shell]) }
            .pointerInput(app) {
                awaitEachGesture {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    if (event.type != PointerEventType.Press) return@awaitEachGesture
                    val isInEditor = app.isEditing && event.changes.first().position in app.editor.bounds
                    if (!isInEditor) focus.clearFocus()
                }
            },
    ) {
        CompositionLocalProvider(LocalMetrics provides remember(window, isCollapsed) { WindowMetrics.of(window, isCollapsed) }) {
            when {
                app.mode == WindowMode.Mini -> MiniPlayerScreen(app)
                !library.isReady -> Unit
                library.folders.isEmpty() -> FirstRunScreen(app)
                app.mode == WindowMode.NowPlaying -> NowPlayingScreen(app)
                else -> LibraryScreen(app)
            }
            app.info?.let { SongInfoDialog(it, onDismiss = { app.info = null }) }
            MenuHost(app.menus)
            TooltipHost(app.tooltips)
        }
    }
}
