package com.pixel.player.data.playlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlaylistCustomOrderTest {

    private data class Item(val id: String, val createdAt: Long)

    private fun List<Item>.idsInOrder(vararg order: String) =
        inCustomOrder(order.toList(), { it.id }, { it.createdAt }).map { it.id }

    @Test
    fun `playlists without a place come first, newest first`() {
        val playlists = listOf(Item("a", 1), Item("old", 2), Item("b", 3), Item("new", 4))

        assertEquals(listOf("new", "old", "b", "a"), playlists.idsInOrder("b", "gone", "a"))
        assertEquals(listOf("new", "b", "old", "a"), playlists.idsInOrder())
    }

    @Test
    fun `a playlist that gets another id keeps its place`() {
        assertEquals(listOf("a", "new", "c"), moveInCustomOrder(listOf("a", "old", "c"), "old", "new"))
        // An earlier playlist with the new id left its place behind.
        assertEquals(listOf("a", "new"), moveInCustomOrder(listOf("new", "a", "old"), "old", "new"))
        assertEquals(listOf("a"), moveInCustomOrder(listOf("a"), "old", "new"))
    }

    @Test
    fun `the first reorder gives every playlist a place`() {
        assertEquals(
            listOf("a", "c", "b"),
            mergePlaylistsCustomOrder(order = emptyList(), newestFirst = listOf("c", "b", "a"), shownIds = listOf("a", "c", "b"))
        )
    }

    @Test
    fun `playlists the user did not see keep their place`() {
        val order = mergePlaylistsCustomOrder(
            order = listOf("a", "switchedOff", "b"),
            newestFirst = listOf("new", "b", "switchedOff", "a"),
            shownIds = listOf("b", "a", "new")
        )

        assertEquals(listOf("b", "a", "switchedOff", "new"), order)
    }
}
