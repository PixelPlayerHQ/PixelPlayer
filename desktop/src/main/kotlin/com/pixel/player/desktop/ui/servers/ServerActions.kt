package com.pixel.player.desktop.ui.servers

import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerException
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.server.ServerStatus
import com.pixel.player.desktop.server.TestedLogin
import com.pixel.player.desktop.server.isOnServer
import com.pixel.player.desktop.server.serverId
import com.pixel.player.desktop.ui.AppState
import com.pixel.player.desktop.ui.Screen
import com.pixel.player.desktop.ui.Strings
import com.pixel.player.desktop.ui.components.Glyph
import com.pixel.player.desktop.ui.components.MenuEntry
import com.pixel.player.desktop.ui.components.Notice
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/** What waits for an answer about a server. */
sealed interface ServerDialog {
    /** An address and a login: for a new server, or others for [server]. */
    class Login(val server: Server?) : ServerDialog
    class Rename(val server: Server) : ServerDialog

    /** Before [downloads] songs and the login are deleted. */
    class Remove(val server: Server, val downloads: Int) : ServerDialog

    /** [tested] is another account than that of [server], for which [loss] would be deleted. */
    class ChangeAccount(val server: Server, internal val tested: TestedLogin, val loss: ServerLoss) : ServerDialog
}

/** What buttons and menus do with servers and the songs on them. */
@Stable
class ServerActions(private val app: AppState, private val scope: CoroutineScope) {
    private val servers get() = app.library.servers

    var dialog: ServerDialog? by mutableStateOf(null)
        private set

    /** Songs shows only what was downloaded. */
    var showsDownloaded: Boolean by mutableStateOf(false)

    fun dismiss() {
        (dialog as? ServerDialog.ChangeAccount)?.let { servers.discard(it.tested) }
        dialog = null
    }

    fun startAdding() {
        dialog = ServerDialog.Login(null)
    }

    fun startSignIn(server: Server) {
        dialog = ServerDialog.Login(server)
    }

    /** Keeps what was tested in the dialog, which stays open when that does not work. */
    @Throws(ServerException::class)
    suspend fun finish(login: ServerDialog.Login, tested: TestedLogin) {
        val server = login.server
        val loss = if (server != null) servers.change(server.id, tested) else servers.add(tested).let { null }
        when {
            server == null || loss == null -> if (dialog === login) dismiss()
            dialog === login -> dialog = ServerDialog.ChangeAccount(server, tested, loss)
            // Nobody is there any more to ask.
            else -> servers.discard(tested)
        }
        if (server == null) app.go(Screen.Songs)
    }

    /** Deletes what [change] tells about. */
    fun changeAccount(change: ServerDialog.ChangeAccount) {
        dialog = null
        scope.launch {
            try {
                servers.change(change.server.id, change.tested, mayLose = true)
            } catch (e: ServerException) {
                servers.discard(change.tested)
                app.notices.show(Notice(Strings.problem(e.problem)))
            }
        }
    }

    fun rename(server: Server, name: String) {
        dismiss()
        if (name.isNotBlank()) servers.rename(server.id, name.trim())
    }

    fun remove(server: Server) {
        dismiss()
        servers.remove(server.id)
    }

    /** Whether [track] would play now: it is on this computer, or its server answers. */
    fun isPlayable(track: Track): Boolean =
        !track.isOnServer || servers.files.value.isHere(track.id) || servers.state.value[track.serverId]?.isReachable == true

    /** False after saying why [track] can't play. */
    fun checkPlayable(track: Track): Boolean = isPlayable(track).also { if (!it) app.notices.show(Notice(Strings.OfflineNotHere)) }

    private fun download(tracks: List<Track>) {
        val files = servers.files.value
        val missing = tracks.filter { it.isOnServer && it.id !in files.downloaded && it.id !in files.loading }
        when {
            missing.isEmpty() -> Unit
            missing.none { it.id in files.cached || servers.state.value[it.serverId]?.isReachable == true } -> app.notices.show(Notice(Strings.ReconnectToDownload))
            else -> {
                servers.download(missing)
                app.notices.show(Notice(Strings.downloading(missing.size)))
            }
        }
    }

    // Menus

    /** For songs that are on screen. Nothing for songs of this computer. */
    fun entriesFor(tracks: List<Track>): List<MenuEntry> {
        val remote = tracks.filter { it.isOnServer }
        if (remote.isEmpty()) return emptyList()
        val files = servers.files.value
        val (kept, missing) = remote.partition { it.id in files.downloaded || it.id in files.loading }
        return buildList {
            if (missing.isNotEmpty()) add(MenuEntry.Item(Strings.Download, glyph = Glyph.Download) { download(missing) })
            if (kept.isNotEmpty()) {
                val text = when {
                    kept.all { it.id in files.loading } -> Strings.CancelDownload
                    kept.size == 1 -> Strings.RemoveDownload
                    else -> Strings.RemoveDownloads
                }
                add(MenuEntry.Item(text, glyph = Glyph.Minus) { servers.removeDownloads(kept) })
            }
        }
    }

    /** For an album, a playlist and everything else whose songs [load] has to read first. */
    fun entriesFor(load: suspend () -> List<Track>): List<MenuEntry> {
        if (app.library.state.value.source == 0L) return emptyList()
        val files = servers.files.value
        return buildList {
            add(MenuEntry.Item(Strings.Download, glyph = Glyph.Download) { scope.launch { download(load()) } })
            if (files.downloaded.isNotEmpty() || files.loading.isNotEmpty()) {
                add(MenuEntry.Item(Strings.RemoveDownloads, glyph = Glyph.Minus) { scope.launch { servers.removeDownloads(load()) } })
            }
        }
    }

    fun sourceMenu(): List<MenuEntry> {
        val source = app.library.state.value.source
        return buildList {
            add(MenuEntry.Title(Strings.MusicSources))
            add(MenuEntry.Item(Strings.ThisDevice, detail = Strings.LocalFolders, isChecked = source == 0L, glyph = Glyph.Computer, isSource = true) { open(0) })
            for (status in servers.state.value.all) {
                val service = Strings.service(status.server)
                val detail = if (status.isReachable) service else "$service · ${Strings.serverState(status)}"
                add(
                    MenuEntry.Item(status.server.name, detail = detail, isChecked = source == status.server.id, glyph = Glyph.Server, isSource = true) {
                        open(status.server.id)
                    },
                )
            }
            add(MenuEntry.Divider)
            add(MenuEntry.Item(Strings.AddServer, glyph = Glyph.Add) { startAdding() })
            add(MenuEntry.Item(Strings.AddMusicFolder, glyph = Glyph.Folders) { app.addFolder() })
        }
    }

    fun menuOf(status: ServerStatus): List<MenuEntry> {
        val server = status.server
        return buildList {
            add(MenuEntry.Title(server.name))
            add(MenuEntry.Item(Strings.OpenLibrary, glyph = Glyph.Songs) { openLibrary(server.id) })
            if (status.isOffline) {
                add(MenuEntry.Item(Strings.GoOnline, glyph = Glyph.Server) { servers.setOffline(server.id, false) })
            } else {
                add(MenuEntry.Item(Strings.RefreshLibrary, glyph = Glyph.Reset) { servers.sync(server.id) })
                add(MenuEntry.Item(Strings.WorkOffline, glyph = Glyph.Server) { servers.setOffline(server.id, true) })
            }
            add(MenuEntry.Divider)
            add(MenuEntry.Item(Strings.EditLogin, glyph = Glyph.Edit) { startSignIn(server) })
            add(MenuEntry.Item(Strings.Rename, glyph = Glyph.Edit) { dialog = ServerDialog.Rename(server) })
            add(MenuEntry.Divider)
            add(MenuEntry.Item(Strings.RemoveServer, glyph = Glyph.Trash) { scope.launch { dialog = ServerDialog.Remove(server, downloadsOf(server)) } })
        }
    }

    private suspend fun downloadsOf(server: Server): Int =
        servers.files.value.downloaded.count { app.library.track(it)?.serverId == server.id }

    private fun open(source: Long) {
        if (app.library.state.value.source != source) servers.select(source)
    }

    private fun openLibrary(source: Long) {
        open(source)
        app.go(Screen.Songs)
    }
}
