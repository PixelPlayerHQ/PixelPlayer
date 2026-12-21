package com.lostf1sh.pixelplayeross.data.navidrome.playlist

import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountKey
import java.util.UUID

/** What an app playlist id of a Navidrome / Subsonic playlist names. */
sealed interface NavidromeAppPlaylistRef {
    /** The account; null for a legacy single-server id, which belongs to the migrated account. */
    val accountId: String?

    /** The app copy of server playlist [serverPlaylistId]. */
    data class Server(override val accountId: String?, val serverPlaylistId: String) : NavidromeAppPlaylistRef

    /** An app playlist still waiting to be created on the server. */
    data class Pending(override val accountId: String?) : NavidromeAppPlaylistRef
}

/**
 * App playlist ids of server playlists: `navidrome_playlist:<accountId>:<serverPlaylistId>`, and
 * `navidrome_playlist:pending-<accountId>-<uuid>` while a playlist waits to be created.
 *
 * The account migrated from the single-server version keeps its ids without the account
 * (`navidrome_playlist:<serverPlaylistId>`, `navidrome_playlist:pending-<uuid>`), so playlist
 * links (transitions, pins) stay valid.
 */
object NavidromeAppPlaylistIds {
    const val PREFIX = "navidrome_playlist:"
    private const val PENDING = "pending-"

    fun isServerPlaylist(appPlaylistId: String): Boolean = appPlaylistId.startsWith(PREFIX)

    fun forServerPlaylist(accountId: String, legacyIds: Boolean, serverPlaylistId: String): String =
        if (legacyIds) "$PREFIX$serverPlaylistId" else "$PREFIX$accountId:$serverPlaylistId"

    fun newPending(accountId: String, legacyIds: Boolean): String =
        if (legacyIds) "$PREFIX$PENDING${UUID.randomUUID()}" else "$PREFIX$PENDING$accountId-${UUID.randomUUID()}"

    fun parse(appPlaylistId: String): NavidromeAppPlaylistRef? {
        if (!appPlaylistId.startsWith(PREFIX)) return null
        val tail = appPlaylistId.substring(PREFIX.length)
        if (tail.startsWith(PENDING)) {
            val rest = tail.substring(PENDING.length)
            val account = rest.substringBefore('-', missingDelimiterValue = "")
            return NavidromeAppPlaylistRef.Pending(account.takeIf(NavidromeAccountKey::isAccountId))
        }
        val colon = tail.indexOf(':')
        if (colon > 0 && NavidromeAccountKey.isAccountId(tail.substring(0, colon))) {
            val serverId = tail.substring(colon + 1).takeIf { it.isNotEmpty() } ?: return null
            return NavidromeAppPlaylistRef.Server(tail.substring(0, colon), serverId)
        }
        return tail.takeIf { it.isNotEmpty() }?.let { NavidromeAppPlaylistRef.Server(null, it) }
    }
}
