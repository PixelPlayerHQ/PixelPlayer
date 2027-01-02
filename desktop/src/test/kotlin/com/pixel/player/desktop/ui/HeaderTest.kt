package com.pixel.player.desktop.ui

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.unit.dp
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.desktop.Host
import com.pixel.player.desktop.LinuxHost
import com.pixel.player.desktop.WindowsHost
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.ui.components.MenuEntry
import org.junit.jupiter.api.Test

/** The smallest window, with the places of design/PLATFORMS.md. */
class HeaderTest {
    private fun stage(host: Host, captions: Captions, test: Stage.() -> Unit) = Stage(900, 600, isDark = true, host = host, captions = captions).use {
        it.settle()
        it.test()
    }

    private val Stage.menu get() = app.menus.current?.entries?.filterIsInstance<MenuEntry.Item>()?.map { it.text }

    @Test
    fun `the tools end before the buttons of the window`() {
        val places = listOf(
            Triple(WindowsHost, Captions(right = 138.dp), listOf(291, 495, 535, 750)),
            Triple(LinuxHost, Captions(right = 42.dp), listOf(291, 588, 631, 846)),
            Triple(LinuxHost, Captions(left = 118.dp), listOf(291, 588, 677, 892)),
        )
        for ((host, captions, x) in places) stage(host, captions) {
            val (searchStart, searchEnd, toolsStart, toolsEnd) = x
            for ((place, isIn) in listOf(searchStart - 4 to false, searchStart + 4 to true, searchEnd - 4 to true, searchEnd + 4 to false)) {
                click(400, 300)
                click(place, 27)
                assertWithMessage("$captions, search at $place").that(app.isEditing).isEqualTo(isIn)
            }
            click(toolsStart + 19, 27)
            assertWithMessage("$captions").that(app.navigator.current.screen).isEqualTo(Screen.Equalizer)
            click(toolsEnd - 19, 27)
            assertWithMessage("$captions").that(menu).contains(Strings.NewPlaylist)
        }
    }

    @Test
    fun `the main menu and its keys do what a Mac has in its menu bar`() = stage(WindowsHost, Captions(right = 138.dp)) {
        var fullScreens = 0
        var quits = 0
        app.window = WindowCommands(isFullScreen = false, { fullScreens++ }, { quits++ })
        press(Key.F10)
        assertThat(menu).containsExactly(
            Strings.NewPlaylist, Strings.ImportPlaylist, Strings.AddMusicFolder, Strings.AddServerMenu, Strings.ScanAgain,
            Strings.EnterFullScreen, Strings.Settings, Strings.AboutApp, Strings.Quit,
        ).inOrder()
        press(Key.F10)
        assertThat(app.menus.isOpen).isFalse()
        press(Key.F11)
        assertThat(fullScreens).isEqualTo(1)
        press(Key.Two, isCtrl = true)
        assertThat(app.navigator.current.screen).isEqualTo(Screen.Albums)
        press(Key.DirectionLeft, isAlt = true)
        assertThat(app.navigator.current.screen).isEqualTo(Screen.Songs)
        press(Key.F, isCtrl = true)
        assertThat(app.isEditing).isTrue()
        press(Key.Escape)

        press(Key.M, isCtrl = true, isShift = true)
        assertThat(app.mode).isEqualTo(WindowMode.Mini)
        press(Key.W, isCtrl = true)
        assertThat(app.mode).isEqualTo(WindowMode.Library)
        assertThat(quits).isEqualTo(0)
        press(Key.W, isCtrl = true)
        assertThat(quits).isEqualTo(1)
    }

    @Test
    fun `a secondary click on a text field offers what it can do`() = stage(WindowsHost, Captions(right = 138.dp)) {
        press(Key.F, isCtrl = true)
        press(Key.F, isCtrl = true)
        click(350, 27, PointerButton.Secondary)
        assertThat(menu).containsExactly(Strings.Paste)
        app.menus.dismiss()
        settle()
        app.search("way")
        settle()
        click(350, 27, PointerButton.Secondary)
        assertThat(menu).containsAtLeast(Strings.Paste, Strings.SelectAll)
        app.menus.choose(app.menus.current!!.entries.filterIsInstance<MenuEntry.Item>().single { it.text == Strings.SelectAll })
        settle()
        click(350, 27, PointerButton.Secondary)
        assertThat(menu).containsAtLeast(Strings.Cut, Strings.Copy, Strings.Paste)
    }

    @Test
    fun `a Mac leaves the keys of its menu bar alone`() = Stage(900, 600, isDark = true).use {
        it.settle()
        it.press(Key.F10)
        it.press(Key.Two, isMeta = true)
        assertThat(it.app.menus.isOpen).isFalse()
        assertThat(it.app.navigator.current.screen).isEqualTo(Screen.Songs)
    }
}
