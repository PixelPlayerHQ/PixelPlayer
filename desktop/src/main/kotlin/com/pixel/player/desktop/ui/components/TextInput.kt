package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicSecureTextField
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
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
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalClipboard
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.WindowsHost
import com.pixel.player.desktop.theme.ColorRole
import com.pixel.player.desktop.theme.LocalPalette
import com.pixel.player.desktop.theme.Type
import com.pixel.player.desktop.theme.producer
import com.pixel.player.desktop.theme.well
import com.pixel.player.desktop.ui.LocalApp
import com.pixel.player.desktop.ui.menu

/**
 * One line of text. While it has the keyboard, letters, Space and the arrows are its own.
 *
 * @param label its name for accessibility.
 * @param hint is shown while it is empty.
 * @param isSecret shows dots in place of the letters unless [isRevealed], and lets nobody copy them.
 * @param end comes behind the text, such as a button that clears it.
 */
@Composable
fun TextInput(
    text: TextFieldState,
    label: String,
    modifier: Modifier = Modifier,
    hint: String = "",
    glyph: Glyph? = null,
    height: Dp = 38.dp,
    radius: Dp = height / 2,
    padding: Dp = 15.dp,
    endPadding: Dp = padding,
    fill: ColorRole = ColorRole.Raised,
    focus: FocusRequester = remember { FocusRequester() },
    style: TextStyle = Type.Body,
    transformation: InputTransformation? = null,
    onEnter: (() -> Unit)? = null,
    isSecret: Boolean = false,
    isRevealed: Boolean = false,
    end: @Composable () -> Unit = {},
) {
    val app = LocalApp.current
    val palette = LocalPalette.current
    val anchor = rememberAnchor()
    val clipboard = LocalClipboard.current
    val scope = rememberCoroutineScope()
    val editor = remember(text, transformation, clipboard) { TextEditor(anchor, text, transformation, clipboard, scope, isSecret) }
    var isFocused by remember { mutableStateOf(false) }
    DisposableEffect(app, editor) { onDispose { app.stopEditing(editor) } }
    Row(
        modifier
            .then(anchor.modifier)
            .height(height)
            .drawBehind {
                val corner = CornerRadius(radius.toPx())
                // On a light dialog the surface alone would not show.
                val isPale = fill == ColorRole.Surface && !palette.colors.isDark
                if (isPale) {
                    val line = 1.dp.toPx()
                    drawRoundRect(palette[ColorRole.Line], cornerRadius = corner)
                    drawRoundRect(
                        palette.colors.well,
                        Offset(line, line),
                        Size(size.width - line * 2, size.height - line * 2),
                        CornerRadius(corner.x - line),
                    )
                } else {
                    drawRoundRect(palette[fill], cornerRadius = corner)
                }
                if (isFocused) {
                    val inset = 1.dp.toPx()
                    drawRoundRect(
                        palette[ColorRole.Primary],
                        Offset(inset, inset),
                        Size(size.width - inset * 2, size.height - inset * 2),
                        CornerRadius(corner.x - inset),
                        Stroke(inset * 2),
                    )
                }
            }
            .then(if (Host.isMac) Modifier else Modifier.editorMenu(editor, app.menus, focus))
            // The icon and the edges belong to the field too.
            .pointerInput(focus) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    focus.requestFocus()
                }
            }
            .padding(start = padding, end = endPadding),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (glyph != null) Icon(glyph, 20.dp, ColorRole.Text.producer())
        Box(Modifier.weight(1f), Alignment.CenterStart) {
            val field = Modifier
                .fillMaxWidth()
                .focusRequester(focus)
                .onFocusChanged {
                    isFocused = it.isFocused
                    if (it.isFocused) app.startEditing(editor) else app.stopEditing(editor)
                }
                .onPreviewKeyEvent { event ->
                    if (Host.current === WindowsHost && event.type == KeyEventType.KeyDown && event.isCtrlPressed && event.key == Key.Y) {
                        editor.redo()
                        return@onPreviewKeyEvent true
                    }
                    val isEnter = onEnter != null && (event.key == Key.Enter || event.key == Key.NumPadEnter)
                    if (isEnter && event.type == KeyEventType.KeyDown) onEnter()
                    isEnter
                }
                .semantics { contentDescription = label }
            val textStyle = style.forWindow().copy(color = palette[if (fill == ColorRole.Raised) ColorRole.Text else ColorRole.Ink])
            val cursor = SolidColor(palette[ColorRole.Primary])
            if (isSecret) {
                BasicSecureTextField(
                    text,
                    field,
                    inputTransformation = transformation,
                    textStyle = textStyle,
                    cursorBrush = cursor,
                    textObfuscationMode = if (isRevealed) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                )
            } else {
                BasicTextField(
                    text,
                    field,
                    inputTransformation = transformation,
                    textStyle = textStyle,
                    lineLimits = TextFieldLineLimits.SingleLine,
                    cursorBrush = cursor,
                )
            }
            if (text.text.isEmpty() && hint.isNotEmpty()) Label(hint, style, ColorRole.Muted)
        }
        end()
    }
}

/** The menu of the app on a secondary click, before the field shows one of its own. */
private fun Modifier.editorMenu(editor: TextEditor, menus: Menus, focus: FocusRequester) = pointerInput(editor) {
    awaitPointerEventScope {
        while (true) {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.type != PointerEventType.Press || !event.opensMenu) continue
            event.changes.forEach { it.consume() }
            focus.requestFocus()
            menus.openAt(editor.place.toRoot(event.changes.first().position), editor.menu())
        }
    }
}
