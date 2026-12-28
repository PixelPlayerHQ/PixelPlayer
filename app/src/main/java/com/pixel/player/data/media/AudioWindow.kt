package com.pixel.player.data.media

import com.pixel.player.data.model.Song

/** The part of an audio file a song plays, such as one track of a CUE sheet's album image. */
data class AudioWindow(val startMs: Long, val endMs: Long) {
    init {
        require(startMs in 0 until endMs) { "not a window: $startMs..$endMs" }
    }

    /**
     * The frames inside this window among the [frameCount] decoded ones that start at
     * [bufferStartUs] of the file, counted from the first of them. Empty when there are none.
     */
    fun framesIn(bufferStartUs: Long, frameCount: Int, sampleRate: Int): IntRange {
        val first = framesBetween(bufferStartUs, startMs * 1_000L, sampleRate).coerceIn(0L, frameCount.toLong())
        val end = framesBetween(bufferStartUs, endMs * 1_000L, sampleRate).coerceIn(0L, frameCount.toLong())
        return first.toInt() until end.toInt()
    }

    private fun framesBetween(fromUs: Long, toUs: Long, sampleRate: Int): Long =
        (toUs - fromUs) * sampleRate / 1_000_000L
}

/** Null for a song that plays its whole file. */
internal val Song.audioWindow: AudioWindow?
    get() {
        val start = cueStartMs ?: return null
        val end = cueEndMs ?: return null
        return if (start in 0 until end) AudioWindow(start, end) else null
    }
