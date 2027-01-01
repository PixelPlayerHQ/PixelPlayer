package com.pixel.player.data.youtube

import com.pixel.player.utils.stableHash60

/**
 * Library ids and addresses of YouTube Music songs. A song has the same id whether it was only
 * played or is saved in the library, so likes, statistics and queues never have to be moved.
 *
 * The ids lie below the ranges of Navidrome ([com.pixel.player.data.navidrome.NavidromeUnifiedIds]).
 */
object YouTubeIds {
    const val SCHEME = "youtube"
    private const val PREFIX = "$SCHEME://"

    /** Songs: [-(2^62 + 2^60 - 1), -2^62]. */
    private const val SONG_BASE = 1L shl 62

    /** Albums: [-(2^62 + 2^61 - 1), -(2^62 + 2^60)]. */
    private const val ALBUM_BASE = SONG_BASE + (1L shl 60)

    private val VIDEO_ID = Regex("[A-Za-z0-9_-]{11}")

    fun songId(videoId: String): Long = -(SONG_BASE + "youtube-song:$videoId".stableHash60())

    /** [key] is the browse id of the album, or artist and title for a song without one. */
    fun albumId(key: String): Long = -(ALBUM_BASE + "youtube-album:$key".stableHash60())

    fun isSongId(id: Long): Boolean = id <= -SONG_BASE && id > -ALBUM_BASE

    fun isSongId(id: String): Boolean = id.toLongOrNull()?.let(::isSongId) == true

    fun isVideoId(value: String): Boolean = VIDEO_ID.matches(value)

    /** The address a song keeps in the library, in queues and in downloads. */
    fun songUri(videoId: String): String = PREFIX + videoId

    fun isSongUri(uri: String?): Boolean = uri != null && uri.startsWith(PREFIX)

    /** The video of a [songUri], or null for any other address. */
    fun videoIdOf(uri: String?): String? =
        uri?.takeIf(::isSongUri)?.removePrefix(PREFIX)?.takeIf(::isVideoId)
}
