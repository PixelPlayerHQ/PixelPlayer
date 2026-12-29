package com.pixel.player.presentation.components

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeUnifiedIds
import com.pixel.player.data.preferences.HomePin
import org.junit.jupiter.api.Test

class JumpBackInItemsTest {

    private fun song(id: String, albumId: Long, album: String = "Album $albumId") = Song(
        id = id,
        title = "Song $id",
        artist = "Artist",
        artistId = 1L,
        album = album,
        albumId = albumId,
        path = "/music/$id.mp3",
        contentUriString = "content://media/$id",
        albumArtUriString = "art://$albumId",
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )

    @Test
    fun albumsKeepRecencyOrderAndAppearOnce() {
        val recent = listOf(song("a", 2), song("b", 1), song("c", 2), song("d", 3))

        val albums = jumpBackInAlbums(recent, maxAlbums = 10)

        assertThat(albums.map { it.albumId }).containsExactly(2L, 1L, 3L).inOrder()
    }

    @Test
    fun songsWithoutARealAlbumAreSkipped() {
        val recent = listOf(song("a", 0), song("b", 5, album = " "), song("c", 7), song("d", -1))

        assertThat(jumpBackInAlbums(recent, maxAlbums = 10).map { it.albumId }).containsExactly(7L)
    }

    @Test
    fun serverAlbumsWithNegativeIdsAreIncluded() {
        val recent = listOf(song("a", SERVER_ALBUM_ID), song("b", 7))

        assertThat(jumpBackInAlbums(recent, maxAlbums = 10).map { it.albumId })
            .containsExactly(SERVER_ALBUM_ID, 7L).inOrder()
    }

    @Test
    fun lastPlaylistLeadsAndCountsTowardTheLimit() {
        val recent = (1L..5L).map { song("s$it", it) }
        val playlist = Playlist(id = "p1", name = "Road trip", songIds = listOf("s1"))

        val items = buildJumpBackInItems(recent, playlist, lastPlaylistArtwork = "art://1", maxItems = 3)

        assertThat(items.map { it.pin })
            .containsExactly(HomePin.Playlist("p1"), HomePin.Album(1), HomePin.Album(2)).inOrder()
        assertThat(items.first().artworkModel).isEqualTo("art://1")
    }

    @Test
    fun emptyPlaylistIsLeftOut() {
        val recent = listOf(song("a", 1), song("b", 2))
        val playlist = Playlist(id = "p1", name = "Empty", songIds = emptyList())

        val items = buildJumpBackInItems(recent, playlist, lastPlaylistArtwork = null)

        assertThat(items.map { it.pin }).containsExactly(HomePin.Album(1), HomePin.Album(2)).inOrder()
    }

    private companion object {
        val SERVER_ALBUM_ID = NavidromeUnifiedIds.albumId("account", "al-1", "Album")
    }
}
