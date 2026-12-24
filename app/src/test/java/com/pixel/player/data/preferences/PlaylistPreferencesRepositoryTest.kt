package com.pixel.player.data.preferences

import com.pixel.player.data.database.FakeLocalPlaylistDao
import com.pixel.player.data.database.TransitionDao
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SMART_PLAYLIST_SOURCE_LEGACY
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class PlaylistPreferencesRepositoryTest {

    private lateinit var playlistDao: FakeLocalPlaylistDao
    private val transitionDao = mockk<TransitionDao>(relaxed = true)
    private val movedIds = MutableStateFlow<Map<String, String>>(emptyMap())
    private val userPreferences = mockk<UserPreferencesRepository>(relaxed = true) {
        every { movedPlaylistIdsFlow } returns movedIds
        coEvery { rekeyPlaylist(any(), any()) } answers { movedIds.value += firstArg<String>() to secondArg<String>() }
    }
    private val equalizerPreferences = mockk<EqualizerPreferencesRepository>(relaxed = true)

    private fun repository(vararg playlists: Playlist): PlaylistPreferencesRepository {
        playlistDao = FakeLocalPlaylistDao(*playlists)
        return PlaylistPreferencesRepository(
            playlistDao,
            userPreferences,
            transitionDao,
            equalizerPreferences,
            mockk<M3uSyncPreferences>(relaxed = true),
            CoroutineScope(Dispatchers.Unconfined),
        )
    }

    private fun repository(storedIds: List<String>, source: String = "LOCAL") = repository(
        Playlist(id = PLAYLIST_ID, name = "Mix", songIds = storedIds, lastModified = STORED_AT, source = source)
    )

    private fun storedIds(): List<String> = playlistDao.songIds(PLAYLIST_ID)

    @Test
    fun `songs added while the playlist is renamed stay, and so does the new name`() = runTest {
        val repository = repository(storedIds = listOf("0"))

        val edits = (1..20).flatMap { number ->
            listOf(
                launch { repository.addSongsToPlaylist(PLAYLIST_ID, listOf("$number")) },
                launch { repository.renamePlaylist(PLAYLIST_ID, "Name $number") },
            )
        }
        edits.joinAll()

        assertEquals((0..20).map { "$it" }, storedIds())
        assertEquals("Name 20", playlistDao.playlist(PLAYLIST_ID)?.name)
    }

    @Test
    fun `a reorder and a sync that adds a song at the same time both count`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "c"))

        joinAll(
            launch { repository.editPlaylist(PLAYLIST_ID) { it.copy(songIds = listOf("a", "b", "c", "new")) } },
            launch { repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("c", "a", "b")) },
        )

        assertEquals(listOf("c", "a", "b", "new"), storedIds())
    }

    @Test
    fun `only the chosen copy of a repeated song is removed, or every copy when none is named`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "a", "c", "a"))

        repository.removeSongFromPlaylist(PLAYLIST_ID, "a", copy = 1)
        assertEquals(listOf("a", "b", "c", "a"), storedIds())

        repository.removeSongFromPlaylist(PLAYLIST_ID, "a")
        assertEquals(listOf("b", "c"), storedIds())
    }

    @Test
    fun `adding a song keeps the repeated ones and skips songs the playlist has`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "a"))

        repository.addSongsToPlaylist(PLAYLIST_ID, listOf("d", "b", "c", "d"))

        assertEquals(listOf("a", "b", "a", "d", "c"), storedIds())
    }

    @Test
    fun `stations and files of other apps are never stored`() = runTest {
        val repository = repository(storedIds = listOf("1"))

        repository.addSongsToPlaylist(PLAYLIST_ID, listOf("external:content://files/2", "3"))
        val created = repository.createPlaylist("Queue", songIds = listOf("external:content://files/2", "3"))

        assertEquals(listOf("1", "3"), storedIds())
        assertEquals(listOf("3"), playlistDao.songIds(created.id))
    }

    @Test
    fun `a reordered playlist keeps the copies of a song where they were put`() = runTest {
        val repository = repository(storedIds = listOf("a", "a", "b", "a"))

        repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("a", "b", "a", "a"))

        assertEquals(listOf("a", "b", "a", "a"), storedIds())
    }

    @Test
    fun `songs missing from the visible order keep their stored positions`() = runTest {
        val repository = repository(storedIds = listOf("a", "hidden", "b"))

        repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a"))

        assertEquals(listOf("b", "hidden", "a"), storedIds())
    }

    @Test
    fun `smart playlists cannot be reordered or added to`() = runTest {
        val repository = repository(storedIds = listOf("a", "b"), source = SMART_PLAYLIST_SOURCE_LEGACY)

        assertNull(repository.reorderSongsInPlaylist(PLAYLIST_ID, listOf("b", "a")))
        assertNull(repository.addSongsToPlaylist(PLAYLIST_ID, listOf("c")))

        assertEquals(listOf("a", "b"), storedIds())
    }

    @Test
    fun `an edit dates the playlist only when it changes something and may`() = runTest {
        val repository = repository(storedIds = listOf("a"))

        assertNotNull(repository.addSongsToPlaylist(PLAYLIST_ID, listOf("a")))
        assertEquals(STORED_AT, playlistDao.playlist(PLAYLIST_ID)?.lastModified)

        repository.editPlaylist(PLAYLIST_ID, keepDate = true) { it.copy(songIds = listOf("a", "b")) }
        assertEquals(STORED_AT, playlistDao.playlist(PLAYLIST_ID)?.lastModified)
        assertEquals(listOf("a", "b"), storedIds())

        repository.addSongsToPlaylist(PLAYLIST_ID, listOf("c"))
        assertTrue(playlistDao.playlist(PLAYLIST_ID)!!.lastModified > STORED_AT)
    }

    @Test
    fun `editing a deleted playlist does not bring it back`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        repository.deletePlaylist(PLAYLIST_ID)

        assertNull(repository.addSongsToPlaylist(PLAYLIST_ID, listOf("b")))

        assertNull(playlistDao.playlist(PLAYLIST_ID))
        assertEquals(emptyList<String>(), playlistDao.getIdsOfPlaylistsWithSong("b"))
    }

    @Test
    fun `deleted songs leave every playlist and no other song does`() = runTest {
        val repository = repository(
            Playlist(id = "one", name = "One", songIds = listOf("a", "b", "a", "d")),
            Playlist(id = "two", name = "Two", songIds = listOf("c")),
        )

        repository.removeSongsFromAllPlaylists(setOf("a", "d"))

        assertEquals(listOf("b"), playlistDao.songIds("one"))
        assertEquals(listOf("c"), playlistDao.songIds("two"))
    }

    @Test
    fun `deleting a playlist deletes the cover only it used`(@TempDir filesDir: File) = runTest {
        val cover = File(filesDir, "playlist_cover_1.jpg").apply { writeText("jpg") }
        val repository = repository(
            Playlist(id = "one", name = "One", songIds = emptyList(), coverImageUri = cover.path),
            Playlist(id = "two", name = "Two", songIds = emptyList(), coverImageUri = cover.path),
        )

        repository.deletePlaylist("one")
        assertTrue(cover.exists())

        repository.deletePlaylist("two")
        assertFalse(cover.exists())
    }

    @Test
    fun `deleting a playlist deletes its transition rules and equalizer preset`() = runTest {
        val repository = repository(storedIds = listOf("a", "b"))

        repository.deletePlaylist(PLAYLIST_ID)

        assertNull(playlistDao.playlist(PLAYLIST_ID))
        coVerify(exactly = 1) { transitionDao.deleteRulesForPlaylist(PLAYLIST_ID) }
        coVerify(exactly = 1) { equalizerPreferences.setPlaylistEqPreset(PLAYLIST_ID, null) }
    }

    @Test
    fun `a track's transition rules go with its last copy`() = runTest {
        val repository = repository(storedIds = listOf("a", "b", "b", "c"))

        repository.removeSongFromPlaylist(PLAYLIST_ID, "b", copy = 0)
        coVerify(exactly = 0) { transitionDao.deleteRulesForTrack(any(), any()) }

        repository.removeSongFromPlaylist(PLAYLIST_ID, "b", copy = 0)
        coVerify(exactly = 1) { transitionDao.deleteRulesForTrack(PLAYLIST_ID, "b") }
        coVerify(exactly = 1) { transitionDao.deleteRulesForTrack(any(), any()) }
    }

    @Test
    fun `a playlist moved to another id takes everything stored about it along`() = runTest {
        val repository = repository(storedIds = listOf("a"))

        playlistDao.transitionRules = mapOf(PLAYLIST_ID to 2, "new" to 1)

        assertTrue(repository.rekeyPlaylist(PLAYLIST_ID, "new", "NAVIDROME"))

        assertEquals(listOf("a"), playlistDao.songIds("new"))
        assertEquals(mapOf("new" to 2), playlistDao.transitionRules)
        coVerify { userPreferences.rekeyPlaylist(PLAYLIST_ID, "new") }
        coVerify { equalizerPreferences.rekeyPlaylistEqPreset(PLAYLIST_ID, "new") }
    }

    @Test
    fun `an edit under the old id reaches the moved playlist`() = runTest {
        val repository = repository(storedIds = listOf("a"))
        repository.rekeyPlaylist(PLAYLIST_ID, "new", "NAVIDROME")

        repository.addSongsToPlaylist(PLAYLIST_ID, listOf("b"))

        assertEquals(listOf("a", "b"), playlistDao.songIds("new"))
        assertEquals("new", repository.currentPlaylistId(PLAYLIST_ID))
    }

    @Test
    fun `an old id still leads to the playlist after a restart`() = runTest {
        movedIds.value = mapOf("pending" to PLAYLIST_ID)

        val repository = repository(storedIds = listOf("a"))

        assertEquals(PLAYLIST_ID, repository.getPlaylistOnce("pending")?.id)
    }

    @Test
    fun `a move cut short before the playlist moved is made again`() = runTest {
        // The settings are stored under the new id already, the playlist is not.
        movedIds.value = mapOf(PLAYLIST_ID to "new")
        val repository = repository(storedIds = listOf("a"))
        assertEquals(PLAYLIST_ID, repository.getPlaylistOnce(PLAYLIST_ID)?.id)

        assertTrue(repository.rekeyPlaylist(PLAYLIST_ID, "new", "NAVIDROME"))

        assertEquals("new", repository.getPlaylistOnce(PLAYLIST_ID)?.id)
    }

    private companion object {
        const val PLAYLIST_ID = "p"
        const val STORED_AT = 1_000L
    }
}
