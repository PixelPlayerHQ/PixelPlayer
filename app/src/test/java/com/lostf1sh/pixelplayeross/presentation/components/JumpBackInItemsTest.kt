package com.lostf1sh.pixelplayeross.presentation.components

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.Song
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
        val recent = listOf(song("a", 0), song("b", 5, album = " "), song("c", 7))

        assertThat(jumpBackInAlbums(recent, maxAlbums = 10).map { it.albumId }).containsExactly(7L)
    }

    @Test
    fun lastPlaylistLeadsAndCountsTowardTheLimit() {
        val recent = (1L..5L).map { song("s$it", it) }
        val playlist = Playlist(id = "p1", name = "Road trip", songIds = listOf("s1"))

        val items = buildJumpBackInItems(recent, playlist, lastPlaylistArtwork = "art://1", maxItems = 3)

        assertThat(items.map { it.key }).containsExactly("playlist_p1", "album_1", "album_2").inOrder()
        assertThat(items.first().artworkModel).isEqualTo("art://1")
    }

    @Test
    fun emptyPlaylistIsLeftOut() {
        val recent = listOf(song("a", 1), song("b", 2))
        val playlist = Playlist(id = "p1", name = "Empty", songIds = emptyList())

        val items = buildJumpBackInItems(recent, playlist, lastPlaylistArtwork = null)

        assertThat(items.map { it.key }).containsExactly("album_1", "album_2").inOrder()
    }
}
