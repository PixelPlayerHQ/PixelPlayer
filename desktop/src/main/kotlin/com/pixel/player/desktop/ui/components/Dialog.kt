package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.roundToIntRect
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.ui.Strings

/** Shows a [Dialog] about [target], and for a moment longer when that is null again. */
@Composable
fun <T : Any> DialogHost(target: T?, dialog: @Composable (T) -> Unit) {
    val floating = rememberFloating(target, FloatingMotion.Dialog) ?: return
    val menus = LocalMenus.current
    val origin = remember(floating) { menus.takeOrigin() }
    CompositionLocalProvider(LocalDialog provides OpenDialog(floating, origin)) { dialog(floating.value) }
}

/** [origin] is the middle of what opened it, null for the keyboard. */
@Immutable
private data class OpenDialog(val floating: Floating<*>, val origin: Offset?)

private val LocalDialog = staticCompositionLocalOf<OpenDialog> { error("Outside of a DialogHost") }

/** A dialog over the darkened window, in a [DialogHost]. [symbol] stands for what it is about. A press outside closes it, and Escape does through [com.pixel.player.desktop.ui.onShortcut]. */
@Composable
fun Dialog(
    title: String,
    onDismiss: () -> Unit,
    width: Dp = DialogWidth,
    symbol: Glyph? = null,
    sides: Dp = DialogPadding,
    ends: Dp = DialogPadding,
    content: @Composable ColumnScope.() -> Unit,
) {
    val (floating, origin) = LocalDialog.current
    val outside = if (floating.isLeaving) {
        Modifier
    } else {
        Modifier.pointerInput(onDismiss) {
            awaitEachGesture {
                val event = awaitPointerEvent()
                val isOutside = event.changes.none { it.isConsumed }
                event.changes.forEach { it.consume() }
                if (isOutside && event.type == PointerEventType.Press) onDismiss()
            }
        }
    }
    Box(
        Modifier.fillMaxSize().drawBehind { drawRect(Scrim, alpha = floating.shade.value) }.then(outside),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier
                .onPlaced { if (origin != null) floating.growFrom(origin, it.boundsInRoot().roundToIntRect()) }
                .then(floating.modifier())
                .popupSurface(23.dp)
                .pointerInput(Unit) { awaitEachGesture { awaitPointerEvent().changes.forEach { it.consume() } } }
                .width(width)
                .padding(horizontal = sides, vertical = ends),
        ) {
            Row(Modifier.padding(bottom = 23.dp), Arrangement.spacedBy(13.dp), Alignment.CenterVertically) {
                if (symbol != null) Symbol(symbol)
                Label(title, Type.DialogTitle, ColorRole.Ink, Modifier.weight(1f).semantics { heading() }, maxLines = 3)
                // Its icon ends where the content does.
                IconButton(Glyph.Close, Strings.Close, onDismiss, Modifier.offset(x = 7.dp))
            }
            content()
        }
    }
}

@Composable
private fun Symbol(glyph: Glyph) {
    val palette = LocalPalette.current
    Box(
        Modifier.size(46.dp).drawBehind { drawRoundRect(palette[ColorRole.Primary], cornerRadius = CornerRadius(16.dp.toPx())) },
        Alignment.Center,
    ) { Icon(glyph, 24.dp, ColorRole.OnPrimary.producer()) }
}

/** The buttons at the end of a dialog. */
@Composable
fun DialogButtons(content: @Composable () -> Unit) {
    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp, Alignment.End), Alignment.CenterVertically) { content() }
}

val DialogWidth = 380.dp
val DialogPadding = 24.dp
private val Scrim = Color(0x72080715)
