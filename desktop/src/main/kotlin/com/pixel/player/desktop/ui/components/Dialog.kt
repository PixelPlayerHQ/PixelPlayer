package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.Type

/** A dialog over the darkened window. A press outside closes it, and Escape does through [com.pixel.player.desktop.ui.onShortcut]. */
@Composable
fun Dialog(title: String, onDismiss: () -> Unit, width: Dp = DialogWidth, content: @Composable ColumnScope.() -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind { drawRect(Scrim) }
            .pointerInput(onDismiss) {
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
                .width(width)
                .padding(DialogPadding),
        ) {
            Label(title, Type.DialogTitle, ColorRole.Ink, Modifier.padding(bottom = 16.dp).semantics { heading() }, maxLines = 3)
            content()
        }
    }
}

/** The buttons at the end of a dialog. */
@Composable
fun DialogButtons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { content() }
}

val DialogWidth = 380.dp
val DialogPadding = 24.dp
private val Scrim = Color(0x72080715)
