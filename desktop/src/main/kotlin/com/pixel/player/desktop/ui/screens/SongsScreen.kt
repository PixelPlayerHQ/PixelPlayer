package com.pixel.player.desktop.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pixel.player.desktop.library.TrackFilter
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.components.Label

/** The heading of a library screen: title, a quiet count behind it, and [actions] at the end. */
@Composable
fun ScreenHeading(title: String, summary: String, actions: @Composable () -> Unit) {
    val metrics = LocalMetrics.current
    val width = LocalContentWidth.current
    val isNarrow = width <= 690.dp
    Row(
        Modifier
            .fillMaxWidth()
            .height(if (metrics.isWide) 96.dp else if (metrics.isShort) 66.dp else 82.dp)
            .padding(
                start = if (metrics.isWide) 32.dp else if (isNarrow) 20.dp else 27.dp,
                end = if (metrics.isWide) 24.dp else if (isNarrow) 13.dp else 20.dp,
            ),
        horizontalArrangement = Arrangement.spacedBy(if (isNarrow) 5.dp else 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val size = when {
            width <= 474.dp -> 28.sp
            isNarrow -> 33.sp
            metrics.isWide -> 43.sp
            else -> 38.sp
        }
        Label(title, Type.Section.copy(fontSize = size), ColorRole.Ink, Modifier.weight(1f, fill = false))
        if (width > 584.dp) Label(summary, Type.Summary, ColorRole.Muted, Modifier.padding(start = 6.dp, top = 7.dp))
        Spacer(Modifier.weight(0.001f))
        actions()
    }
}

/** A table of songs: the library, favorites, one artist or the results for [query]. */
@Composable
fun SongsScreen(app: AppState, title: String, filter: TrackFilter, query: String = "") {
    ScreenHeading(title, "") {}
}
