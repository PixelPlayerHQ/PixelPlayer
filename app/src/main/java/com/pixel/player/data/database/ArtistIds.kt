package com.pixel.player.data.database

import com.pixel.player.utils.normalizeMetadataTextOrEmpty
import com.pixel.player.utils.stableHash60
import java.util.Locale

/**
 * Ids of [ArtistEntity] rows. An id depends only on the artist's name, so songs from the device and
 * from every server share one row per artist without looking each other up, and an id saved in a
 * queue, a route or an image file name survives a library rebuild.
 */
object ArtistIds {
    /** Ids lie in [2^60, 2^61), far above the MediaStore artist ids that unindexed songs carry. */
    private const val BASE = 1L shl 60

    /** The id of the artist called [name], ignoring letter case and surrounding whitespace. */
    fun forName(name: String): Long =
        BASE + name.normalizeMetadataTextOrEmpty().lowercase(Locale.ROOT).stableHash60()
}
