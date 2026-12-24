package com.pixel.player.data.model

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class PlaybackQueueSnapshotRemovalTest {

    private val isRemote = { uri: String -> uri.startsWith("jellyfin://") }

    private fun queue(vararg uris: String, currentIndex: Int) = PlaybackQueueSnapshot(
        items = uris.map { PlaybackQueueItemSnapshot(mediaId = "id-$it", uri = it) },
        currentMediaId = "id-${uris[currentIndex]}",
        currentIndex = currentIndex,
        currentPositionMs = 42_000L
    )

    @Test
    fun `a kept current song stays current at its position`() {
        val remaining = queue("jellyfin://a", "content://1", "jellyfin://b", "content://2", currentIndex = 3)
            .without(isRemote)!!

        assertThat(remaining.items.map { it.uri }).containsExactly("content://1", "content://2").inOrder()
        assertThat(remaining.currentIndex).isEqualTo(1)
        assertThat(remaining.currentMediaId).isEqualTo("id-content://2")
        assertThat(remaining.currentPositionMs).isEqualTo(42_000L)
    }

    @Test
    fun `the song after a removed current one takes its place from the start`() {
        val remaining = queue("content://1", "jellyfin://a", "jellyfin://b", "content://2", currentIndex = 1)
            .without(isRemote)!!

        assertThat(remaining.currentIndex).isEqualTo(1)
        assertThat(remaining.currentMediaId).isEqualTo("id-content://2")
        assertThat(remaining.currentPositionMs).isEqualTo(0L)
    }

    @Test
    fun `the first song is current when nothing follows a removed one`() {
        val remaining = queue("content://1", "content://2", "jellyfin://a", currentIndex = 2).without(isRemote)!!

        assertThat(remaining.currentIndex).isEqualTo(0)
        assertThat(remaining.currentMediaId).isEqualTo("id-content://1")
        assertThat(remaining.currentPositionMs).isEqualTo(0L)
    }

    @Test
    fun `nothing is left of a queue that held only removed songs`() {
        assertThat(queue("jellyfin://a", "jellyfin://b", currentIndex = 0).without(isRemote)).isNull()
    }
}
