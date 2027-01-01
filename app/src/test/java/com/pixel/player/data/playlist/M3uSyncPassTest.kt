package com.pixel.player.data.playlist

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.FakeLocalPlaylistDao
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.M3uSyncPreferences
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class M3uSyncPassTest {

    @TempDir
    lateinit var tempDir: File

    private class FakeFolder : M3uFolder {
        val texts = LinkedHashMap<M3uDocument, String>()
        val names: List<String> get() = texts.keys.map { it.name }

        fun text(name: String): String = texts.entries.single { it.key.name == name }.value

        fun put(name: String, text: String) {
            texts[M3uDocument("content://tree/$name", name)] = text
        }

        fun delete(name: String) {
            texts.keys.removeAll { it.name == name }
        }

        override fun list() = texts.keys.filter { isM3uFileName(it.name) }

        override fun read(document: M3uDocument) = texts.getValue(document)

        override fun write(current: M3uDocument?, desiredName: String, content: String): M3uDocument {
            texts.remove(current)
            put(desiredName, content)
            return texts.keys.last()
        }

        override fun setAside(document: M3uDocument) {
            put(document.name.substringBeforeLast('.') + ".bak", texts.getValue(document))
            texts.remove(document)
        }
    }

    private val folder = FakeFolder()
    private var library = listOf(song("1"), song("2"), song("3"))
    private val music = mockk<MusicRepository> { coEvery { getAllSongsOnce() } answers { library } }
    private lateinit var playlistDao: FakeLocalPlaylistDao
    private lateinit var playlists: PlaylistPreferencesRepository
    private lateinit var preferences: M3uSyncPreferences

    private suspend fun TestScope.setUp(vararg stored: Playlist) {
        val dataStore = PreferenceDataStoreFactory.create(scope = backgroundScope) { File(tempDir, "settings.preferences_pb") }
        preferences = M3uSyncPreferences(dataStore, Json)
        preferences.selectTree("content://tree")
        playlistDao = FakeLocalPlaylistDao(*stored)
        val userPreferences = mockk<UserPreferencesRepository>(relaxed = true) {
            every { movedPlaylistIdsFlow } returns flowOf(emptyMap())
        }
        playlists = PlaylistPreferencesRepository(
            playlistDao, userPreferences, mockk(relaxed = true), mockk(relaxed = true), preferences,
            { mockk(relaxed = true) }, backgroundScope
        )
    }

    private suspend fun sync(decision: M3uConflictDecision? = null) =
        M3uSyncPass(folder, preferences.snapshot(), playlists, music, preferences, decision).run()

    private suspend fun resolve(conflict: M3uSyncConflict, choice: M3uConflictChoice): M3uSyncReport {
        assertThat(conflict.choices).contains(choice)
        return sync(M3uConflictDecision(conflict, choice))
    }

    private fun M3uSyncReport.conflict(reason: M3uConflictReason): M3uSyncConflict =
        conflicts.single().also { assertThat(it.reason).isEqualTo(reason) }

    private fun entries(fileName: String): List<String> = folder.text(fileName).lines().filter { it.startsWith("/") }

    private suspend fun storedPlaylists(): List<Playlist> = playlists.getPlaylistsOnce()

    @Test
    fun `a playlist deleted in the app stays deleted and its file is set aside`() = runTest {
        setUp(road("1", "2"))
        sync()

        playlists.deletePlaylist("road")
        sync()
        sync()

        assertThat(storedPlaylists()).isEmpty()
        assertThat(folder.names).containsExactly("Road.bak")
        assertThat(preferences.snapshot().deletedPlaylistIds).isEmpty()
        assertThat(preferences.snapshot().links).isEmpty()
    }

    @Test
    fun `a file changed since its playlist was deleted waits for the user`() = runTest {
        setUp(road("1", "2"))
        sync()
        playlists.deletePlaylist("road")
        folder.put("Road.m3u8", folder.text("Road.m3u8") + "/Music/3.mp3\n")

        sync()
        val conflict = sync().conflict(M3uConflictReason.PLAYLIST_DELETED)
        assertThat(storedPlaylists()).isEmpty()
        assertThat(folder.names).containsExactly("Road.m3u8")

        resolve(conflict, M3uConflictChoice.READ_FILE)

        assertThat(playlistDao.songIds("road")).containsExactly("1", "2", "3").inOrder()
        assertThat(sync().conflicts).isEmpty()
    }

    @Test
    fun `a playlist missing after a restore comes back, for good`() = runTest {
        setUp(road("1", "2"))
        sync()

        playlists.replaceAppPlaylists(emptyList())
        sync()

        assertThat(playlistDao.songIds("road")).containsExactly("1", "2").inOrder()
        assertThat(sync().unchanged).isEqualTo(1)
    }

    @Test
    fun `a deleted file is only written again, or its playlist deleted, when the user says so`() = runTest {
        setUp(road("1"))
        sync()
        folder.delete("Road.m3u8")

        val conflict = sync().conflict(M3uConflictReason.FILE_DELETED)
        assertThat(folder.names).isEmpty()

        resolve(conflict, M3uConflictChoice.WRITE_FILE)
        assertThat(entries("Road.m3u8")).containsExactly("/Music/1.mp3")

        folder.delete("Road.m3u8")
        resolve(sync().conflict(M3uConflictReason.FILE_DELETED), M3uConflictChoice.DELETE_PLAYLIST)
        assertThat(sync().conflicts).isEmpty()
        assertThat(storedPlaylists()).isEmpty()
        assertThat(folder.names).isEmpty()
    }

    @Test
    fun `songs on an unmounted card stay in the playlist and return to the file with it`() = runTest {
        setUp(road("1", "2"))
        sync()
        val complete = folder.text("Road.m3u8")

        library = listOf(song("1"), song("3"))
        assertThat(sync().conflicts).isEmpty()
        assertThat(folder.text("Road.m3u8")).isEqualTo(complete)

        playlists.addSongsToPlaylist("road", listOf("3"))
        val conflict = sync().conflict(M3uConflictReason.MISSING_SONGS)
        assertThat(conflict.missingSongIds).containsExactly("2")
        assertThat(folder.text("Road.m3u8")).isEqualTo(complete)

        resolve(conflict, M3uConflictChoice.WRITE_FILE)
        assertThat(entries("Road.m3u8")).containsExactly("/Music/1.mp3", "/Music/3.mp3").inOrder()
        assertThat(playlistDao.songIds("road")).containsExactly("1", "2", "3").inOrder()
        assertThat(sync().conflicts).isEmpty()

        library = listOf(song("1"), song("2"), song("3"))
        sync()
        assertThat(entries("Road.m3u8")).containsExactly("/Music/1.mp3", "/Music/2.mp3", "/Music/3.mp3").inOrder()
    }

    @Test
    fun `a song that is away is neither replaced by one with its file name nor dropped`() = runTest {
        val onCard = song("1", path = "/storage/SD/X/01 Intro.mp3")
        val namesake = song("9", path = "/Music/Y/01 Intro.mp3")
        library = listOf(onCard, namesake, song("2"), song("3"))
        setUp(road("1", "2"))
        sync()

        library = library - onCard
        folder.put("Road.m3u8", folder.text("Road.m3u8") + "/Music/3.mp3\n")
        val conflict = sync().conflict(M3uConflictReason.UNMATCHED_ENTRIES)
        assertThat(conflict.unmatchedEntries).containsExactly(onCard.path)
        assertThat(playlistDao.songIds("road")).containsExactly("1", "2").inOrder()

        resolve(conflict, M3uConflictChoice.READ_FILE)
        assertThat(playlistDao.songIds("road")).containsExactly("1", "2", "3").inOrder()
    }

    @Test
    fun `a sync between recording a deletion and deleting the playlist doesn't bring it back`() = runTest {
        setUp(road("1", "2"))
        sync()

        preferences.markPlaylistDeleted("road")
        sync()
        playlistDao.deletePlaylistWithSongs("road")
        sync()
        sync()

        assertThat(storedPlaylists()).isEmpty()
        assertThat(folder.names).containsExactly("Road.bak")
    }

    @Test
    fun `a playlist restored after it was deleted keeps its file and no longer counts as deleted`() = runTest {
        setUp(road("1", "2"))
        sync()

        playlists.deletePlaylist("road")
        playlists.replaceAppPlaylists(listOf(road("1", "2")))
        sync()

        assertThat(preferences.snapshot().deletedPlaylistIds).isEmpty()
        assertThat(folder.names).containsExactly("Road.m3u8")
    }

    @Test
    fun `an edited file keeps the songs it had to leave out in the playlist`() = runTest {
        setUp(road("1", "2", "3"))
        sync()
        library = listOf(song("1"), song("3"))
        playlists.renamePlaylist("road", "Way")
        resolve(sync().conflict(M3uConflictReason.MISSING_SONGS), M3uConflictChoice.WRITE_FILE)

        val file = folder.text("Way.m3u8").lines()
        folder.put("Way.m3u8", file.filterNot { it == "/Music/3.mp3" }.joinToString("\n"))
        assertThat(sync().imported).isEqualTo(1)

        assertThat(playlistDao.songIds("road")).containsExactly("1", "2").inOrder()
    }

    @Test
    fun `only the missing songs the user saw leave the playlist`() = runTest {
        setUp(road("1", "2", "3"))
        sync()
        library = listOf(song("1"), song("3"))
        playlists.renamePlaylist("road", "Way")
        val seen = sync().conflict(M3uConflictReason.MISSING_SONGS)

        library = listOf(song("1"))
        val report = resolve(seen, M3uConflictChoice.REMOVE_MISSING_SONGS)
        assertThat(report.conflict(M3uConflictReason.MISSING_SONGS).missingSongIds).containsExactly("2", "3")
        assertThat(playlistDao.songIds("road")).containsExactly("1", "2", "3").inOrder()

        library = listOf(song("1"), song("3"))
        resolve(seen, M3uConflictChoice.REMOVE_MISSING_SONGS)
        assertThat(playlistDao.songIds("road")).containsExactly("1", "3").inOrder()
        assertThat(entries("Way.m3u8")).containsExactly("/Music/1.mp3", "/Music/3.mp3").inOrder()
    }

    @Test
    fun `the user picks a side when both changed`() = runTest {
        setUp(road("1"), Playlist("gym", "Gym", listOf("1")))
        sync()
        for (id in listOf("road", "gym")) playlists.addSongsToPlaylist(id, listOf("2"))
        for (name in listOf("Road.m3u8", "Gym.m3u8")) folder.put(name, folder.text(name) + "/Music/3.mp3\n/old/gone.mp3\n")

        val conflicts = sync().conflicts.associateBy { it.name }
        assertThat(conflicts.values.map { it.reason }.toSet()).containsExactly(M3uConflictReason.BOTH_CHANGED)
        assertThat(conflicts.getValue("Road").unmatchedEntries).containsExactly("/old/gone.mp3")

        resolve(conflicts.getValue("Road"), M3uConflictChoice.WRITE_FILE)
        resolve(conflicts.getValue("Gym"), M3uConflictChoice.READ_FILE)

        assertThat(entries("Road.m3u8")).containsExactly("/Music/1.mp3", "/Music/2.mp3").inOrder()
        assertThat(playlistDao.songIds("gym")).containsExactly("1", "3").inOrder()
        assertThat(sync().conflicts).isEmpty()
    }

    @Test
    fun `only a renamed file renames its playlist`() = runTest {
        setUp(Playlist("live", "AC/DC: Live?", listOf("1")))
        sync()
        assertThat(folder.names).containsExactly("AC_DC_ Live_.m3u8")

        val edited = folder.text("AC_DC_ Live_.m3u8") + "/Music/2.mp3\n"
        folder.put("AC_DC_ Live_.m3u8", edited)
        sync()
        assertThat(playlistDao.playlist("live")?.name).isEqualTo("AC/DC: Live?")
        assertThat(playlistDao.songIds("live")).containsExactly("1", "2").inOrder()

        folder.delete("AC_DC_ Live_.m3u8")
        folder.put("Rock.m3u8", edited)
        sync()
        assertThat(playlistDao.playlist("live")?.name).isEqualTo("Rock")
    }

    @Test
    fun `a file from another app is imported once, even when the sync was cut off before it was saved`() = runTest {
        setUp()
        folder.put("Party.m3u", "#EXTM3U\n/Music/1.mp3\n/Music/3.mp3\n")
        sync()

        // The playlist is there, but the link to its file never got saved.
        preferences.disable()
        preferences.selectTree("content://tree")
        sync()

        val party = storedPlaylists().single()
        assertThat(party.name).isEqualTo("Party")
        assertThat(party.songIds).containsExactly("1", "3").inOrder()
        assertThat(folder.names).containsExactly("Party.m3u")
    }

    @Test
    fun `a file never takes over a playlist that isn't synced`() = runTest {
        val onServer = Playlist("navidrome_playlist_7", "Server mix", listOf("1"), source = "NAVIDROME")
        setUp(onServer)
        folder.put("Mix.m3u8", M3uManager.generateContent(onServer, listOf(song("2"))))

        sync().conflict(M3uConflictReason.ID_IN_USE)

        assertThat(storedPlaylists()).containsExactly(onServer)
    }

    @Test
    fun `an emptied file doesn't empty its playlist`() = runTest {
        setUp(road("1", "2"))
        sync()
        folder.put("Road.m3u8", "")

        sync().conflict(M3uConflictReason.UNREADABLE_FILE)

        assertThat(playlistDao.songIds("road")).containsExactly("1", "2").inOrder()
    }

    private fun road(vararg songIds: String) = Playlist("road", "Road", songIds.toList())

    private fun song(id: String, path: String = "/Music/$id.mp3") = Song(
        id = id,
        title = "Song $id",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = path,
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 60_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )
}
