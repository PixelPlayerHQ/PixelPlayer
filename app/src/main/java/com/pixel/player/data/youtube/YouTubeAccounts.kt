package com.pixel.player.data.youtube

import androidx.compose.runtime.Immutable
import com.pixel.player.data.youtube.model.YouTubeItem
import kotlinx.coroutines.flow.Flow

/** The account whose YouTube Music library is shown. */
@Immutable
data class YouTubeAccount(
    val name: String,
    /** Such as "@name" or the address, whatever tells two accounts of one person apart. */
    val handle: String? = null,
    val avatarUrl: String? = null,
    /** YouTube no longer accepts the sign-in. Nothing of the account loads until the user signs in again. */
    val isExpired: Boolean = false,
)

/** What the sign-in page left behind. It opens the Google account, so it is never logged or shown. */
class YouTubeWebSession(
    val cookies: String,
    val visitorData: String,
    /** `DATASYNC_ID` of the page: the channel it shows, and the account it belongs to. */
    val dataSyncId: String?,
    /** `SESSION_INDEX` of the page: which of the signed-in Google accounts it is. */
    val sessionIndex: String?,
) {
    override fun toString(): String = "YouTubeWebSession"
}

/** One of the channels of a Google account, each with a library of its own. */
@Immutable
data class YouTubeChannel(
    /** Null for the account's own channel. */
    val pageId: String?,
    val name: String,
    val handle: String? = null,
    val avatarUrl: String? = null,
    val isSelected: Boolean = false,
)

enum class YouTubeLibraryKind { PLAYLISTS, ALBUMS, ARTISTS }

/** [continuation] fetches the next page. */
@Immutable
data class YouTubeItemPage(val items: List<YouTubeItem>, val continuation: String? = null)

/**
 * The optional sign-in. It only ever reads: the library and the recommendations of the account.
 * Searching, stations and every stream stay anonymous. The liked songs are the playlist
 * [LIKED_SONGS] of [YouTubeMusicCatalog.collection].
 *
 * The suspending functions throw [YouTubeException] and may be called from the main thread.
 */
interface YouTubeAccounts {
    /**
     * Null while nobody is signed in. After the current value it emits once for every sign-in,
     * sign-out and expiry, when the change is complete, and for nothing else. Two values in a row
     * can be equal: two channels of one name are still two libraries.
     */
    val account: Flow<YouTubeAccount?>

    /** The channels to choose from. Only one of them means there is nothing to ask. */
    suspend fun channelsOf(session: YouTubeWebSession): List<YouTubeChannel>

    /** Keeps the session, encrypted, after YouTube has accepted it. Replaces an earlier one. */
    suspend fun signIn(session: YouTubeWebSession, channel: YouTubeChannel)

    /** Forgets the account on this device. */
    suspend fun signOut()

    suspend fun library(kind: YouTubeLibraryKind): YouTubeItemPage
    suspend fun libraryMore(continuation: String): YouTubeItemPage

    companion object {
        const val LIKED_SONGS = "VLLM"
    }
}
