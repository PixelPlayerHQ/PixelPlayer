package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.TransitionSettings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalPlaylistDaoTest {

    private lateinit var database: PixelPlayerDatabase
    private lateinit var playlistDao: LocalPlaylistDao

    @Before
    fun createDatabase() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        playlistDao = database.localPlaylistDao()
    }

    @After
    fun closeDatabase() {
        database.close()
    }

    @Test
    fun repeatedTracksRemainAtEachPlaylistPosition() = runTest {
        playlistDao.replacePlaylistSongs(
            playlistId = "playlist-1",
            songIds = listOf("intro", "chorus", "chorus", "outro"),
        )

        assertThat(storedSongIds("playlist-1"))
            .containsExactly("intro", "chorus", "chorus", "outro")
            .inOrder()
    }

    @Test
    fun editsMadeAtTheSameTimeAllCount(): Unit = runBlocking {
        playlistDao.insertPlaylist(PlaylistEntity(id = "playlist-1", name = "Road trip"), listOf("0"))

        withContext(Dispatchers.Default) {
            (1..25).forEach { number ->
                launch { playlistDao.editPlaylist("playlist-1") { it.copy(songIds = it.songIds + "$number") } }
                launch { playlistDao.editPlaylist("playlist-1") { it.copy(name = "Name $number") } }
                launch { playlistDao.editPlaylist("playlist-1") { it.copy(songIds = it.songIds.reversed()) } }
            }
        }

        assertThat(storedSongIds("playlist-1")).containsExactlyElementsIn((0..25).map { "$it" })
        assertThat(playlistDao.getPlaylistById("playlist-1")?.name).startsWith("Name ")
    }

    @Test
    fun editingADeletedPlaylistWritesNothing() = runTest {
        val edit = playlistDao.editPlaylist("deleted") { it.copy(songIds = listOf("intro")) }

        assertThat(edit).isNull()
        assertThat(storedSongIds("deleted")).isEmpty()
    }

    @Test
    fun aPreviewLeavesOutSongsTheLibraryDoesNotHave() = runTest {
        val musicDao = database.musicDao()
        musicDao.insertArtists(listOf(ArtistEntity(1L, "Artist", 0)))
        musicDao.insertAlbums(listOf(AlbumEntity(1L, "Album", "Artist", 1L, null, 0, 0, 2026)))
        musicDao.insertSongs((1L..5L).map(::song) + song(-7L))
        playlistDao.insertPlaylist(
            PlaylistEntity(id = "mixed", name = "Mixed"),
            listOf("99", "3", "navidrome_x", "1", "1", "-7", "2", "98")
        )
        playlistDao.insertPlaylist(PlaylistEntity(id = "gone", name = "Gone"), listOf("99"))

        val previews = playlistDao.observePlaylistPreviews().first().associateBy { it.playlistId }

        assertThat(previews["mixed"]).isEqualTo(PlaylistPreviewRow("mixed", 5, "3,1,1,-7"))
        assertThat(previews["gone"]).isEqualTo(PlaylistPreviewRow("gone", 0, null))
    }

    @Test
    fun aPreviewLeavesOutSongsInExcludedFolders() = runTest {
        val musicDao = database.musicDao()
        musicDao.insertArtists(listOf(ArtistEntity(1L, "Artist", 0)))
        musicDao.insertAlbums(listOf(AlbumEntity(1L, "Album", "Artist", 1L, null, 0, 0, 2026)))
        musicDao.insertSongs(listOf(song(1L).copy(parentDirectoryPath = "/calls"), song(2L), song(3L)))
        playlistDao.insertPlaylist(PlaylistEntity(id = "mixed", name = "Mixed"), listOf("1", "2", "3"))

        database.localSongDao().setExcludedFolders(setOf("/calls"))
        assertThat(playlistDao.observePlaylistPreviews().first())
            .containsExactly(PlaylistPreviewRow("mixed", 2, "2,3"))

        database.localSongDao().setExcludedFolders(emptySet())
        assertThat(playlistDao.observePlaylistPreviews().first())
            .containsExactly(PlaylistPreviewRow("mixed", 3, "1,2,3"))
    }

    @Test
    fun playlistsWithASongAreFoundOnce() = runTest {
        playlistDao.insertPlaylist(PlaylistEntity(id = "twice", name = "Twice"), listOf("1", "2", "1"))
        playlistDao.insertPlaylist(PlaylistEntity(id = "other", name = "Other"), listOf("11"))

        assertThat(playlistDao.getIdsOfPlaylistsWithSong("1")).containsExactly("twice")
    }

    @Test
    fun aPlaylistMovesToItsNewIdWithSongsAndDetails() = runTest {
        val playlist = PlaylistEntity(
            id = "pending",
            name = "Road trip",
            createdAt = 1_000L,
            lastModified = 2_000L,
            coverIconName = "car",
            source = "NAVIDROME",
        )
        playlistDao.upsertPlaylist(playlist)
        playlistDao.replacePlaylistSongs("pending", listOf("intro", "outro"))
        // A sync can have stored the server's copy in the meantime.
        playlistDao.upsertPlaylist(PlaylistEntity(id = "server", name = "Server copy", source = "NAVIDROME"))
        playlistDao.replacePlaylistSongs("server", listOf("intro", "chorus", "outro"))

        val rule = TransitionRuleEntity(
            playlistId = "pending",
            fromTrackId = null,
            toTrackId = null,
            settings = TransitionSettings(durationMs = 6000),
        )
        val transitionDao = database.transitionDao()
        transitionDao.setRule(rule)
        transitionDao.setRule(rule.copy(playlistId = "server", settings = TransitionSettings(durationMs = 1000)))

        assertThat(playlistDao.rekeyPlaylist("pending", "server", "NAVIDROME")).isTrue()

        assertThat(transitionDao.getAllRulesOnce().map { it.playlistId to it.settings.durationMs })
            .containsExactly("server" to 6000)

        val stored = playlistDao.observePlaylistsWithSongs().first().single()
        assertThat(stored.playlist).isEqualTo(playlist.copy(id = "server"))
        assertThat(stored.songs.sortedBy { it.sortOrder }.map(PlaylistSongEntity::songId))
            .containsExactly("intro", "outro")
            .inOrder()
        assertThat(storedSongIds("pending")).isEmpty()
    }

    @Test
    fun movingADeletedPlaylistLeavesTheOtherOneAlone() = runTest {
        playlistDao.upsertPlaylist(PlaylistEntity(id = "server", name = "Server copy", source = "NAVIDROME"))
        playlistDao.replacePlaylistSongs("server", listOf("intro"))

        assertThat(playlistDao.rekeyPlaylist("deleted", "server", "NAVIDROME")).isFalse()

        assertThat(storedSongIds("server")).hasSize(1)
    }

    @Test
    fun replacingAppPlaylistsKeepsServerPlaylists() = runTest {
        playlistDao.upsertPlaylist(PlaylistEntity(id = "old", name = "Old"))
        playlistDao.replacePlaylistSongs("old", listOf("intro"))
        playlistDao.upsertPlaylist(PlaylistEntity(id = "server", name = "Server", source = "NAVIDROME"))
        playlistDao.replacePlaylistSongs("server", listOf("-5"))

        playlistDao.replaceAppPlaylists(
            listOf(
                PlaylistEntity(id = "new", name = "New") to listOf("outro"),
                PlaylistEntity(id = "server", name = "Stale copy") to emptyList(),
            )
        )

        val stored = playlistDao.observePlaylistsWithSongs().first().associateBy { it.playlist.id }
        assertThat(stored.keys).containsExactly("new", "server")
        assertThat(stored.getValue("server").playlist.name).isEqualTo("Server")
        assertThat(stored.getValue("server").songs.map(PlaylistSongEntity::songId)).containsExactly("-5")
        assertThat(storedSongIds("old")).isEmpty()
    }

    private fun storedSongIds(playlistId: String): List<String> = database.query(
        "SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY sort_order",
        arrayOf<Any?>(playlistId)
    ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }

    private fun song(id: Long) = SongEntity(
        id = id, title = "Song $id", artistName = "Artist", artistId = 1L, albumName = "Album", albumId = 1L,
        contentUriString = "content://$id", albumArtUriString = null, duration = 1_000, genre = null,
        filePath = "/music/$id.mp3", parentDirectoryPath = "/music"
    )
}
