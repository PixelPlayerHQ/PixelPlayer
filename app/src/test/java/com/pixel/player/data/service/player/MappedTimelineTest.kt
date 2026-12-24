package com.pixel.player.data.service.player

import androidx.media3.common.MediaItem
import androidx.media3.common.Timeline
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class MappedTimelineTest {

    private val mappedIds = mutableListOf<String>()

    private fun map(item: MediaItem): MediaItem {
        mappedIds += item.mediaId
        return item("mapped-${item.mediaId}")
    }

    private fun item(id: String) = MediaItem.Builder().setMediaId(id).build()

    private fun mapped(items: List<MediaItem>, previous: MappedTimeline? = null) =
        MappedTimeline(QueueTimeline(items, ShuffleOrder.DefaultShuffleOrder(items.size, 0L)), previous, ::map)

    private fun Timeline.items(): List<MediaItem> {
        val window = Timeline.Window()
        return List(windowCount) { getWindow(it, window).mediaItem }
    }

    @Test
    fun `reading the queue again or a new timeline of it maps no item twice`() {
        val queue = List(300) { item("$it") }
        val before = mapped(queue)
        val firstRead = before.items()
        assertThat(firstRead.map { it.mediaId }).isEqualTo(List(300) { "mapped-$it" })

        val laterReads = listOf(before.items(), mapped(queue, before).items())

        assertThat(mappedIds).hasSize(300)
        for (read in laterReads) {
            read.forEachIndexed { index, item -> assertThat(item).isSameInstanceAs(firstRead[index]) }
        }
    }

    @Test
    fun `an edit in the middle of the queue maps only the songs it added`() {
        val queue = List(100) { item("$it") }
        val before = mapped(queue).also { it.items() }
        mappedIds.clear()

        val after = mapped(queue.take(40) + item("a") + item("b") + queue.drop(40), before)

        assertThat(after.items().map { it.mediaId }).isEqualTo(
            (List(40) { "$it" } + "a" + "b" + List(60) { "${it + 40}" }).map { "mapped-$it" }
        )
        assertThat(mappedIds).containsExactly("a", "b")
    }

    @Test
    fun `a replaced song is mapped again`() {
        val queue = List(3) { item("$it") }
        val before = mapped(queue).also { it.items() }
        mappedIds.clear()

        val after = mapped(listOf(queue[0], item("new"), queue[2]), before)

        assertThat(after.items().map { it.mediaId }).containsExactly("mapped-0", "mapped-new", "mapped-2").inOrder()
        assertThat(mappedIds).containsExactly("new")
    }
}
