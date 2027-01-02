package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.preview.Stage
import org.junit.jupiter.api.Test

/** What is closed can be seen for a moment longer. By then it must not be in anyone's way. */
class FloatingTest {

    private fun stage(test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.settle()
        it.test()
    }

    private fun row(number: Int) = 183 + 41 * number - 20
    private val Stage.selected get() = app.table!!.selected().map { it.title }

    @Test
    fun `a click right after a menu closed goes to what is below`() = stage {
        click(600, row(2), PointerButton.Secondary)
        settle()
        press(Key.Escape)
        frame()
        click(300, row(4))
        assertThat(selected).containsExactly("Dreiton")
    }

    @Test
    fun `keys belong to the list again right after a menu closed`() = stage {
        click(600, row(2), PointerButton.Secondary)
        settle()
        press(Key.Escape)
        frame()
        press(Key.DirectionDown)
        assertThat(selected).containsExactly("Ribbon In the Sea")
    }

    @Test
    fun `a dialog that a menu opens has the keyboard`() = stage {
        click(600, row(2), PointerButton.Secondary)
        settle()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.Enter)
        settle()
        assertThat(app.info?.title).isEqualTo("family ties")
        press(Key.Enter)
        assertThat(app.info).isNull()
    }

    @Test
    fun `a click right after a dialog closed goes to what is below`() = stage {
        app.info = library.track(5)
        settle()
        press(Key.Escape)
        frame()
        click(300, row(4))
        assertThat(selected).containsExactly("Dreiton")
    }
}
