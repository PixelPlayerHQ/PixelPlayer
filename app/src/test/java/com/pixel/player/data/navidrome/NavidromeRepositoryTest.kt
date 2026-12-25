package com.pixel.player.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.NavidromePlaylistEntity
import com.pixel.player.data.navidrome.model.NavidromeMusicFolder
import com.pixel.player.data.navidrome.model.NavidromeSong
import org.junit.jupiter.api.Test

class NavidromeRepositoryTest {

    @Test
    fun `library fallback is shown when server has no playlists but library songs are cached`() {
        val playlists = navidromePlaylistsWithLibraryFallback(
            accountId = "acct",
            playlists = emptyList(),
            librarySongCount = 42,
            libraryName = "Library",
            nowMs = 123L
        )

        assertThat(playlists).hasSize(1)
        assertThat(playlists.first().id).isEqualTo(NavidromeRepository.LIBRARY_PLAYLIST_ID)
        assertThat(playlists.first().accountId).isEqualTo("acct")
        assertThat(playlists.first().name).isEqualTo("Library")
        assertThat(playlists.first().songCount).isEqualTo(42)
        assertThat(playlists.first().lastSyncTime).isEqualTo(123L)
    }

    @Test
    fun `library fallback does not hide real playlists`() {
        val remotePlaylist = NavidromePlaylistEntity(
            accountId = "acct",
            id = "playlist-1",
            name = "Favorites",
            comment = null,
            owner = null,
            coverArtId = null,
            songCount = 3,
            duration = 0L,
            public = false,
            lastSyncTime = 1L
        )

        val playlists = navidromePlaylistsWithLibraryFallback(
            accountId = "acct",
            playlists = listOf(remotePlaylist),
            librarySongCount = 42,
            libraryName = "Library",
            nowMs = 123L
        )

        assertThat(playlists).containsExactly(remotePlaylist)
    }

    @Test
    fun `selected music folders defaults to all available folders when saved selection is empty`() {
        val folders = listOf(
            NavidromeMusicFolder(id = "flac", name = "FLAC"),
            NavidromeMusicFolder(id = "mp3", name = "MP3")
        )

        val selectedIds = selectedNavidromeMusicFolderIds(
            availableFolders = folders,
            savedFolderIds = emptySet()
        )

        assertThat(selectedIds).containsExactly("flac", "mp3")
    }

    @Test
    fun `selected music folders keeps valid saved subset`() {
        val folders = listOf(
            NavidromeMusicFolder(id = "flac", name = "FLAC"),
            NavidromeMusicFolder(id = "mp3", name = "MP3")
        )

        val selectedIds = selectedNavidromeMusicFolderIds(
            availableFolders = folders,
            savedFolderIds = setOf("flac")
        )

        assertThat(selectedIds).containsExactly("flac")
    }

    @Test
    fun `selected music folders falls back to all when saved ids are stale`() {
        val folders = listOf(
            NavidromeMusicFolder(id = "flac", name = "FLAC"),
            NavidromeMusicFolder(id = "mp3", name = "MP3")
        )

        val selectedIds = selectedNavidromeMusicFolderIds(
            availableFolders = folders,
            savedFolderIds = setOf("old")
        )

        assertThat(selectedIds).containsExactly("flac", "mp3")
    }

    @Test
    fun `selected music folders returns empty when server exposes no folders`() {
        val selectedIds = selectedNavidromeMusicFolderIds(
            availableFolders = emptyList(),
            savedFolderIds = setOf("flac")
        )

        assertThat(selectedIds).isEmpty()
    }

    @Test
    fun `choosing every music folder is saved as all of them`() {
        val folders = listOf(
            NavidromeMusicFolder(id = "flac", name = "FLAC"),
            NavidromeMusicFolder(id = "mp3", name = "MP3")
        )

        // "All" also covers folders added to the server later.
        assertThat(savedNavidromeFolderSelection(folders, setOf("flac", "mp3"))).isEmpty()
        assertThat(savedNavidromeFolderSelection(folders, setOf("mp3"))).containsExactly("mp3")
        // Without the server's list nobody knows whether this is all of them.
        assertThat(savedNavidromeFolderSelection(emptyList(), setOf("mp3"))).containsExactly("mp3")
    }

    @Test
    fun `search results carry the disc and track number`() {
        val song = NavidromeSong(
            id = "song-1",
            title = "Track",
            artist = "Artist",
            album = "Album",
            duration = 180_000L,
            trackNumber = 3,
            discNumber = 2
        ).toSong(accountId = "acct")

        assertThat(song.discNumber).isEqualTo(2)
        assertThat(song.trackNumber).isEqualTo(3)
    }

    @Test
    fun `search results report no disc when the server sent none`() {
        val song = NavidromeSong(
            id = "song-1",
            title = "Track",
            artist = "Artist",
            album = "Album",
            duration = 180_000L
        ).toSong(accountId = "acct")

        assertThat(song.discNumber).isNull()
    }
}
