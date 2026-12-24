package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.pixel.player.data.model.SongIdMove
import com.pixel.player.data.model.SongIdMoveBatch
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class MixPreferencesTest {
    private class MemoryStore : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    @Test
    fun `upgrade defaults and bounded history survive repository recreation`() = runBlocking {
        val store = MemoryStore()
        val prefs = MixPreferences(store)
        assertTrue(prefs.recentSmartMixIds(1000).isEmpty())
        for (i in 1..4) prefs.recordSmartMix(listOf("$i"), i * 100L)
        assertEquals(setOf("2", "3", "4"), MixPreferences(store).recentSmartMixIds(1000))
        assertTrue(prefs.recentSmartMixIds(604_801_000).isEmpty())
        assertTrue(prefs.recentSmartMixIds(1).isEmpty())
        prefs.recordSmartMix((0..500).map(Int::toString), 1000)
        assertTrue(prefs.recentSmartMixIds(1000).size <= 202)
    }

    @Test
    fun `clearing history forgets requests and freshness but keeps saved playlist markers`() = runBlocking {
        val prefs = MixPreferences(MemoryStore())
        prefs.recordSmartMix(listOf("a"), 100)
        prefs.recordMixRequest("  90s   rock ")
        prefs.recordMixRequest("Workout")
        prefs.recordMixRequest("90S ROCK")
        prefs.markSmartMixPlaylist("playlist-1")
        assertEquals(listOf("90S ROCK", "Workout"), prefs.recentMixRequests())

        prefs.clearSmartMixHistory()

        assertTrue(prefs.recentSmartMixIds(200).isEmpty())
        assertTrue(prefs.recentMixRequests().isEmpty())
        assertEquals(setOf("playlist-1"), prefs.smartMixPlaylistIds())
    }

    @Test
    fun `mix exclusions toggle persist and survive clearing history`() = runBlocking {
        val store = MemoryStore()
        val prefs = MixPreferences(store)
        assertTrue(prefs.toggleSongExcludedFromMix("song-1"))
        assertTrue(prefs.toggleAlbumExcludedFromMix(42L))
        assertEquals(setOf("song-1"), prefs.excludedSongIdsFlow.first())
        assertEquals(setOf(42L), prefs.excludedAlbumIdsFlow.first())
        assertEquals(MixExclusions(setOf("song-1"), setOf(42L)), MixPreferences(store).mixExclusions())

        prefs.clearSmartMixHistory()
        assertEquals(setOf("song-1"), prefs.mixExclusions().songIds)

        assertFalse(prefs.toggleSongExcludedFromMix("song-1"))
        assertFalse(prefs.toggleAlbumExcludedFromMix(42L))
        assertEquals(MixExclusions(), prefs.mixExclusions())
    }

    @Test
    fun `an excluded song stays excluded under its new id`() = runBlocking {
        val prefs = MixPreferences(MemoryStore())
        prefs.toggleSongExcludedFromMix("5")
        prefs.toggleSongExcludedFromMix("8")

        prefs.recordSmartMix(listOf("7"), 100L)
        prefs.saveDailyMixReasons(mapOf("5" to emptyList()))
        val swap = SongIdMoveBatch("swap", listOf(SongIdMove("5", "7", "A", 1L), SongIdMove("7", "5", "B", 1L)))

        // The second time is a sync that was stopped before it could note that this is done.
        repeat(2) { prefs.moveSongIds(listOf(swap)) }

        assertEquals(setOf("7", "8"), prefs.mixExclusions().songIds)
        assertEquals(setOf("5"), prefs.recentSmartMixIds(100L))
        assertEquals(setOf("7"), prefs.dailyMixReasons().keys)
    }

    @Test
    fun `an excluded album stays excluded under its new ids`() = runBlocking {
        val prefs = MixPreferences(MemoryStore())
        listOf(1L, 2L).forEach { prefs.toggleAlbumExcludedFromMix(it) }

        prefs.moveExcludedAlbums(mapOf(1L to setOf(10L, 11L), 5L to setOf(50L)))

        assertEquals(setOf(10L, 11L, 2L), prefs.mixExclusions().albumIds)
    }
}
