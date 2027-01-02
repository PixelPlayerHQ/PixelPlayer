package com.pixel.player.desktop.server

import java.util.UUID

/** What a person enters to add a server or to sign in again. */
class ServerLogin(val kind: ServerKind, val address: String, val userName: String, val password: String) {
    override fun equals(other: Any?): Boolean = other is ServerLogin && other.kind == kind && other.address == address &&
        other.userName == userName && other.password == password
    override fun hashCode(): Int = address.hashCode()
}

/** A login that worked. [secret] is what the keychain keeps: the password, or a token in its place. */
internal class SignedIn(val server: Server, val secret: String) {
    operator fun component1() = server
    operator fun component2() = secret
}

internal suspend fun signIn(http: Http, login: ServerLogin): SignedIn {
    var problem: ServerException? = null
    for (url in ServerAddress.parse(login.address)) {
        try {
            return signIn(http, login, url)
        } catch (e: ServerException) {
            // The other scheme may be the right one. If it is not, the likelier one tells what is wrong.
            if (e.problem !is ServerProblem.NotA && e.problem != ServerProblem.NoAnswer) throw problem ?: e
            if (problem == null) problem = e
        }
    }
    throw checkNotNull(problem)
}

private suspend fun signIn(http: Http, login: ServerLogin, url: String): SignedIn {
    val server = Server(id = 0, login.kind, ServerAddress.hostOf(url), url, login.userName.trim(), account = UUID.randomUUID().toString())
    return when (login.kind) {
        ServerKind.Subsonic -> SignedIn(server.copy(details = SubsonicClient(http, server, login.password).connect()), login.password)
        ServerKind.Jellyfin -> {
            val (details, token) = JellyfinClient.signIn(http, url, server.userName, login.password, deviceId = UUID.randomUUID().toString())
            SignedIn(server.copy(details = details), token)
        }
    }
}

internal fun Server.client(http: Http, secret: String, onDetails: (ServerDetails) -> Unit): ServerClient = when (kind) {
    ServerKind.Subsonic -> SubsonicClient(http, this, secret, onDetails)
    ServerKind.Jellyfin -> JellyfinClient(http, this, secret)
}
