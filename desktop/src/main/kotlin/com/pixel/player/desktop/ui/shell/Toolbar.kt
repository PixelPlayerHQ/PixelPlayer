package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalMetrics
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.LocalWindowDrag
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.Icon
import com.pixel.player.desktop.ui.components.IconButton
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.ToggleIconButton

/** History, the library search and the tools, over the library surface and the side panel. */
@Composable
fun Toolbar(app: AppState, modifier: Modifier = Modifier) {
    val metrics = LocalMetrics.current
    val palette = LocalPalette.current
    Row(
        modifier.then(LocalWindowDrag.current),
        horizontalArrangement = Arrangement.spacedBy(if (metrics.isNarrow) 2.dp else 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(Glyph.Back, Strings.Back, app::back, size = ToolSize, isEnabled = app.navigator.canGoBack)
        IconButton(Glyph.Forward, Strings.Forward, app::forward, size = ToolSize, isEnabled = app.navigator.canGoForward)
        SearchField(
            app,
            Modifier
                .padding(start = if (metrics.isNarrow) 6.dp else 14.dp)
                .width((metrics.window.width * 0.33f).coerceAtMost(440.dp)),
        )
        Spacer(Modifier.weight(1f))
        val isEqualizer = app.navigator.current.screen == Screen.Equalizer && app.query.isBlank()
        ToggleIconButton(Glyph.Equalizer, Strings.Equalizer, isEqualizer, { app.go(Screen.Equalizer) }, size = ToolSize, iconSize = 21.dp)
        IconButton(Glyph.Mini, Strings.MiniPlayer, app::openMini, size = ToolSize, iconSize = 21.dp)
        Spacer(
            Modifier.padding(horizontal = 7.dp).size(1.dp, 20.dp).drawBehind { drawRect(palette[ColorRole.Line]) },
        )
        ToggleIconButton(
            Glyph.Queue, Strings.SidePanel, app.settings.value.panel != null, app::togglePanel,
            size = ToolSize, iconSize = 21.dp,
        )
        IconButton(Glyph.Expand, Strings.NowPlaying, app::openNowPlaying, size = ToolSize, iconSize = 21.dp)
    }
}

private val ToolSize = DpSize(38.dp, 38.dp)

@Composable
private fun SearchField(app: AppState, modifier: Modifier) {
    val palette = LocalPalette.current
    val text = rememberTextFieldState(app.query)
    val focus = remember { FocusRequester() }
    LaunchedEffect(text) { snapshotFlow { text.text.toString() }.collect(app::search) }
    LaunchedEffect(app, text) {
        snapshotFlow { app.query }.collect { if (it != text.text.toString()) text.setTextAndPlaceCursorAtEnd(it) }
    }
    LaunchedEffect(app, text) {
        app.searchRequests.collect {
            focus.requestFocus()
            text.edit { selectAll() }
        }
    }
    Row(
        modifier
            .then(app.editor.modifier)
            .height(38.dp)
            .drawBehind {
                val radius = CornerRadius(size.height / 2)
                drawRoundRect(palette[ColorRole.Raised], cornerRadius = radius)
                if (app.isEditing) {
                    val inset = 1.dp.toPx()
                    drawRoundRect(
                        palette[ColorRole.Primary],
                        Offset(inset, inset),
                        Size(size.width - inset * 2, size.height - inset * 2),
                        CornerRadius(radius.x - inset),
                        Stroke(inset * 2),
                    )
                }
            }
            // The icon and the edges belong to the field too.
            .pointerInput(focus) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    focus.requestFocus()
                }
            }
            .padding(horizontal = 15.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Glyph.Search, 20.dp, ColorRole.Text.producer())
        Box(Modifier.weight(1f), Alignment.CenterStart) {
            BasicTextField(
                text,
                Modifier
                    .fillMaxWidth()
                    .focusRequester(focus)
                    .onFocusChanged { app.isEditing = it.isFocused }
                    .semantics { contentDescription = Strings.SearchLibrary },
                textStyle = Type.Body.copy(color = palette[ColorRole.Text]),
                lineLimits = TextFieldLineLimits.SingleLine,
                cursorBrush = SolidColor(palette[ColorRole.Primary]),
            )
            if (text.text.isEmpty()) Label(Strings.SearchLibrary, Type.Body, ColorRole.Muted)
        }
        if (text.text.isEmpty()) {
            Label(Strings.SearchShortcut, Type.Shortcut, ColorRole.Muted)
        } else {
            IconButton(Glyph.Close, Strings.ClearSearch, { app.search("") }, size = DpSize(24.dp, 24.dp), iconSize = 14.dp)
        }
    }
}
