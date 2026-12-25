package com.pixel.player.data.service

/**
 * Keeps the immutable portion of a playback snapshot until the queue itself changes.
 * Advancing to another item only changes index/position, so rebuilding every item's metadata on
 * the player looper would add avoidable work to next/previous actions.
 */
internal class PlaybackSnapshotItemCache<T : Any> {
    private var cached: T? = null

    /** Raised by every change of the queue. */
    var revision = 0
        private set

    fun peek(): T? = cached

    /** Keeps [value], built from the queue as it was at [builtRevision], unless it changed since. */
    fun put(value: T, builtRevision: Int) {
        if (builtRevision == revision) cached = value
    }

    fun getOrBuild(builder: () -> T): T {
        cached?.let { return it }
        return builder().also { cached = it }
    }

    fun invalidate() {
        cached = null
        revision++
    }
}
