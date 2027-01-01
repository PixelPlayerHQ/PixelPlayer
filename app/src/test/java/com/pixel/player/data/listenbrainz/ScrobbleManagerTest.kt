package com.pixel.player.data.listenbrainz

import com.pixel.player.data.database.ListenBrainzDao
import com.pixel.player.data.database.ListenBrainzPendingListenEntity
import com.pixel.player.data.database.ListenBrainzSource
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.ListenBrainzPreferencesRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class ScrobbleManagerTest {

    @Test
    fun `a song of YouTube Music is scrobbled by its own switch, in the library or not`() {
        val songId = YouTubeIds.songId("dQw4w9WgXcQ")
        val song = Song.emptySong().copy(
            id = "$songId", title = "Army of Me", artist = "Björk", contentUriString = "youtube://dQw4w9WgXcQ"
        )
        val listens = mutableListOf<ListenBrainzPendingListenEntity>()
        var isYouTubeEnabled = true
        val manager = ScrobbleManager(
            musicDao = mockk<MusicDao> { coEvery { getSongByIdOnce(songId) } returns null },
            listenBrainzDao = mockk<ListenBrainzDao> { coEvery { count() } returns 0 },
            listenBrainzRepository = {
                mockk<ListenBrainzRepository> {
                    coEvery { hasToken() } returns true
                    every { isAuthorized() } returns false
                    coEvery { enqueueListen(capture(listens)) } returns true
                }
            },
            listenBrainzPreferences = mockk<ListenBrainzPreferencesRepository> {
                coEvery { isSourceEnabled(any()) } answers {
                    firstArg<String>() != ListenBrainzSource.YOUTUBE || isYouTubeEnabled
                }
            },
            youTubeLibrary = {
                mockk<YouTubeLibrary> { coEvery { rememberedSongs(listOf(songId)) } returns listOf(song) }
            },
            scope = CoroutineScope(Dispatchers.Unconfined)
        )
        fun listen() = manager.onSessionFinalized("$songId", 1L, listenedMs = 240_000L, trackDurationMs = 240_000L)

        listen()
        assertEquals(listOf("Army of Me" to ListenBrainzSource.YOUTUBE), listens.map { it.trackName to it.source })

        isYouTubeEnabled = false
        listen()
        assertEquals(1, listens.size)
    }

    @Test
    fun `long track requires four minutes`() {
        val tenMinutes = 600_000L
        assertFalse(ScrobbleManager.meetsListenThreshold(listenedMs = 239_999L, trackDurationMs = tenMinutes))
        assertTrue(ScrobbleManager.meetsListenThreshold(listenedMs = 240_000L, trackDurationMs = tenMinutes))
    }

    @Test
    fun `short track requires half its duration`() {
        val threeMinutes = 180_000L
        assertFalse(ScrobbleManager.meetsListenThreshold(listenedMs = 89_999L, trackDurationMs = threeMinutes))
        assertTrue(ScrobbleManager.meetsListenThreshold(listenedMs = 90_000L, trackDurationMs = threeMinutes))
    }

    @Test
    fun `eight minute track still needs only four minutes`() {
        val eightMinutes = 480_000L
        assertTrue(ScrobbleManager.meetsListenThreshold(listenedMs = 240_000L, trackDurationMs = eightMinutes))
    }

    @Test
    fun `unknown duration falls back to four minute rule`() {
        assertFalse(ScrobbleManager.meetsListenThreshold(listenedMs = 239_999L, trackDurationMs = 0L))
        assertTrue(ScrobbleManager.meetsListenThreshold(listenedMs = 240_000L, trackDurationMs = 0L))
        assertFalse(ScrobbleManager.meetsListenThreshold(listenedMs = 200_000L, trackDurationMs = -1L))
    }

    @Test
    fun `zero listening never scrobbles`() {
        assertFalse(ScrobbleManager.meetsListenThreshold(listenedMs = 0L, trackDurationMs = 180_000L))
    }
}
