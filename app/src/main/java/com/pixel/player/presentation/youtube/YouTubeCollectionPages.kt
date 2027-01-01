package com.pixel.player.presentation.youtube

import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage

/** YouTube's own limit for a playlist. */
private const val MAX_TRACKS = 5_000

/**
 * The album or playlist [browseId] with all of its tracks, in their order and with those that are
 * in it more than once.
 *
 * @throws YouTubeException when any of its pages can't be loaded.
 */
internal suspend fun YouTubeMusicCatalog.wholeCollection(browseId: String): YouTubeCollectionPage {
    val first = collection(browseId)
    val tracks = ArrayList<YouTubeTrack>(first.tracks)
    collectionRest(first.continuation, tracks.size) { tracks += it.tracks }
    return first.copy(tracks = tracks, continuation = null)
}

/**
 * Hands the pages from [continuation] on to [onPage], for a collection with [loadedCount] tracks so
 * far. The continuation of the last page is null, also where YouTube would lead round in circles.
 *
 * @throws YouTubeException when a page can't be loaded. The pages before it were handed on.
 */
internal suspend fun YouTubeMusicCatalog.collectionRest(
    continuation: String?,
    loadedCount: Int,
    onPage: suspend (YouTubeTrackPage) -> Unit
) {
    val seen = HashSet<String>()
    var count = loadedCount
    var next = continuation
    while (next != null) {
        seen += next
        val page = collectionMore(next)
        count += page.tracks.size
        next = page.continuation?.takeIf { it !in seen && count < MAX_TRACKS }
        onPage(page.copy(continuation = next))
    }
}
