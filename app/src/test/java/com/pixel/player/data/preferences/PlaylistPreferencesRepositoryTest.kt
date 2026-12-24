package com.pixel.player.data.preferences

import com.pixel.player.data.database.LocalPlaylistDao
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.PlaylistSongEntity
import com.pixel.player.data.database.PlaylistWithSongsEntity
import com.pixel.player.data.database.TransitionDao
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SMART_PLAYLIST_SOURCE_LEGACY
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PlaylistPreferencesRepositoryTest {

    private val playlistDao = mockk<LocalPlaylistDao>(relaxed = true)
    private val transitionDao = mockk<TransitionDao>(relaxed = true)
    private val userPreferences = mockk<UserPreferencesRepository>(relaxed = true)
    private val equalizerPreferences = mockk<EqualizerPreferencesRepository>(relaxed = true)

    private fun repository(
        storedIds: List<String>,
        source: String = "LOCAL",
    ): PlaylistPreferencesRepository {
        val rows = storedIds.mapIndexed { index, songId ->
            PlaylistSongEntity(playlistId = PLAYLIST_ID, songId = songId, sortOrder = index)
        }
        val playlistWithSongs = PlaylistWithSongsEntity(
            playlist = PlaylistEntity(id = PLAYLIST_ID, name = "Mix", source = source),
            songs = rows,
        )
        coEvery { playlistDao.getPlaylistCount() } returns 1
        every { playlistDao.observePlaylistsWithSongs() } returns flowOf(listOf(playlistWithSongs))
        coEvery { playlistDao.getPlaylistWithSongsById(PLAYLIST_ID) } returns playlistWithSongs
        every { playlistDao.observePlaylistSongs(PLAYLIST_ID) } returns flowOf(rows)
        return PlaylistPreferencesRepository(playlistDao, userPreferences, transitionDao, equalizerPreferences)
    }

    @Test
    fun `a reordered permutation is saved`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "c"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("c", "a", "b"))

        assertEquals(listOf("c", "a", "b"), saved)
        coVerify(exactly = 1) { playlistDao.replacePlaylistSongs(PLAYLIST_ID, listOf("c", "a", "b")) }
    }

    @Test
    fun `songs missing from the visible order keep their stored positions`() = runTest {
        val repository = repository(storedIds = listOf("a", "hidden", "b"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a"))

        assertEquals(listOf("b", "hidden", "a"), saved)
        coVerify(exactly = 1) { playlistDao.replacePlaylistSongs(PLAYLIST_ID, listOf("b", "hidden", "a")) }
    }

    @Test
    fun `an order that drops one copy of a shown song is refused without writing`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "a"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a"))

        assertNull(saved)
        coVerify(exactly = 0) { playlistDao.replacePlaylistSongs(any(), any()) }
    }

    @Test
    fun `an order with a song that is not in the playlist is refused without writing`() = runTest {
        val repository = repository(storedIds = listOf("a", "b"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a", "foreign"))

        assertNull(saved)
        coVerify(exactly = 0) { playlistDao.replacePlaylistSongs(any(), any()) }
    }

    @Test
    fun `duplicate songs can swap places with other songs`() = runTest {
        val repository = repository(storedIds = listOf("a", "a", "b"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("a", "b", "a"))

        assertEquals(listOf("a", "b", "a"), saved)
        coVerify(exactly = 1) { playlistDao.replacePlaylistSongs(PLAYLIST_ID, listOf("a", "b", "a")) }
    }

    @Test
    fun `an order that changes how often a song appears is refused`() = runTest {
        val repository = repository(storedIds = listOf("a", "a", "b"))

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("a", "b", "b"))

        assertNull(saved)
        coVerify(exactly = 0) { playlistDao.replacePlaylistSongs(any(), any()) }
    }

    @Test
    fun `smart playlists cannot be reordered`() = runTest {
        val repository = repository(storedIds = listOf("a", "b"), source = SMART_PLAYLIST_SOURCE_LEGACY)

        val saved = repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a"))

        assertNull(saved)
        coVerify(exactly = 0) { playlistDao.replacePlaylistSongs(any(), any()) }
    }

    @Test
    fun `deleting a playlist deletes its transition rules`() = runTest {
        val repository = repository(storedIds = listOf("a", "b"))

        repository.deletePlaylist(PLAYLIST_ID)

        coVerify(exactly = 1) { playlistDao.deletePlaylistWithSongs(PLAYLIST_ID) }
        coVerify(exactly = 1) { transitionDao.deleteRulesForPlaylist(PLAYLIST_ID) }
    }

    @Test
    fun `removing every copy of a track deletes only that track's rules`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "b", "c"))

        repository.updatePlaylist(playlist(songIds = listOf("a", "b")))

        coVerify(exactly = 1) { transitionDao.deleteRulesForTrack(PLAYLIST_ID, "c") }
        coVerify(exactly = 1) { transitionDao.deleteRulesForTrack(any(), any()) }
    }

    @Test
    fun `removing one copy of a duplicated track keeps its rules`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "b", "c"))

        repository.updatePlaylist(playlist(songIds = listOf("a", "b", "c")))

        coVerify(exactly = 0) { transitionDao.deleteRulesForTrack(any(), any()) }
    }

    @Test
    fun `replacing a playlist's songs leaves its name and date alone`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        coEvery { playlistDao.replaceSongsOfExistingPlaylist(PLAYLIST_ID, listOf("a", "b")) } returns true

        assertTrue(repository.replacePlaylistSongs(PLAYLIST_ID, listOf("a", "b")))

        coVerify(exactly = 1) { playlistDao.replaceSongsOfExistingPlaylist(PLAYLIST_ID, listOf("a", "b")) }
        coVerify(exactly = 0) { playlistDao.upsertPlaylist(any()) }
    }

    @Test
    fun `deleting a playlist forgets its equalizer preset`() = runTest {
        val repository = repository(storedIds = listOf("a"))

        repository.deletePlaylist(PLAYLIST_ID)

        coVerify(exactly = 1) { equalizerPreferences.setPlaylistEqPreset(PLAYLIST_ID, null) }
    }

    @Test
    fun `a playlist moved to another id takes everything stored about it along`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        coEvery { playlistDao.rekeyPlaylist(PLAYLIST_ID, "new", "NAVIDROME") } returns true

        assertTrue(repository.rekeyPlaylist(PLAYLIST_ID, "new", "NAVIDROME"))

        coVerify { transitionDao.rekeyPlaylistRules(PLAYLIST_ID, "new") }
        coVerify { userPreferences.rekeyPlaylist(PLAYLIST_ID, "new") }
        coVerify { equalizerPreferences.rekeyPlaylistEqPreset(PLAYLIST_ID, "new") }
    }

    @Test
    fun `an edit under the old id reaches the moved playlist`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        coEvery { playlistDao.rekeyPlaylist("pending", PLAYLIST_ID, "NAVIDROME") } returns true
        repository.rekeyPlaylist("pending", PLAYLIST_ID, "NAVIDROME")

        repository.addSongsToPlaylist("pending", listOf("b"))

        coVerify(exactly = 1) { playlistDao.replacePlaylistSongs(PLAYLIST_ID, listOf("a", "b")) }
        assertEquals(PLAYLIST_ID, repository.currentPlaylistId("pending"))
    }

    @Test
    fun `a playlist deleted before it moved leaves the rules of the other id alone`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        coEvery { playlistDao.rekeyPlaylist("gone", PLAYLIST_ID, "NAVIDROME") } returns false

        assertFalse(repository.rekeyPlaylist("gone", PLAYLIST_ID, "NAVIDROME"))

        coVerify(exactly = 0) { transitionDao.rekeyPlaylistRules(any(), any()) }
        assertEquals("gone", repository.currentPlaylistId("gone"))
    }

    private fun playlist(songIds: List<String>) = Playlist(id = PLAYLIST_ID, name = "Mix", songIds = songIds)

    private companion object {
        const val PLAYLIST_ID = "p"
    }
}
