package com.pixel.player.desktop.ui.shell

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Motion
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.DragLabel
import com.pixel.player.desktop.ui.PanelTab
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.ScreenHost

/** The main window: sidebar and toolbar around the library surface, the side panel, the transport. */
@Composable
fun LibraryScreen(app: AppState) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val panel = app.settings.value.panel
    val contentWidth = metrics.contentWidth(isPanelOpen = panel != null)
    Box(Modifier.fillMaxSize()) {
        Sidebar(app, Modifier.size(metrics.sidebar, metrics.window.height - metrics.footer))
        Toolbar(
            app,
            Modifier.offset(x = metrics.sidebar).size(metrics.window.width - metrics.sidebar - metrics.gap, metrics.toolbar),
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
            Modifier.offset(y = metrics.window.height - metrics.footer).size(metrics.window.width, metrics.footer),
        )
        DragLabel(app.drag)
    }
}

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
