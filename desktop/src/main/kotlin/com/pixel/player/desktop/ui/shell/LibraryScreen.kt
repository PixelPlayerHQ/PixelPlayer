package com.pixel.player.desktop.ui.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.DragLabel
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.popupSurface
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.ScreenHost
import kotlinx.coroutines.delay

/**
 * The main window: sidebar and toolbar around the library surface, the side panel, the transport.
 * Each is a clipped layer, so that a hover in one repaints nothing of the others.
 */
@Composable
fun LibraryScreen(app: AppState) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val panel = app.settings.value.panel
    val contentWidth = metrics.contentWidth(isPanelOpen = panel != null)
    Box(Modifier.fillMaxSize()) {
        Sidebar(app, Modifier.size(metrics.sidebar, metrics.window.height - metrics.footer).clipToBounds())
        Toolbar(
            app,
            Modifier.offset(x = metrics.sidebar).size(metrics.window.width - metrics.sidebar - metrics.gap, metrics.toolbar).clipToBounds(),
        )
        Box(
            Modifier
                .offset(metrics.sidebar, metrics.toolbar)
                .size(contentWidth, metrics.contentHeight)
                .clip(RoundedCornerShape(metrics.corner))
                .drawBehind { drawRect(palette[ColorRole.Surface]) },
        ) {
            CompositionLocalProvider(LocalContentWidth provides contentWidth) { ScreenHost(app) }
        }
        SlidingPanel(
            app,
            panel,
            Modifier
                .offset(metrics.window.width - metrics.gap - metrics.panel, metrics.toolbar)
                .size(metrics.panel, metrics.contentHeight),
        )
        TransportBar(
            app,
            Modifier.offset(y = metrics.window.height - metrics.footer).size(metrics.window.width, metrics.footer).clipToBounds(),
        )
        PlaybackError(app, Modifier.align(Alignment.BottomCenter).padding(bottom = metrics.footer + 16.dp))
        DragLabel(app.drag)
    }
}

/** Says for a moment which song could not be played. */
@Composable
private fun PlaybackError(app: AppState, modifier: Modifier) {
    val playback by app.player.state.collectAsState()
    var message by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(playback.error) {
        message = playback.error
        delay(ERROR_MS)
        message = null
    }
    val text = message ?: return
    Box(modifier.widthIn(max = 480.dp).popupSurface().padding(horizontal = 18.dp, vertical = 12.dp)) {
        Label(text, Type.Menu, ColorRole.Ink, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, maxLines = 3)
    }
}

private const val ERROR_MS = 6_000L

/** Fades and slides the panel. The surface beside it has its final width from the first frame on. */
@Composable
private fun SlidingPanel(app: AppState, tab: PanelTab?, modifier: Modifier) {
    val shown = animateFloatAsState(if (tab != null) 1f else 0f, tween(Motion.PANEL, easing = Motion.Easing))
    val isVisible by remember { derivedStateOf { shown.value > 0f } }
    // While it closes, it still shows what it did.
    val last = remember { arrayOf(tab ?: PanelTab.Queue) }
    if (tab != null) last[0] = tab
    if (tab == null && !isVisible) return
    SidePanel(
        app,
        last[0],
        modifier.graphicsLayer {
            alpha = shown.value
            translationX = (1f - shown.value) * SLIDE.toPx()
        },
    )
}

private val SLIDE = 16.dp
