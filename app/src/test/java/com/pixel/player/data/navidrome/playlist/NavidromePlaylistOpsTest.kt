package com.pixel.player.data.navidrome.playlist

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.AddSongs
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.Create
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.Delete
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.RemoveCopies
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.RemoveSongs
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.Rename
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.Reorder
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistOp.SentPlaylist
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.SubsonicException
import org.junit.jupiter.api.Test
import java.io.IOException

class NavidromePlaylistOpsTest {

    @Test
    fun `appending songs is an add without a reorder`() {
        val ops = navidromePlaylistEditOps("p", "Mix", listOf("a", "b"), "Mix", listOf("a", "b", "c"))

        assertThat(ops).containsExactly(AddSongs("p", listOf("c")))
    }

    @Test
    fun `a removal plus a moved song is a remove and a reorder`() {
        val ops = navidromePlaylistEditOps("p", "Mix", listOf("a", "b", "c", "d"), "Mix", listOf("d", "a", "c"))

        assertThat(ops).containsExactly(
            RemoveSongs("p", listOf("b")),
            Reorder("p", listOf("d", "a", "c"))
        ).inOrder()
    }

    @Test
    fun `sending the removal of a copy twice removes one copy`() {
        val removal = RemoveCopies("p", "a", copies = listOf(1), outOf = 3)

        assertThat(removedCopyIndexes(listOf("a", "b", "a", "c", "a"), removal)).containsExactly(2)
        assertThat(removedCopyIndexes(listOf("a", "b", "c", "a"), removal)).isEmpty()
    }

    @Test
    fun `an order with a repeated song puts each copy in its place`() {
        assertThat(mergeServerPlaylistOrder(listOf("a", "a", "b"), listOf("a", "b", "a")))
            .containsExactly("a", "b", "a").inOrder()
        assertThat(mergeServerPlaylistOrder(listOf("a", "b", "x"), listOf("b", "a", "a", "gone")))
            .containsExactly("b", "a", "x").inOrder()
    }

    @Test
    fun `a renamed playlist with the same songs is only a rename`() {
        assertThat(navidromePlaylistEditOps("p", "Old", listOf("a"), "New", listOf("a")))
            .containsExactly(Rename("p", "New"))
        assertThat(navidromePlaylistEditOps("p", "Old", listOf("a"), " ", listOf("a"))).isEmpty()
    }

    @Test
    fun `a delete replaces every queued change of its playlist`() {
        val queue = listOf(AddSongs("p", listOf("a")), Rename("q", "Q"), Reorder("p", listOf("a")))

        assertThat(queue.plusCoalesced(Delete("p"))).containsExactly(Rename("q", "Q"), Delete("p")).inOrder()
    }

    @Test
    fun `a newer rename or reorder replaces the older one`() {
        val queue = listOf(Rename("p", "A"), Reorder("p", listOf("a", "b")), AddSongs("p", listOf("c")))

        assertThat(queue.plusCoalesced(Rename("p", "B")).plusCoalesced(Reorder("p", listOf("c", "b", "a"))))
            .containsExactly(AddSongs("p", listOf("c")), Rename("p", "B"), Reorder("p", listOf("c", "b", "a")))
            .inOrder()
    }

    @Test
    fun `queued ops survive encoding`() {
        val ops = listOf(
            Create("navidrome_playlist:pending-1"),
            Create(
                "navidrome_playlist:pending-2", SentPlaylist("Mix", listOf("a", "song:b"), listOf("old")),
                refusals = 2, createdId = "p9"
            ),
            Rename("p", "Name \"quoted\""),
            AddSongs("p", listOf("a", "song:b")),
            RemoveSongs("p", listOf("c")),
            RemoveCopies("p", "song:a", copies = listOf(0, 2), outOf = 3),
            Reorder("p", listOf("b", "a")),
            Delete("q")
        )

        assertThat(NavidromePlaylistOpCodec.decode(NavidromePlaylistOpCodec.encode(ops))).isEqualTo(ops)
        assertThat(NavidromePlaylistOpCodec.decode("not json")).isEmpty()
    }

    @Test
    fun `only failures the server may get over are retried`() {
        assertThat(isRetryableWriteBackFailure(IOException("offline"))).isTrue()
        assertThat(isRetryableWriteBackFailure(HttpStatusException(503))).isTrue()
        assertThat(isRetryableWriteBackFailure(HttpStatusException(429, 600))).isTrue()
        assertThat(isRetryableWriteBackFailure(SubsonicException(40, "Wrong username or password"))).isTrue()

        assertThat(isRetryableWriteBackFailure(HttpStatusException(501))).isFalse()
        assertThat(isRetryableWriteBackFailure(HttpStatusException(404))).isFalse()
        assertThat(isRetryableWriteBackFailure(SubsonicException(50, "Not owner"))).isFalse()
        assertThat(isRetryableWriteBackFailure(SubsonicException(70, "Not found"))).isFalse()
    }
}
