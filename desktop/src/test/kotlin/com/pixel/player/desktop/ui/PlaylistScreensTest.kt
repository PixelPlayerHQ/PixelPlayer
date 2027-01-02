package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.preview.SampleLibrary
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.ui.playlists.PlaylistDialog
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test

/** At 1280 x 820. The rows of a playlist are 44 high and the first one starts at 381. */
class PlaylistScreensTest {

    private fun stage(screen: Screen = Screen.Songs, hasPanel: Boolean = false, test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        if (!hasPanel) it.app.settings.update { copy(panel = null) }
        it.app.go(screen)
        it.settle()
        it.test()
    }

    private fun row(number: Int) = 381 + 44 * number - 22
    private fun Stage.titles(id: Long) = runBlocking { library.playlists.entries(id).map { it.track.title } }
    private val Stage.shown get() = app.table!!.tracks.map { it.title }
    private val Stage.screen get() = app.navigator.current.screen
    private val Stage.names get() = library.playlists.state.value.all.map { it.name }

    private fun Stage.drag(fromX: Int, fromY: Int, toX: Int, toY: Int) {
        hover(fromX, fromY)
        pointer(PointerEventType.Press, fromX, fromY, PointerButton.Primary, isPressed = true)
        for (step in 1..5) {
            val x = fromX + (toX - fromX) * step / 5
            pointer(PointerEventType.Move, x, fromY + (toY - fromY) * step / 5, PointerButton.Primary, isPressed = true)
        }
        pointer(PointerEventType.Release, toX, toY, PointerButton.Primary)
        settle()
    }

    private fun Stage.undo() {
        app.notices.current!!.onAction()
        settle()
    }

    @Test
    fun `the plus asks for a name and opens the new playlist`() = stage {
        click(180, 395)
        settle()
        press(Key.Enter)
        assertThat(app.playlists.dialog).isNotNull()
        press(Key.Spacebar)
        assertThat(player.state.value.isPlaying).isTrue()
        press(Key.Escape)
        settle()
        assertThat(app.playlists.dialog).isNull()
        app.playlists.startNew(name = "  Road trip ")
        settle()
        press(Key.Enter)
        settle()
        assertThat(names.last()).isEqualTo("Road trip")
        assertThat(screen).isEqualTo(Screen.Playlist(library.playlists.state.value.all.last().id))
        assertThat(app.isEditing).isFalse()
    }

    @Test
    fun `songs dropped on a playlist of the sidebar go to its end once`() = stage {
        val before = titles(ON_THE_ROAD)
        click(600, 183 + 20)
        press(Key.DirectionDown, isShift = true)
        drag(600, 183 + 20, 100, 580)
        assertThat(titles(ON_THE_ROAD)).isEqualTo(before + "Low (sun) pt2")
        assertThat(before).contains("fading kite")
        drag(600, 183 + 20, 100, 580)
        assertThat(titles(ON_THE_ROAD)).hasSize(before.size + 1)
        // The notice offers the copy.
        undo()
        assertThat(titles(ON_THE_ROAD)).hasSize(before.size + 3)
        app.go(Screen.Playlist(ON_THE_ROAD))
        settle()
        press(Key.MoveEnd)
        settle()
        assertThat(app.table!!.selected().map { it.title }).containsExactly("fading kite")
    }

    @Test
    fun `rows of a playlist move by dragging and by Option and an arrow`() = stage(Screen.Playlist(LATE_NIGHT)) {
        val before = shown
        drag(GRIP, row(1), GRIP, row(3) + 15)
        assertThat(shown).isEqualTo(listOf(before[1], before[2], before[0]) + before.drop(3))
        press(Key.DirectionUp, isAlt = true)
        settle()
        assertThat(shown).isEqualTo(listOf(before[1], before[0], before[2]) + before.drop(3))
        assertThat(titles(LATE_NIGHT)).isEqualTo(shown)
    }

    @Test
    fun `a sorted playlist keeps its order, which the number brings back`() = stage(Screen.Playlist(LATE_NIGHT)) {
        val before = shown
        click(590, 358)
        settle()
        assertThat(app.table!!.tracks.first().artist).isEqualTo("Baby Kelp")
        drag(600, row(1), 600, row(3) + 15)
        press(Key.DirectionDown, isAlt = true)
        settle()
        assertThat(titles(LATE_NIGHT)).isEqualTo(before)
        click(257, 358)
        settle()
        assertThat(shown).isEqualTo(before)
    }

    @Test
    fun `a song goes into a playlist from the queue, and Backspace takes it out`() = stage(Screen.Playlist(LATE_NIGHT), hasPanel = true) {
        val before = shown
        // 'Way Out, the third of the queue. Beside it the header is smaller, and the first row starts at 316.
        drag(1100, 529, 500, 316 + 44 * 2)
        assertThat(shown).isEqualTo(before.take(2) + "'Way Out" + before.drop(2))
        click(500, 316 + 44 * 2 + 22)
        press(Key.Backspace)
        settle()
        assertThat(shown).isEqualTo(before)
        assertThat(app.selection.isEmpty).isTrue()
        undo()
        assertThat(shown).contains("'Way Out")
    }

    @Test
    fun `a deleted playlist leaves its page and comes back with Undo`() = stage(Screen.Playlist(LATE_NIGHT)) {
        val before = names
        app.playlists.delete(library.playlists.state.value.all.first())
        settle()
        assertThat(screen).isEqualTo(Screen.Songs)
        assertThat(names).isEqualTo(before.drop(1))
        click(699, 678)
        settle()
        assertThat(names).isEqualTo(before)
        assertThat(screen).isEqualTo(Screen.Playlist(LATE_NIGHT))
    }

    @Test
    fun `the queue is saved with the song that plays`() = stage(hasPanel = true) {
        click(1236, 375)
        settle()
        press(Key.Enter)
        settle()
        val dialog = app.playlists.dialog as PlaylistDialog.Create
        assertThat(dialog.tracks).isEqualTo(player.state.value.queue.map { it.track })
    }

    @Test
    fun `folders open, go back by their path and play what lies in them`() = stage(Screen.Folder(null)) {
        click(980, 220)
        settle()
        assertThat(screen).isEqualTo(Screen.Folder(SampleLibrary.MUSIC))
        assertThat(shown).hasSize(10)
        click(620, 220)
        settle()
        assertThat(screen).isEqualTo(Screen.Folder(SampleLibrary.MUSIC + "/Hip hop"))
        click(1070, 175)
        assertThat(player.state.value.queue.map { it.track.title }).isEqualTo(shown)
        click(370, 105)
        settle()
        assertThat(screen).isEqualTo(Screen.Folder(SampleLibrary.MUSIC))
    }

    private companion object {
        const val LATE_NIGHT = 1L
        const val ON_THE_ROAD = 2L
        const val GRIP = 245
    }
}
