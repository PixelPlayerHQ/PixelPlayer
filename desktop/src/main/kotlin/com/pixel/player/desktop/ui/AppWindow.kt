package com.pixel.player.desktop.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.height
import androidx.compose.ui.unit.width
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowState
import androidx.compose.ui.window.rememberWindowState
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.LinuxHost
import com.pixel.player.desktop.StartTrace
import com.pixel.player.desktop.WindowsHost
import com.pixel.player.desktop.isMotionReduced
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.PlayerColors
import com.pixel.player.desktop.theme.WindowMetrics
import com.pixel.player.desktop.ui.components.LocalSystemLayers
import com.pixel.player.desktop.ui.components.SystemLayers
import dev.nucleusframework.application.DecoratedWindow
import dev.nucleusframework.application.NucleusApplicationScope
import dev.nucleusframework.window.DecoratedWindowScope
import dev.nucleusframework.window.TitleBarPlacement
import dev.nucleusframework.window.WindowAppearance
import dev.nucleusframework.window.WindowAppearanceMode
import dev.nucleusframework.window.WindowBackground
import dev.nucleusframework.window.WindowScaffold
import dev.nucleusframework.window.tao.LocalTaoWindow
import dev.nucleusframework.window.tao.TaoMonitors
import dev.nucleusframework.window.windowDragArea

/** The main window or the mini player, never both, and the menu bar. */
@Composable
fun NucleusApplicationScope.AppWindow(app: AppState, onQuit: () -> Unit) {
    val colors = playingColors(app)
    val window = remember { app.settings.value.window?.takeIf(::isOnScreen) }
    val main = rememberWindowState(
        placement = if (window?.isMaximized == true) WindowPlacement.Maximized else WindowPlacement.Floating,
        position = if (window != null) WindowPosition(window.x.dp, window.y.dp) else WindowPosition(Alignment.Center),
        size = if (window != null) DpSize(window.width.dp, window.height.dp) else firstSize(),
    )
    val mini = rememberWindowState(size = WindowMetrics.MiniWindow, position = WindowPosition(Alignment.BottomEnd))
    LaunchedEffect(main) { snapshotFlow { main.bounds(app.settings.value.window) }.collect { app.settings.update { copy(window = it) } } }

    val isMini = app.mode == WindowMode.Mini
    val current = if (isMini) mini else main
    val toggleFullScreen = { main.placement = if (main.placement == WindowPlacement.Fullscreen) WindowPlacement.Floating else WindowPlacement.Fullscreen }
    SideEffect { app.window = WindowCommands(isFullScreen = main.placement == WindowPlacement.Fullscreen, toggleFullScreen, onQuit) }
    if (Host.isMac) {
        MenuBar(
            app,
            isFullScreen = main.placement == WindowPlacement.Fullscreen,
            onFullScreen = toggleFullScreen,
            onMinimize = { current.isMinimized = true },
            onZoom = { main.placement = if (main.placement == WindowPlacement.Maximized) WindowPlacement.Floating else WindowPlacement.Maximized },
            onClose = if (isMini) app::restore else onQuit,
            onQuit = onQuit,
        )
        DockMenu(app)
    }
    if (isMini) {
        DecoratedWindow(
            onCloseRequest = onQuit,
            state = mini,
            title = Strings.AppName,
            resizable = false,
            onKeyEvent = app::onShortcut,
        ) { WindowContent(app, colors) }
    } else {
        DecoratedWindow(
            onCloseRequest = onQuit,
            state = main,
            title = Strings.AppName,
            nativeContextMenu = true,
            minimumSize = WindowMetrics.MinWindow,
            onKeyEvent = app::onShortcut,
        ) { WindowContent(app, colors) }
    }
}

@Composable
private fun DecoratedWindowScope.WindowContent(app: AppState, colors: PlayerColors) {
    StartTrace.mark("window")
    LaunchedEffect(Unit) {
        StartTrace.mark("composition")
        // The next frame begins when this one is on the screen.
        repeat(2) { withFrameNanos {} }
        StartTrace.mark("frame")
    }
    // Whoever changed it in the settings of the system comes back to this window after that.
    val isFocused = LocalWindowInfo.current.isWindowFocused
    LaunchedEffect(app, isFocused) { if (isFocused) app.isSystemMotionReduced = isMotionReduced() }
    WindowBackground(colors[ColorRole.Shell])
    WindowAppearance(if (colors.isDark) WindowAppearanceMode.Dark else WindowAppearanceMode.Light)
    var captions by remember { mutableStateOf(Captions()) }
    AppTheme(app, colors) {
        WindowScaffold(
            titleBar = {
                if (Host.isMac) {
                    // Empty: the content draws its own toolbar. Its height centres the traffic lights.
                    Spacer(Modifier.fillMaxWidth().height(titleBarHeight(app)))
                } else {
                    val metrics = WindowMetrics.of(LocalWindowInfo.current.containerDpSize, isSidebarCollapsed = false)
                    CaptionButtons(app, metrics, app.hasMusic(), onPlaced = { captions = it })
                }
            },
            titleBarPlacement = TitleBarPlacement.Overlay(passThroughToContent = true),
        ) {
            val window = checkNotNull(LocalTaoWindow.current) { "Not in a window" }
            if (Host.current === WindowsHost) TaskbarButtons(app, window.nativeHandle)
            SideEffect {
                app.raiseWindow = {
                    window.setMinimized(false)
                    window.focus()
                }
            }
            val scope = rememberCoroutineScope()
            val layers = remember(window, app) { if (Host.isMac) SystemLayers(window.nativeHandle, scope, app::isCovered) else null }
            CompositionLocalProvider(
                LocalWindowDrag provides Modifier.windowDragArea(),
                LocalSystemLayers provides layers,
                LocalCaptions provides captions,
            ) { AppContent(app) }
        }
    }
}

@Composable
private fun titleBarHeight(app: AppState) = if (app.mode == WindowMode.Library && app.hasMusic()) {
    WindowMetrics.of(LocalWindowInfo.current.containerDpSize, isSidebarCollapsed = false).toolbar
} else {
    WindowMetrics.TrafficLights.height
}

/** The bounds to come back to. A maximized window keeps the ones that it had before. */
private fun WindowState.bounds(last: WindowBounds?): WindowBounds? {
    val position = position
    if (placement != WindowPlacement.Floating) return last?.copy(isMaximized = placement == WindowPlacement.Maximized)
    if (position is WindowPosition.Absolute) return WindowBounds(position.x.value, position.y.value, size.width.value, size.height.value)
    // Wayland tells nobody where a window is, and puts it where it wants.
    return if (Host.current === LinuxHost) WindowBounds(last?.x ?: 0f, last?.y ?: 0f, size.width.value, size.height.value) else last
}

/** macOS makes a window smaller that is larger than the screen. Elsewhere its header would lie above it, as on many laptops. */
private fun firstSize(): DpSize {
    val size = WindowMetrics.DefaultWindow
    val screen = if (Host.isMac) null else TaoMonitors.all().firstOrNull { it.isPrimary }?.workAreaDp()
    return if (screen == null) size else DpSize(minOf(size.width, screen.width), minOf(size.height, screen.height))
}

/** False when the screen that the window was on is gone, or its top edge can't be reached. */
private fun isOnScreen(window: WindowBounds): Boolean = TaoMonitors.all().any { monitor ->
    val scale = monitor.scaleFactor
    val area = monitor.workAreaPx
    val middle = (window.x + window.width / 2) * scale
    val top = window.y * scale
    middle >= area.left && middle < area.right && top >= area.top && top < area.bottom - MIN_VISIBLE * scale
}

private const val MIN_VISIBLE = 60
