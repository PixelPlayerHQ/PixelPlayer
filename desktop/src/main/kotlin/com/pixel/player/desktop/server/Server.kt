package com.pixel.player.desktop.server

import androidx.compose.runtime.Immutable
import com.pixel.player.desktop.model.Track
import kotlinx.serialization.Serializable

enum class ServerKind { Subsonic, Jellyfin }

/** An account on a music server. Its password or token is in [Secrets], never here. */
@Immutable
data class Server(
    val id: Long,
    val kind: ServerKind,
    val name: String,
    /** With scheme and path, without a slash at the end. */
    val url: String,
    val userName: String,
    /** The name of its entry in [Secrets]. Different for every server that was ever added, on any computer. */
    val account: String = "",
    val details: ServerDetails = ServerDetails(),
)

/** What was learned about a server and is needed to talk to it. None of it is secret. */
@Immutable
@Serializable
data class ServerDetails(
    /** What the server calls itself, such as `navidrome`. Empty if it does not say. */
    val product: String = "",
    /** Jellyfin only. */
    val userId: String = "",
    /** Jellyfin only: a token belongs to one of these. */
    val deviceId: String = "",
    /** Subsonic only: the name of a NavidromeAuthMethod, and ServerCapabilities as JSON. */
    val auth: String = "",
    val capabilities: String = "",
)

/** Why something did not work, in terms that can be explained. */
sealed interface ServerProblem {
    data object InvalidAddress : ServerProblem
    /** The address holds a user or a password. */
    data object LoginInAddress : ServerProblem
    data object Duplicate : ServerProblem

    data object Offline : ServerProblem
    data object NotFound : ServerProblem
    data object NoAnswer : ServerProblem
    data object Untrusted : ServerProblem

    /** Something answers, but no server of this kind. */
    data class NotA(val kind: ServerKind) : ServerProblem
    data object WrongLogin : ServerProblem
    data object NotAllowed : ServerProblem
    data object TooOld : ServerProblem

    /** The server is there and has a problem of its own. [message] is what it says, or empty. */
    data class Failed(val status: Int, val message: String = "") : ServerProblem
    data object PasswordNotKept : ServerProblem

    /** Worth another try later, with nothing changed. */
    val isPassing: Boolean
        get() = this == Offline || this == NotFound || this == NoAnswer || this is Failed
}

class ServerException(val problem: ServerProblem) : Exception(problem.toString())

/**
 * The `path` of a song on a server: unique in the library, the same for ever and without a secret.
 * Everything that refers to songs by path works for them too.
 */
internal object ServerPath {
    private const val PREFIX = "server://"

    fun of(serverId: Long, songId: String): String = "$PREFIX$serverId/$songId"

    /** 0 for a file on this computer. */
    fun serverOf(path: String): Long =
        if (path.startsWith(PREFIX)) path.substring(PREFIX.length, path.indexOf('/', PREFIX.length)).toLong() else 0

    fun songOf(path: String): String = path.substring(path.indexOf('/', PREFIX.length) + 1)
}

/** The server that the song is on, 0 for a file on this computer. */
val Track.serverId: Long get() = ServerPath.serverOf(path)
val Track.isOnServer: Boolean get() = serverId != 0L
