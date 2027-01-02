package com.pixel.player.desktop.server

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.model.Track
import kotlinx.coroutines.flow.StateFlow

/** The music servers beside the folders of this computer, and the songs of them that are kept here. */
interface Servers {
    val state: StateFlow<ServersState>

    /** Changes often while songs load, so it is apart from [state]. */
    val files: StateFlow<ServerFiles>

    /**
     * Signs in and looks for songs, without keeping anything. Throws a [ServerException] that tells what
     * is wrong, which is also that another server than [replacing] has this account already.
     */
    @Throws(ServerException::class)
    suspend fun test(login: ServerLogin, replacing: Long = 0): TestedLogin

    /** For a test that is not used. */
    fun discard(tested: TestedLogin)

    /** Keeps the server, shows it and begins to read its songs. */
    @Throws(ServerException::class)
    suspend fun add(tested: TestedLogin)

    /**
     * Another login or address for the server [id], of the same kind. If that is the account of
     * somebody else, it takes the place of the server and begins with nothing. Unless it [mayLose]
     * what would be deleted with that, nothing changes and that is returned.
     */
    @Throws(ServerException::class)
    suspend fun change(id: Long, tested: TestedLogin, mayLose: Boolean = false): ServerLoss?
    fun rename(id: Long, name: String)

    /** Forgets the server, its login and all that was downloaded from it. */
    fun remove(id: Long)

    /** Makes everything in the library about the server [id], or about this computer with 0. */
    fun select(id: Long)

    /** Offline, nothing is asked of the server and only what is on this computer plays. */
    fun setOffline(id: Long, isOffline: Boolean)

    /** Also tries again what did not work. */
    fun sync(id: Long)

    fun download(tracks: List<Track>)
    /** Also those that are still waiting. */
    fun removeDownloads(tracks: List<Track>)
}

/** A login that worked, with what the server keeps of it. */
class TestedLogin internal constructor(val login: ServerLogin, internal val signedIn: SignedIn)

/** What is only on this computer: songs that were downloaded, and changes of favorites that the server has not heard of. */
@Immutable
data class ServerLoss(val downloads: Int, val bytes: Long, val favorites: Int)

@Immutable
data class ServersState(val all: List<ServerStatus> = emptyList()) {
    operator fun get(id: Long): ServerStatus? = all.firstOrNull { it.server.id == id }
}

@Immutable
data class ServerStatus(
    val server: Server,
    /** By the choice of a person. */
    val isOffline: Boolean = false,
    /** What kept the last request from working. */
    val problem: ServerProblem? = null,
    /** Null when nothing is being read. */
    val sync: ServerSync? = null,
    val songCount: Int = 0,
    /** 0 before the first time. */
    val syncedAtMs: Long = 0,
) {
    val isReachable: Boolean get() = !isOffline && problem == null
}

/** [total] is null while the server has not told it. */
@Immutable
data class ServerSync(val done: Int = 0, val total: Int? = null)

/** By the ids of the songs. */
@Immutable
data class ServerFiles(
    val downloaded: Set<Long> = emptySet(),
    /** Kept because they were played. The oldest go when there are too many. */
    val cached: Set<Long> = emptySet(),
    /** Downloads that wait or load, with how much is there, 0 to 1. */
    val loading: Map<Long, Float> = emptyMap(),
) {
    fun isHere(trackId: Long): Boolean = trackId in downloaded || trackId in cached
}
