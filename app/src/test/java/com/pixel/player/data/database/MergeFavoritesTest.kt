package com.pixel.player.data.database

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class MergeFavoritesTest {

    private fun row(isFavorite: Boolean, timestamp: Long, position: Int) =
        FavoritesEntity(songId = 1L, isFavorite = isFavorite, timestamp = timestamp, customPosition = position)

    @Test
    fun `a like moves to an unliked song without taking its place away`() {
        val own = row(isFavorite = false, timestamp = 10L, position = 4)

        assertEquals(row(true, 20L, 4), mergeFavorites(own, listOf(row(true, 20L, 0))))
        assertEquals(row(true, 20L, 4), mergeFavorites(own, listOf(row(true, 20L, 9))))
    }

    @Test
    fun `a liked song keeps its own like and only takes a place it lacks`() {
        val moved = listOf(row(isFavorite = false, timestamp = 20L, position = 9))

        assertEquals(row(true, 10L, 9), mergeFavorites(row(true, 10L, 0), moved))
        assertEquals(row(true, 10L, 4), mergeFavorites(row(true, 10L, 4), moved))
    }

    @Test
    fun `of several songs that become one, the like and a place both stay`() {
        val moved = listOf(row(false, 10L, 3), row(true, 20L, 0))

        assertEquals(row(true, 20L, 3), mergeFavorites(null, moved))
    }
}
