package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.ui.lyrics.lastStartedAt
import com.pixel.player.desktop.ui.screens.FolderIntake
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.condition.DisabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class ScreensTest {

    private fun stage(playsBoutIt: Boolean = false, test: Stage.() -> Unit) =
        Stage(1280, 820, isDark = true, playsBoutIt = playsBoutIt).use { it.test() }

    private fun Stage.open(screen: Screen) {
        app.settings.update { copy(panel = null) }
        app.go(screen)
        settle()
    }

    private val Stage.equalizer get() = player.settings.value.equalizer

    @Test
    fun `a line counts from its start, and the last of several at once`() {
        val lines = listOf(1_000, 2_000, 2_000, 5_000).map { SyncedLine(it, "") }
        assertThat(listOf(0L, 999L, 1_000L, 1_999L, 2_000L, 4_999L, 9_000L).map(lines::lastStartedAt))
            .containsExactly(-1, -1, 0, 0, 2, 2, 3).inOrder()
        assertThat(emptyList<SyncedLine>().lastStartedAt(5)).isEqualTo(-1)
    }

    @Test
    fun `a click on a line plays from there, also after scrolling away`() = stage(playsBoutIt = true) {
        app.openNowPlaying()
        settle()
        click(800, 471)
        assertThat(player.position).isEqualTo(79_000)
        settle()
        scroll(1000, 400, 200f)
        settle()
        // The last line of the song, in the middle of the list at its end.
        click(800, 396)
        assertThat(player.position).isEqualTo(107_000)
    }

    @Test
    fun `a fader follows the pointer in whole decibels and stops at the end`() = stage {
        open(Screen.Equalizer)
        drag(x = 455, fromY = 393, toY = 320)
        assertThat(equalizer.bandsDb[0]).isEqualTo(10f)
        drag(x = 455, fromY = 320, toY = 100)
        assertThat(equalizer.bandsDb[0]).isEqualTo(12f)
        assertThat(equalizer.bandsDb.drop(1)).containsExactly(3f, 1f, -1f, -2f, 0f, 2f, 3f, 4f, 4f).inOrder()
        assertThat(equalizer.preampDb).isEqualTo(-4f)
    }

    @Test
    fun `a double click resets one fader and arrows move it`() = stage {
        open(Screen.Equalizer)
        click(455, 330)
        click(455, 330)
        assertThat(equalizer.bandsDb.take(2)).containsExactly(0f, 3f).inOrder()
        press(Key.DirectionUp)
        press(Key.DirectionUp)
        press(Key.DirectionDown)
        assertThat(equalizer.bandsDb.take(2)).containsExactly(1f, 3f).inOrder()
    }

    @Test
    fun `switched off, the equalizer keeps its values and ignores the faders`() = stage {
        open(Screen.Equalizer)
        val before = equalizer
        click(1207, 111)
        settle()
        drag(x = 455, fromY = 393, toY = 320)
        assertThat(equalizer).isEqualTo(before.copy(isEnabled = false))
    }

    @Test
    fun `identical files of an album play once`() = stage {
        open(Screen.Album(library.track(6).albumId))
        click(582, 302)
        assertThat(player.state.value.queue.map { it.track.title })
            .containsExactly("shot caller", "don’t panic", "independent", "soulless").inOrder()
    }

    /** Windows knows no such permissions. */
    @DisabledOnOs(OS.WINDOWS)
    @Test
    fun `first run takes readable folders and names a locked one`(@TempDir root: Path) = stage {
        library.state.value.folders.forEach(library::removeFolder)
        val intake = FolderIntake(app, CoroutineScope(Dispatchers.Unconfined))
        val song = Files.createFile(root.resolve("song.flac")).toString()
        val music = Files.createDirectory(root.resolve("Music")).toString()
        val locked = Files.createDirectory(root.resolve("Locked"))
        Files.setPosixFilePermissions(locked, PosixFilePermissions.fromString("---------"))

        runBlocking { intake.add(listOf(song)) }
        assertThat(intake.problem).isEqualTo(Strings.DropFoldersOnly)
        runBlocking { intake.add(listOf(locked.toString())) }
        assertThat(intake.problem).contains("Locked")
        assertThat(library.state.value.folders).isEmpty()
        runBlocking { intake.add(listOf(song, music)) }
        assertThat(intake.problem).isNull()
        assertThat(library.state.value.folders).containsExactly(music)
    }

    private fun Stage.drag(x: Int, fromY: Int, toY: Int) {
        hover(x, fromY)
        pointer(PointerEventType.Press, x, fromY, PointerButton.Primary, isPressed = true)
        for (y in fromY..toY step 4) pointer(PointerEventType.Move, x, y, PointerButton.Primary, isPressed = true)
        for (y in fromY downTo toY step 4) pointer(PointerEventType.Move, x, y, PointerButton.Primary, isPressed = true)
        pointer(PointerEventType.Move, x, toY, PointerButton.Primary, isPressed = true)
        pointer(PointerEventType.Release, x, toY, PointerButton.Primary)
        frame(500)
    }
}
