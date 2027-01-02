package com.pixel.player.desktop.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldBuffer
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.selectAll
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import androidx.compose.ui.text.TextRange
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The text field that has the keyboard, for the Edit menu or its own one. AppKit gives the shortcuts of a menu to
 * the menu alone, so that the field never sees them.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class)
class TextEditor(
    /** A press anywhere else takes the keyboard from the field. */
    val place: Anchor,
    internal val text: TextFieldState,
    private val transformation: InputTransformation?,
    private val clipboard: Clipboard,
    private val scope: CoroutineScope,
    /** Nothing leaves a field with a password. */
    val isSecret: Boolean = false,
) {
    fun undo() = text.undoState.undo()
    fun redo() = text.undoState.redo()
    fun selectAll() = text.edit { selectAll() }

    fun copy() {
        if (isSecret) return
        val selected = selected().ifEmpty { return }
        scope.launch { clipboard.setClipEntry(ClipEntry(StringSelection(selected))) }
    }

    fun cut() {
        if (isSecret || selected().isEmpty()) return
        copy()
        change { replaceSelection("") }
    }

    fun paste() {
        scope.launch {
            val copied = clipboard.getClipEntry()?.nativeClipEntry as? Transferable ?: return@launch
            if (!copied.isDataFlavorSupported(DataFlavor.stringFlavor)) return@launch
            val pasted = copied.getTransferData(DataFlavor.stringFlavor) as String
            // All fields have one line.
            change { replaceSelection(pasted.trim().replace(LineBreaks, " ")) }
        }
    }

    private fun selected(): String = text.text.substring(text.selection.min, text.selection.max)

    private fun change(edit: TextFieldBuffer.() -> Unit) = text.edit {
        edit()
        transformation?.run { transformInput() }
    }

    private fun TextFieldBuffer.replaceSelection(with: String) {
        val start = selection.min
        replace(start, selection.max, with)
        selection = TextRange(start + with.length)
    }

    private companion object {
        val LineBreaks = Regex("\\s*[\\r\\n]+\\s*")
    }
}
