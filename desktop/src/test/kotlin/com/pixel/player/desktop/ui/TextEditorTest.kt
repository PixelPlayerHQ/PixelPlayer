package com.pixel.player.desktop.ui

import androidx.compose.foundation.text.input.InputTransformation
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.platform.ClipEntry
import androidx.compose.ui.platform.Clipboard
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.ui.components.Anchor
import com.pixel.player.desktop.ui.components.TextEditor
import java.awt.datatransfer.StringSelection
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Test

@OptIn(ExperimentalComposeUiApi::class)
class TextEditorTest {
    private class FakeClipboard : Clipboard {
        var entry: ClipEntry? = null
        override suspend fun getClipEntry() = entry
        override suspend fun setClipEntry(clipEntry: ClipEntry?) {
            entry = clipEntry
        }
    }

    private val clipboard = FakeClipboard()
    private fun editor(text: TextFieldState, transformation: InputTransformation? = null) =
        TextEditor(Anchor(), text, transformation, clipboard, CoroutineScope(Dispatchers.Unconfined))

    @Test
    fun `cut, paste, copy and select all change what the field shows`() {
        val text = TextFieldState("late night")
        val editor = editor(text)
        editor.cut()
        assertThat(text.text.toString()).isEqualTo("late night")
        editor.selectAll()
        editor.cut()
        assertThat(text.text.toString()).isEmpty()
        editor.paste()
        editor.paste()
        assertThat(text.text.toString()).isEqualTo("late nightlate night")
        editor.undo()
        assertThat(text.text.toString()).isEqualTo("late night")
        editor.redo()
        assertThat(text.text.toString()).isEqualTo("late nightlate night")
    }

    @Test
    fun `pasted lines become one, and what a field does not take stays out`() {
        clipboard.entry = ClipEntry(StringSelection("  one\r\n two\n"))
        val text = TextFieldState()
        editor(text).paste()
        assertThat(text.text.toString()).isEqualTo("one two")
        editor(text, InputTransformation { if (length > 10) revertAllChanges() }).paste()
        assertThat(text.text.toString()).isEqualTo("one two")
    }
}
