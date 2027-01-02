package com.pixel.player.data.youtube

import com.pixel.player.data.youtube.model.YouTubeArtistPage
import com.pixel.player.data.youtube.model.YouTubeBrowseTarget
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeFeed
import com.pixel.player.data.youtube.model.YouTubeMood
import com.pixel.player.data.youtube.model.YouTubeSearchFilter
import com.pixel.player.data.youtube.model.YouTubeSearchPage
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import java.io.IOException

/** Why YouTube Music did not answer, as far as the user can do something about it. */
enum class YouTubeProblem {
    /** No connection, or the servers can't be reached. Trying again later helps. */
    OFFLINE,

    /** YouTube wants to rule out a bot, or has had too many requests. Another network helps. */
    BLOCKED,

    /** This song can't be played: removed, private, not in this country or only with an account. */
    UNAVAILABLE,

    /** YouTube answered in a way this version does not understand. An update helps. */
    CHANGED,

    /** Needs the account, which is signed out or expired. Signing in again helps. */
    SIGNED_OUT,
}

/** An [IOException], so that ExoPlayer's loader treats it like any other failed load. */
class YouTubeException(
    val problem: YouTubeProblem,
    message: String,
    cause: Throwable? = null,
) : IOException(message, cause)

/**
 * The catalog of YouTube Music. Nothing here is called before the user turned the beta on. With an
 * account (see [YouTubeAccounts]) [home] is the one of that account and playlists can be private ones;
 * everything else stays anonymous.
 * Every function throws [YouTubeException] and may be called from the main thread.
 */
interface YouTubeMusicCatalog {
    suspend fun search(query: String, filter: YouTubeSearchFilter): YouTubeSearchPage
    suspend fun searchMore(continuation: String, filter: YouTubeSearchFilter): YouTubeSearchPage

    suspend fun home(): YouTubeFeed
    suspend fun homeMore(continuation: String): YouTubeFeed
    suspend fun moods(): List<YouTubeMood>

    /** The shelves of a mood, a chart or a "More" page. */
    suspend fun browse(target: YouTubeBrowseTarget): YouTubeFeed

    /** An album (`MPREb_…`) or a playlist (`VL…`). */
    suspend fun collection(browseId: String): YouTubeCollectionPage
    suspend fun collectionMore(continuation: String): YouTubeTrackPage
    suspend fun artist(browseId: String): YouTubeArtistPage

    /** An endless station that starts with [videoId]. */
    suspend fun radio(videoId: String): YouTubeTrackPage
    suspend fun radioMore(continuation: String): YouTubeTrackPage
}
