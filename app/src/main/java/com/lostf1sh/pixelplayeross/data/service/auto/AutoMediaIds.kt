package com.lostf1sh.pixelplayeross.data.service.auto

import java.net.URLDecoder
import java.net.URLEncoder

/** Top-level folders of the Android Auto library, in the order they appear on the root. */
internal enum class AutoCategory(val mediaId: String) {
    RECENT("auto/recent"),
    FAVORITES("auto/favorites"),
    PLAYLISTS("auto/playlists"),
    ALBUMS("auto/albums"),
    ARTISTS("auto/artists"),
    SONGS("auto/songs"),

    /** Favorite internet radio stations; listed only when there are some. */
    RADIO("auto/radio");

    /** Whether the folder lists songs directly, so a song in it can carry it as play context. */
    val holdsSongs: Boolean
        get() = this == RECENT || this == FAVORITES || this == SONGS || this == RADIO
}

/** A node of the media library exposed to Android Auto and other media browsers. */
internal sealed interface AutoNode {
    /** [childLimit] is the browser's root-children limit; extra folders move into [More]. */
    data class Root(val childLimit: Int?) : AutoNode

    /** Folder holding the root categories from [fromIndex] on, when the root is limited. */
    data class More(val fromIndex: Int) : AutoNode
    data class Category(val category: AutoCategory) : AutoNode
    data class Album(val albumId: Long) : AutoNode
    data class Artist(val artistId: Long) : AutoNode
    data class Playlist(val playlistId: String) : AutoNode

    /**
     * A song. [parent] is the folder it was browsed from and becomes the play queue; null for
     * a plain library song id.
     */
    data class Track(val songId: String, val parent: AutoNode?) : AutoNode
}

/**
 * Media ids of the browse tree. Folders use an `auto/` prefix; a song inside a folder is
 * `<folder id>#<song id>`, so starting it from Android Auto (which only sends the id back)
 * still knows which folder to queue. Anything without the prefix is a plain library song id.
 */
internal object AutoMediaIds {
    private const val PREFIX = "auto/"
    private const val ROOT = "auto/root"
    private const val MORE = "auto/more/"
    private const val ALBUM = "auto/album/"
    private const val ARTIST = "auto/artist/"
    private const val PLAYLIST = "auto/playlist/"
    private const val TRACK_SEPARATOR = '#'

    fun isTreeId(mediaId: String): Boolean = mediaId.startsWith(PREFIX)

    fun idOf(node: AutoNode): String = when (node) {
        is AutoNode.Root -> node.childLimit?.let { "$ROOT/$it" } ?: ROOT
        is AutoNode.More -> "$MORE${node.fromIndex}"
        is AutoNode.Category -> node.category.mediaId
        is AutoNode.Album -> "$ALBUM${node.albumId}"
        is AutoNode.Artist -> "$ARTIST${node.artistId}"
        is AutoNode.Playlist -> PLAYLIST + URLEncoder.encode(node.playlistId, Charsets.UTF_8.name())
        is AutoNode.Track -> node.parent
            ?.let { parent -> "${idOf(parent)}$TRACK_SEPARATOR${node.songId}" }
            ?: node.songId
    }

    fun parse(mediaId: String): AutoNode? {
        if (mediaId.isBlank()) return null
        if (!isTreeId(mediaId)) return AutoNode.Track(songId = mediaId, parent = null)

        // Folder ids URL-encode playlist ids so '#' can never appear in a folder prefix.
        val separator = mediaId.indexOf(TRACK_SEPARATOR)
        if (separator < 0) return parseFolder(mediaId)

        val songId = mediaId.substring(separator + 1).takeIf { it.isNotBlank() } ?: return null
        val parent = parseFolder(mediaId.substring(0, separator))
            ?.takeIf(::canHoldTracks)
            ?: return null
        return AutoNode.Track(songId = songId, parent = parent)
    }

    private fun canHoldTracks(node: AutoNode): Boolean = when (node) {
        is AutoNode.Category -> node.category.holdsSongs
        is AutoNode.Album, is AutoNode.Artist, is AutoNode.Playlist -> true
        else -> false
    }

    private fun parseFolder(mediaId: String): AutoNode? {
        if (mediaId == ROOT) return AutoNode.Root(childLimit = null)
        AutoCategory.entries.firstOrNull { it.mediaId == mediaId }?.let { return AutoNode.Category(it) }
        return when {
            mediaId.startsWith("$ROOT/") ->
                mediaId.removePrefix("$ROOT/").toIntOrNull()
                    ?.takeIf { it > 0 }
                    ?.let { AutoNode.Root(childLimit = it) }
            mediaId.startsWith(MORE) ->
                mediaId.removePrefix(MORE).toIntOrNull()
                    ?.takeIf { it >= 0 }
                    ?.let(AutoNode::More)
            mediaId.startsWith(ALBUM) -> mediaId.removePrefix(ALBUM).toLongOrNull()?.let(AutoNode::Album)
            mediaId.startsWith(ARTIST) -> mediaId.removePrefix(ARTIST).toLongOrNull()?.let(AutoNode::Artist)
            mediaId.startsWith(PLAYLIST) ->
                runCatching { URLDecoder.decode(mediaId.removePrefix(PLAYLIST), Charsets.UTF_8.name()) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let(AutoNode::Playlist)
            else -> null
        }
    }
}
