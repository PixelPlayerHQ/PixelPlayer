package com.pixel.player.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi

/**
 * [source] with every queue item passed through [map].
 *
 * Media3 replaces the timeline whenever anything in it changes, a song's duration becoming known
 * included, and then reads every item again to compare it with the last one. Mapped items are
 * therefore kept per position and taken over from [previous] while the queue still holds the same
 * source item there, so a song change maps nothing and compares by reference.
 *
 * Timelines are read on background threads too. An [Entry] never changes once it is published, so
 * two threads can at worst map the same item twice.
 */
@OptIn(UnstableApi::class)
internal class MappedTimeline(
    val source: Timeline,
    previous: MappedTimeline?,
    private val map: (MediaItem) -> MediaItem,
) : Timeline() {

    private class Entry(val source: MediaItem, val mapped: MediaItem)

    private val entries = arrayOfNulls<Entry>(source.windowCount)

    /** Not the timeline itself, which would keep every earlier one alive through its own. */
    private val previousEntries: Array<Entry?>? = previous?.entries

    /** How far the last edit moved the songs behind it. */
    private val shift = entries.size - (previousEntries?.size ?: 0)

    /** The mapped form of [item], which the queue holds at [index]. */
    fun mapped(index: Int, item: MediaItem): MediaItem {
        entries.itemAt(index, item)?.let { return it.mapped }
        val entry = previousEntries?.let { it.itemAt(index, item) ?: it.itemAt(index - shift, item) }
            ?: Entry(item, map(item))
        if (index in entries.indices) entries[index] = entry
        return entry.mapped
    }

    private fun Array<Entry?>.itemAt(index: Int, item: MediaItem): Entry? =
        getOrNull(index)?.takeIf { it.source === item }

    override fun getWindowCount(): Int = source.windowCount

    override fun getWindow(windowIndex: Int, window: Window, defaultPositionProjectionUs: Long): Window {
        source.getWindow(windowIndex, window, defaultPositionProjectionUs)
        window.mediaItem = mapped(windowIndex, window.mediaItem)
        return window
    }

    override fun getNextWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
        source.getNextWindowIndex(windowIndex, repeatMode, shuffleModeEnabled)

    override fun getPreviousWindowIndex(windowIndex: Int, repeatMode: Int, shuffleModeEnabled: Boolean): Int =
        source.getPreviousWindowIndex(windowIndex, repeatMode, shuffleModeEnabled)

    override fun getFirstWindowIndex(shuffleModeEnabled: Boolean): Int =
        source.getFirstWindowIndex(shuffleModeEnabled)

    override fun getLastWindowIndex(shuffleModeEnabled: Boolean): Int =
        source.getLastWindowIndex(shuffleModeEnabled)

    override fun getPeriodCount(): Int = source.periodCount

    override fun getPeriod(periodIndex: Int, period: Period, setIds: Boolean): Period =
        source.getPeriod(periodIndex, period, setIds)

    override fun getIndexOfPeriod(uid: Any): Int = source.getIndexOfPeriod(uid)

    override fun getUidOfPeriod(periodIndex: Int): Any = source.getUidOfPeriod(periodIndex)
}
