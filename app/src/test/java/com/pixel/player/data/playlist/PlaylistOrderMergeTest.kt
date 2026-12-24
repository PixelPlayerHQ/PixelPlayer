package com.pixel.player.data.playlist

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PlaylistOrderMergeTest {

    @Test
    fun `hidden songs keep their positions while visible songs take the new order`() {
        val merged = mergeVisiblePlaylistOrder(
            storedIds = listOf("a", "X", "b", "c", "Y"),
            newVisibleOrder = listOf("c", "a", "b"),
        )

        assertEquals(listOf("c", "X", "a", "b", "Y"), merged)
    }

    @Test
    fun `duplicate visible songs survive a reorder around a hidden song`() {
        val merged = mergeVisiblePlaylistOrder(
            storedIds = listOf("a", "x", "a", "b"),
            newVisibleOrder = listOf("a", "b", "a"),
        )

        assertEquals(listOf("a", "x", "b", "a"), merged)
    }

    @Test
    fun `without hidden songs the result is the visible order`() {
        val merged = mergeVisiblePlaylistOrder(
            storedIds = listOf("a", "b", "c"),
            newVisibleOrder = listOf("b", "c", "a"),
        )

        assertEquals(listOf("b", "c", "a"), merged)
    }

    @Test
    fun `a visible song that is no longer stored does not come back`() {
        val merged = mergeVisiblePlaylistOrder(
            storedIds = listOf("a", "b"),
            newVisibleOrder = listOf("b", "z", "a"),
        )

        assertEquals(listOf("b", "a"), merged)
    }

    @Test
    fun `a copy stored since the order was drawn keeps its place`() {
        val merged = mergeVisiblePlaylistOrder(
            storedIds = listOf("a", "b", "a"),
            newVisibleOrder = listOf("b", "a"),
        )

        assertEquals(listOf("b", "a", "a"), merged)
    }

    @Test
    fun `an empty playlist stays empty`() {
        assertEquals(emptyList<String>(), mergeVisiblePlaylistOrder(emptyList(), emptyList()))
    }
}
