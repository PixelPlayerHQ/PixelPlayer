package com.pixel.player.desktop.ui.shell

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Label
import com.pixel.player.desktop.ui.components.PillButton
import com.pixel.player.desktop.ui.components.popupSurface

/** What the file says about a song. Escape and a press outside close it. */
@Composable
fun SongInfoDialog(track: Track, onDismiss: () -> Unit) {
    val done = remember { FocusRequester() }
    LaunchedEffect(track) { done.requestFocus() }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Scrim) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val event = awaitPointerEvent()
                    val isOutside = event.changes.none { it.isConsumed }
                    event.changes.forEach { it.consume() }
                    if (isOutside && event.type == PointerEventType.Press) onDismiss()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .popupSurface()
                .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } } }
                .width(380.dp)
                .padding(24.dp),
        ) {
            Label(track.title, Type.DialogTitle, ColorRole.Ink, Modifier.padding(bottom = 16.dp), maxLines = 3)
            Label(Strings.songFacts(track), Type.Body, ColorRole.Text, Modifier.padding(bottom = 12.dp), maxLines = 6)
            Label(track.path, Type.MenuHint, ColorRole.Muted, Modifier.padding(bottom = 20.dp), maxLines = 4)
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                PillButton(
                    Strings.Done,
                    onDismiss,
                    ColorRole.OnPrimary.producer(),
                    Modifier.focusRequester(done),
                    fill = ColorRole.Primary.producer(),
                )
            }
        }
    }
}

private val Scrim = Color(0x72080715)
