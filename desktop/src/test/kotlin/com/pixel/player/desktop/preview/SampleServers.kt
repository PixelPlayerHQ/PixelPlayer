package com.pixel.player.desktop.preview

import com.pixel.player.desktop.model.Track
import com.pixel.player.desktop.server.Server
import com.pixel.player.desktop.server.ServerDetails
import com.pixel.player.desktop.server.ServerException
import com.pixel.player.desktop.server.ServerFiles
import com.pixel.player.desktop.server.ServerKind
import com.pixel.player.desktop.server.ServerLoss
import com.pixel.player.desktop.server.ServerLogin
import com.pixel.player.desktop.server.ServerProblem
import com.pixel.player.desktop.server.ServerStatus
import com.pixel.player.desktop.server.Servers
import com.pixel.player.desktop.server.ServersState
import com.pixel.player.desktop.server.SignedIn
import com.pixel.player.desktop.server.TestedLogin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

/** The two servers of the design, in memory. What the real ones do is in `ServersTest`. Every password but `wrong` is right. */
class SampleServers(private val onSelect: (Long) -> Unit) : Servers {
    override val state = MutableStateFlow(ServersState())
    override val files = MutableStateFlow(ServerFiles())

    fun fill(downloaded: Set<Long>) {
        state.value = ServersState(
            listOf(
                ServerStatus(server(1, ServerKind.Subsonic, "Home audio", "navidrome"), songCount = 54, syncedAtMs = 1),
                ServerStatus(server(2, ServerKind.Jellyfin, "Studio", "jellyfin"), problem = ServerProblem.NoAnswer, songCount = 12, syncedAtMs = 1),
            ),
        )
        files.value = ServerFiles(downloaded)
    }

    fun change(id: Long, change: (ServerStatus) -> ServerStatus) =
        state.update { state -> ServersState(state.all.map { if (it.server.id == id) change(it) else it }) }

    private fun server(id: Long, kind: ServerKind, name: String, product: String) =
        Server(id, kind, name, "https://listen.example.com", "alex", "account-$id", ServerDetails(product))

    override suspend fun test(login: ServerLogin, replacing: Long): TestedLogin {
        if (login.password == "wrong") throw ServerException(ServerProblem.WrongLogin)
        return TestedLogin(login, SignedIn(server(0, login.kind, "listen.example.com", "navidrome"), "secret"))
    }

    override fun discard(tested: TestedLogin) {
        discarded++
    }

    override suspend fun add(tested: TestedLogin) {
        val id = state.value.all.size + 1L
        state.update { it.copy(all = it.all + ServerStatus(tested.signedIn.server.copy(id = id))) }
        select(id)
    }

    /** Of each account that is not `alex`. */
    var loss: ServerLoss? = null
    var discarded = 0

    override suspend fun change(id: Long, tested: TestedLogin, mayLose: Boolean): ServerLoss? {
        val isOther = tested.login.userName != "alex"
        if (isOther && !mayLose) loss?.let { return it }
        change(id) { it.copy(server = it.server.copy(userName = tested.login.userName), problem = null) }
        return null
    }

    override fun rename(id: Long, name: String) = change(id) { it.copy(server = it.server.copy(name = name)) }
    override fun remove(id: Long) = state.update { state -> ServersState(state.all.filter { it.server.id != id }) }
    override fun select(id: Long) = onSelect(id)
    override fun setOffline(id: Long, isOffline: Boolean) = change(id) { it.copy(isOffline = isOffline) }
    override fun sync(id: Long) = Unit
    override fun download(tracks: List<Track>) = files.update { it.copy(downloaded = it.downloaded + tracks.map(Track::id)) }
    override fun removeDownloads(tracks: List<Track>) = files.update { it.copy(downloaded = it.downloaded - tracks.map(Track::id).toSet()) }
}
