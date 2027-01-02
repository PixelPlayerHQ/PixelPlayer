package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.screens.LocalContentWidth
import com.pixel.player.desktop.ui.screens.ScreenHost

/** The main window: sidebar and toolbar around the library surface, the side panel, the transport. */
@Composable
fun LibraryScreen(app: AppState) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    val contentWidth = metrics.contentWidth(isPanelOpen = app.settings.value.panel != null)
    val corner = RoundedCornerShape(metrics.corner)
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .offset(metrics.sidebar, metrics.toolbar)
                .size(contentWidth, metrics.contentHeight)
                .clip(corner)
                .drawBehind { drawRect(palette[ColorRole.Surface]) },
        ) {
            CompositionLocalProvider(LocalContentWidth provides contentWidth) { ScreenHost(app) }
        }
    }
}
