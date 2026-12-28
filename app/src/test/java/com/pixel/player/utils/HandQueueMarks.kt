package com.pixel.player.utils

import androidx.media3.common.MediaItem
import io.mockk.every
import io.mockk.mockkObject
import io.mockk.unmockkObject
import java.util.IdentityHashMap

/**
 * When queue entries were queued by hand, for a mocked [MediaItemBuilder]: Bundle extras, which
 * hold the mark, are stubs on the JVM.
 */
internal class HandQueueMarks {
    private val queuedAtMs = IdentityHashMap<MediaItem, Long>()

    fun mark(item: MediaItem, atMs: Long = 1L): MediaItem = item.also { queuedAtMs[it] = atMs }

    fun isMarked(item: MediaItem): Boolean = item in queuedAtMs.keys

    /** Makes a [MediaItemBuilder] that is mocked already use these marks. */
    fun stub() {
        every { MediaItemBuilder.queuedByHandAtOf(any()) } answers { queuedAtMs[firstArg<MediaItem>()] }
        every { MediaItemBuilder.isQueuedByHand(any()) } answers { isMarked(firstArg()) }
        every { MediaItemBuilder.withQueuedByHandAt(any(), any()) } answers {
            val item = firstArg<MediaItem>()
            val atMs = secondArg<Long?>()
            when {
                queuedAtMs[item] == atMs -> item
                atMs == null -> item.buildUpon().build()
                else -> mark(item.buildUpon().build(), atMs)
            }
        }
    }

    inline fun use(block: () -> Unit) {
        mockkObject(MediaItemBuilder)
        try {
            stub()
            block()
        } finally {
            unmockkObject(MediaItemBuilder)
        }
    }
}
