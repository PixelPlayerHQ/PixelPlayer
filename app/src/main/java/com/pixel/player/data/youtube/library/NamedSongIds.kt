package com.pixel.player.data.youtube.library

import com.pixel.player.data.youtube.YouTubeIds
import java.io.Reader
import java.io.Writer

/**
 * Collects the songs of YouTube Music that the sections of a backup name, from their JSON. Each
 * section has its own shape, but the ids are numbers that nothing else in a backup looks like.
 */
internal class NamedSongIds {
    private val found = HashSet<Long>()
    val ids: Set<Long> get() = found

    /** How many digits of a negative number were read, or [NO_NUMBER] outside of one. */
    private var digits = NO_NUMBER
    private var number = 0L

    /** Collects from the JSON in [section], which stays open. */
    fun readFrom(section: Reader) {
        val buffer = CharArray(BUFFER_SIZE)
        while (true) {
            val count = section.read(buffer)
            if (count < 0) break
            read(buffer, 0, count)
        }
    }

    /** Collects from the JSON that is written to the result, and passes it on to [out]. */
    fun watch(out: Writer): Writer = object : Writer() {
        override fun write(buffer: CharArray, offset: Int, length: Int) {
            read(buffer, offset, length)
            out.write(buffer, offset, length)
        }

        override fun flush() = out.flush()

        override fun close() = out.close()
    }

    private fun read(buffer: CharArray, offset: Int, length: Int) {
        for (index in offset until offset + length) {
            val char = buffer[index]
            if (digits != NO_NUMBER && char in '0'..'9') {
                digits++
                // One with more digits than an id has isn't one, and may not fit.
                if (digits <= ID_DIGITS) number = number * 10 - (char - '0')
                continue
            }
            // JSON ends with a bracket, so no number is left over.
            if (digits == ID_DIGITS && YouTubeIds.isSongId(number)) found += number
            digits = if (char == '-') 0 else NO_NUMBER
            number = 0L
        }
    }

    private companion object {
        const val NO_NUMBER = -1
        const val ID_DIGITS = 19
        const val BUFFER_SIZE = 8 * 1024
    }
}
