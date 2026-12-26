package com.pixel.player.data.media

import java.io.File
import java.io.IOException
import java.io.RandomAccessFile

/**
 * The mark that stores put into explicit songs: an `ITUNESADVISORY` field in ID3 and Vorbis tags,
 * the `rtng` item in MP4 files. Both hold 1 for explicit, or 4 in old iTunes purchases, and 2 for
 * the clean version of an explicit song.
 */
internal object ExplicitTag {
    private const val PROPERTY = "ITUNESADVISORY"
    private val EXPLICIT_VALUES = setOf(1, 4)

    /** Where an MP4 file keeps [RATING_ITEM]. */
    private val ITEM_LIST_PATH = listOf("moov", "udta", "meta", "ilst")
    private const val RATING_ITEM = "rtng"
    private const val BOX_HEADER_BYTES = 8L

    /** Data type and locale, in front of the value in a `data` box. */
    private const val DATA_PREFIX_BYTES = 8L

    private class Box(val start: Long, val end: Long)

    fun isIn(propertyMap: Map<String, Array<String>>): Boolean =
        propertyMap[PROPERTY]?.any { it.trim().toIntOrNull() in EXPLICIT_VALUES } == true

    fun isMp4(path: String): Boolean =
        metadataTagFamily(path.substringAfterLast('.', "")) == MetadataTagFamily.MP4

    /** TagLib leaves `rtng` out of its property map, so it is read here. False for other formats. */
    fun isInMp4(file: File): Boolean {
        if (!isMp4(file.path)) return false
        return try {
            RandomAccessFile(file, "r").use { input ->
                var box = Box(0L, input.length())
                for (type in ITEM_LIST_PATH + RATING_ITEM + "data") {
                    box = input.findChild(box, type) ?: return false
                    // Unlike the other containers, `meta` starts with a version and flags.
                    if (type == "meta") box = Box(box.start + 4, box.end)
                }
                if (box.end - box.start <= DATA_PREFIX_BYTES) return false
                // A big-endian number, one byte long in practice.
                input.seek(box.end - 1)
                input.read() in EXPLICIT_VALUES
            }
        } catch (_: IOException) {
            false
        }
    }

    /** The content of the first [type] box directly inside [parent]. */
    private fun RandomAccessFile.findChild(parent: Box, type: String): Box? {
        var position = parent.start
        val typeBytes = ByteArray(4)
        while (position + BOX_HEADER_BYTES <= parent.end) {
            seek(position)
            var size = readInt().toLong() and 0xFFFFFFFFL
            readFully(typeBytes)
            var contentStart = position + BOX_HEADER_BYTES
            if (size == 1L) {
                size = readLong()
                contentStart += Long.SIZE_BYTES
            } else if (size == 0L) {
                size = parent.end - position
            }
            // Also stops at a size that would not move on, or that overflows.
            if (size < contentStart - position || size > parent.end - position) return null
            val end = position + size
            if (String(typeBytes, Charsets.ISO_8859_1) == type) return Box(contentStart, end)
            position = end
        }
        return null
    }
}
