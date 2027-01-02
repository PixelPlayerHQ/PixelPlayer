package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.library.SmartList
import com.pixel.player.desktop.preview.SampleLibrary
import com.pixel.player.desktop.preview.Stage
import org.junit.jupiter.api.Test

/** The songs screen at 1280 x 820 with the queue open. Rows are 41 high, the first one starts at 183. */
class MainWindowTest {

    private fun stage(test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.settle()
        it.test()
    }

    private fun row(number: Int) = 183 + 41 * number - 20
    private val Stage.upcoming get() = player.state.value.run { queue.drop(index + 1).map { it.track.title } }
    private val Stage.selected get() = app.table!!.selected().map { it.title }

    private fun Stage.drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        pointer(PointerEventType.Press, fromX, fromY, PointerButton.Primary, isPressed = true)
        for (step in 1..5) {
            val x = fromX + (toX - fromX) * step / 5
            pointer(PointerEventType.Move, x, fromY + (toY - fromY) * step / 5, PointerButton.Primary, isPressed = true)
        }
        pointer(PointerEventType.Release, toX, toY, PointerButton.Primary)
        settle()
    }

    @Test
    fun `clicks and keys select one song, a range or single ones`() = stage {
        click(600, row(1))
        click(600, row(3), modifiers = PointerKeyboardModifiers(isShiftPressed = true))
        assertThat(selected).containsExactly("Luv (sic) pt2", "family ties", "Ribbon In the Sea").inOrder()
        click(600, row(2), modifiers = PointerKeyboardModifiers(isMetaPressed = true))
        assertThat(selected).containsExactly("Luv (sic) pt2", "Ribbon In the Sea").inOrder()
        press(Key.DirectionDown)
        assertThat(selected).containsExactly("Ribbon In the Sea")
        press(Key.DirectionDown, isShift = true)
        assertThat(selected).containsExactly("Ribbon In the Sea", "Dreiton").inOrder()
    }

    @Test
    fun `the keyboard lead stays on screen`() = stage {
        press(Key.MoveEnd)
        settle()
        assertThat(app.table!!.list.layoutInfo.visibleItemsInfo.last().index).isEqualTo(89)
        press(Key.MoveHome)
        settle()
        assertThat(app.table!!.list.firstVisibleItemIndex).isEqualTo(0)
    }

    @Test
    fun `a selection dropped between two queue rows lands there in its order`() = stage {
        val before = upcoming
        click(600, row(3))
        press(Key.DirectionDown, isShift = true)
        drag(600, row(3), 1100, 453)
        assertThat(upcoming).isEqualTo(before.take(1) + listOf("Ribbon In the Sea", "Dreiton") + before.drop(1))
    }

    @Test
    fun `a queue row moves by dragging, and the list stays where it is`() = stage {
        val before = upcoming
        drag(1100, 425, 1100, 560)
        assertThat(upcoming).isEqualTo(listOf(before[1], before[2], before[0]) + before.drop(3))
        click(1100, 425)
        assertThat(player.state.value.current!!.title).isEqualTo(before[1])
    }

    @Test
    fun `Escape goes back one thing at a time`() = stage {
        click(600, row(2), PointerButton.Secondary)
        app.search("hako")
        press(Key.Escape)
        assertThat(app.menus.isOpen).isFalse()
        assertThat(app.query).isEqualTo("hako")
        press(Key.Escape)
        assertThat(app.query).isEmpty()
        settle()
        click(600, row(2))
        press(Key.Escape)
        assertThat(app.selection.isEmpty).isTrue()
        assertThat(app.settings.value.panel).isNotNull()
        press(Key.Escape)
        assertThat(app.settings.value.panel).isNull()
    }

    @Test
    fun `Space belongs to the search field and to focused buttons before it plays or pauses`() = stage {
        click(540, 31)
        press(Key.Spacebar)
        assertThat(player.state.value.isPlaying).isTrue()
        click(600, row(2))
        press(Key.Spacebar)
        assertThat(player.state.value.isPlaying).isFalse()
        repeat(3) { press(Key.Tab) }
        press(Key.Spacebar)
        assertThat(app.navigator.current.screen).isEqualTo(Screen.Albums)
        assertThat(player.state.value.isPlaying).isFalse()
    }

    @Test
    fun `Back returns to the same rows, a new order starts at the top`() = stage {
        app.table!!.moveLeadTo(40, isRange = false)
        settle()
        val first = app.table!!.list.firstVisibleItemIndex
        app.go(Screen.Favorites)
        settle()
        press(Key.LeftBracket, isMeta = true)
        settle()
        assertThat(app.table!!.list.firstVisibleItemIndex).isEqualTo(first)
        click(510, 160)
        settle()
        assertThat(app.table!!.list.firstVisibleItemIndex).isEqualTo(0)
        assertThat(app.table!!.tracks.first().artist).isEqualTo("21 Savage")
    }

    /** The mini window draws one more frame after the mode changed, so every screen gets its size for a moment. */
    @Test
    fun `every screen survives the size of the mini window`() {
        val screens = listOf(
            Screen.Songs, Screen.Albums, Screen.Album(1), Screen.Artists, Screen.Favorites, Screen.Equalizer, Screen.Playlist(1),
            Screen.Playlist(3), Screen.Smart(SmartList.MostPlayed), Screen.Folder(null), Screen.Folder(SampleLibrary.MUSIC),
        )
        for ((width, height) in listOf(408 to 148, 1 to 1)) {
            for (screen in screens) {
                Stage(width, height, isDark = true).use {
                    it.app.go(screen)
                    it.settle()
                }
            }
            Stage(width, height, isDark = true).use {
                it.app.openNowPlaying()
                it.settle()
                it.app.openMini()
                it.settle()
                it.app.restore()
                it.library.state.value.folders.forEach(it.library::removeFolder)
                it.settle()
            }
        }
    }
}
