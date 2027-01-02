package com.pixel.player.desktop.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.pointer.PointerButton
import com.google.common.truth.Truth.assertThat
import com.pixel.player.desktop.preview.Stage
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.servers.ServerDialog
import kotlinx.coroutines.flow.update
import org.junit.jupiter.api.Test

/** At 1280 x 820. Above the songs of a server is a strip, so that their first row starts at 262. */
class ServerScreensTest {

    private fun stage(source: Long? = null, test: Stage.() -> Unit) = Stage(1280, 820, isDark = true).use {
        it.app.settings.update { copy(panel = null) }
        if (source != null) {
            it.library.servers.fill(downloaded = setOf(LUV_SIC))
            it.library.servers.select(source)
        }
        it.settle()
        it.test()
    }

    private val Stage.servers get() = library.servers.state.value.all
    private val Stage.screen get() = app.navigator.current.screen
    private fun row(number: Int) = 262 + 41 * number - 20
    private fun Stage.choose(text: String) {
        val item = app.menus.current!!.entries.filterIsInstance<MenuEntry.Item>().first { it.text == text }
        app.menus.dismiss()
        item.onClick()
        settle()
    }

    private fun Stage.type(text: String) {
        app.editor!!.text.setTextAndPlaceCursorAtEnd(text)
        settle()
    }

    @Test
    fun `a server is added only after a test of exactly what is typed`() = stage {
        app.servers.startAdding()
        settle()
        press(Key.Enter)
        settle()
        assertThat(app.servers.dialog).isNotNull()
        type("https://listen.example.com")
        press(Key.Tab)
        type("alex")
        press(Key.Tab)
        type("wrong")
        assertThat(app.editor!!.isSecret).isTrue()
        press(Key.Enter)
        press(Key.Enter)
        settle()
        assertThat(servers).isEmpty()

        type("right")
        press(Key.Enter)
        type("changed after the test")
        click(ADD_X, ADD_Y)
        settle()
        assertThat(servers).isEmpty()
        click(TEST_X, TEST_Y)
        settle()
        click(ADD_X, ADD_Y)
        settle()
        assertThat(servers.single().server.name).isEqualTo("listen.example.com")
        assertThat(app.servers.dialog).isNull()
        assertThat(app.isEditing).isFalse()
        assertThat(screen).isEqualTo(Screen.Songs)
        assertThat(library.state.value.source).isEqualTo(servers.single().server.id)
    }

    @Test
    fun `another source starts over with its own songs`() = stage(source = 1) {
        app.go(Screen.Albums)
        app.search("the")
        app.servers.showsDownloaded = true
        library.servers.select(0)
        settle()
        assertThat(screen).isEqualTo(Screen.Songs)
        assertThat(app.navigator.canGoBack).isFalse()
        assertThat(app.query).isEmpty()
        assertThat(app.servers.showsDownloaded).isFalse()
        app.go(Screen.Settings)
        library.servers.select(1)
        settle()
        assertThat(screen).isEqualTo(Screen.Settings)
    }

    @Test
    fun `offline only what is on this Mac plays`() = stage(source = OFFLINE) {
        app.play(listOf(library.track(3)), 0, "")
        // Read at once, as a slow machine draws longer than the notice stays.
        repeat(2) { click(400, row(2)) }
        assertThat(app.notices.current!!.text).isEqualTo(Strings.OfflineNotHere)
        settle()
        assertThat(player.state.value.current!!.id).isEqualTo(3)
        doubleClick(row(1))
        assertThat(player.state.value.current!!.id).isEqualTo(LUV_SIC)

        app.servers.showsDownloaded = true
        settle()
        assertThat(app.table!!.tracks.map { it.id }).containsExactly(LUV_SIC)
    }

    @Test
    fun `songs are downloaded and removed from their menu, which knows nothing of Finder`() = stage(source = 1) {
        click(400, row(2), PointerButton.Secondary)
        settle()
        assertThat(app.menus.current!!.entries.filterIsInstance<MenuEntry.Item>().map { it.text }).doesNotContain(Strings.ShowFile)
        choose(Strings.Download)
        val both = library.servers.files.value.downloaded
        assertThat(both).hasSize(2)
        click(400, row(2), PointerButton.Secondary)
        settle()
        choose(Strings.RemoveDownload)
        assertThat(library.servers.files.value.downloaded).containsExactly(LUV_SIC)
    }

    @Test
    fun `playlists of a server can be played and not changed`() = stage(source = 1) {
        library.playlists.state.update { state -> state.copy(all = state.all.map { it.copy(isFromServer = true) }) }
        val playlist = library.playlists.state.value.all.first()
        app.go(Screen.Playlist(playlist.id))
        settle()
        assertThat(app.table!!.order).isNull()
        val texts = app.playlists.menuOf(playlist).filterIsInstance<MenuEntry.Item>().map { it.text }
        assertThat(texts).containsAtLeast(Strings.Play, Strings.Download)
        assertThat(texts).containsNoneOf(Strings.Rename, Strings.DeletePlaylist)
    }

    @Test
    fun `removing a server asks first`() = stage(source = 1) {
        app.menus.open(Rect.Zero, app.servers.menuOf(servers.first()))
        settle()
        choose(Strings.RemoveServer)
        assertThat((app.servers.dialog as ServerDialog.Remove).server.name).isEqualTo("Home audio")
        press(Key.Escape)
        settle()
        assertThat(servers).hasSize(2)
        app.servers.remove(servers.first().server)
        assertThat(servers).hasSize(1)
    }

    /** Signs in to the first server as somebody else. */
    private fun Stage.signInAs(name: String) {
        app.servers.startSignIn(servers.first().server)
        settle()
        press(Key.Tab, isShift = true)
        type(name)
        press(Key.Tab)
        type("right")
        press(Key.Enter)
        settle()
        press(Key.Enter)
        settle()
    }

    @Test
    fun `another account asks before it deletes anything`() = stage(source = 1) {
        library.servers.loss = ServerLoss(downloads = 12, bytes = 340_000_000, favorites = 3)
        signInAs("bob")
        assertThat((app.servers.dialog as ServerDialog.ChangeAccount).loss.downloads).isEqualTo(12)
        assertThat(servers.first().server.userName).isEqualTo("alex")
        // Return is for Cancel.
        press(Key.Enter)
        settle()
        assertThat(app.servers.dialog).isNull()
        assertThat(servers.first().server.userName).isEqualTo("alex")
        assertThat(library.servers.discarded).isEqualTo(1)

        signInAs("bob")
        app.servers.changeAccount(app.servers.dialog as ServerDialog.ChangeAccount)
        settle()
        assertThat(app.servers.dialog).isNull()
        assertThat(servers.first().server.userName).isEqualTo("bob")
        assertThat(library.servers.discarded).isEqualTo(1)
    }

    @Test
    fun `another account with nothing to lose asks nothing`() = stage(source = 1) {
        signInAs("bob")
        assertThat(app.servers.dialog).isNull()
        assertThat(servers.first().server.userName).isEqualTo("bob")
    }

    private fun Stage.doubleClick(y: Int) {
        click(400, y)
        click(400, y)
        settle()
    }

    private companion object {
        const val LUV_SIC = 1L
        const val OFFLINE = 2L
        const val TEST_X = 506
        const val TEST_Y = 572
        const val ADD_X = 770
        const val ADD_Y = 655
    }
}
