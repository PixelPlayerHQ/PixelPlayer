package com.pixel.player.utils

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.toAlbum
import org.junit.Test

class LocalArtworkUriTest {

    @Test
    fun resolveSongArtworkUri_convertsLegacyLocalCacheUriToStableUri() {
        val resolved = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = "content://com.pixel.player.provider/cache/song_art_42.jpg",
            songId = 42L,
            contentUriString = "content://media/external/audio/media/42"
        )

        assertThat(resolved).isEqualTo(LocalArtworkUri.buildSongUri(42L))
    }

    @Test
    fun resolveSongArtworkUri_convertsSharedArtworkUriToStableUri() {
        val resolved = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = "content://com.pixel.player.artwork/song/42?t=1234",
            songId = 42L,
            contentUriString = "content://media/external/audio/media/42"
        )

        assertThat(resolved).isEqualTo(LocalArtworkUri.buildSongUri(42L))
    }

    @Test
    fun resolveSongArtworkUri_keepsRemoteArtworkUriUntouched() {
        val resolved = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = "https://example.com/cover.jpg",
            songId = 42L,
            contentUriString = "content://media/external/audio/media/42"
        )

        assertThat(resolved).isEqualTo("https://example.com/cover.jpg")
    }

    @Test
    fun resolveSongArtworkUri_keepsCloudSourceArtworkUntouched() {
        val resolved = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = "navidrome_cover://cover-123",
            songId = 42L,
            contentUriString = "navidrome://song-123"
        )

        assertThat(resolved).isEqualTo("navidrome_cover://cover-123")
    }

    @Test
    fun isLikelyLocalMedia_isFalseForStreamedSongs() {
        assertThat(LocalArtworkUri.isLikelyLocalMedia("content://media/external/audio/media/42")).isTrue()
        assertThat(LocalArtworkUri.isLikelyLocalMedia("jellyfin://item")).isFalse()
        assertThat(LocalArtworkUri.isLikelyLocalMedia("youtube://dQw4w9WgXcQ")).isFalse()
    }

    @Test
    fun resolveSongArtworkUri_keepsTheFileVersionOfTheCover() {
        val stored = "pixelplayer_local_art://song/42?t=lp8k-1x-7f"

        val resolved = LocalArtworkUri.resolveSongArtworkUri(
            storedUri = stored,
            songId = 42L,
            contentUriString = "content://media/external/audio/media/42"
        )

        assertThat(resolved).isEqualTo(stored)
        assertThat(LocalArtworkUri.parseSongId(stored)).isEqualTo(42L)
        assertThat(LocalArtworkUri.extractCacheBustToken(stored)).isEqualTo("lp8k-1x-7f")
    }

    @Test
    fun parseSongId_readsStableSongUri() {
        val songId = LocalArtworkUri.parseSongId(LocalArtworkUri.buildSongUri(99L))

        assertThat(songId).isEqualTo(99L)
    }

    @Test
    fun parseSongIdFromVolatileArtworkUri_readsLegacyCacheFileName() {
        val songId = LocalArtworkUri.parseSongIdFromVolatileArtworkUri(
            "content://com.pixel.player.provider/cache/song_art_77_v2.jpg"
        )

        assertThat(songId).isEqualTo(77L)
    }

    @Test
    fun extractCacheBustToken_readsTimestampQuery() {
        val cacheBustToken = LocalArtworkUri.extractCacheBustToken(
            "pixelplayer_local_art://song/99?t=456"
        )

        assertThat(cacheBustToken).isEqualTo("456")
    }

    @Test
    fun toAlbum_convertsLegacyCacheUriToStableUri() {
        val entity = AlbumEntity(
            id = 1L,
            title = "Test Album",
            artistName = "Test Artist",
            artistId = 10L,
            albumArtUriString = "content://com.pixel.player.provider/cache/song_art_42.jpg",
            songCount = 12,
            dateAdded = 1000L,
            year = 2024
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isEqualTo(LocalArtworkUri.buildSongUri(42L))
    }

    @Test
    fun toAlbum_convertsSharedArtworkUriToStableUri() {
        val entity = AlbumEntity(
            id = 2L,
            title = "Shared Album",
            artistName = "Artist",
            artistId = 20L,
            albumArtUriString = "content://com.pixel.player.artwork/song/99?t=1234",
            songCount = 8,
            dateAdded = 2000L,
            year = 2023
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isEqualTo(LocalArtworkUri.buildSongUri(99L))
    }

    @Test
    fun toAlbum_keepsStableLocalArtworkUriUntouched() {
        val entity = AlbumEntity(
            id = 3L,
            title = "Stable",
            artistName = "Artist",
            artistId = 30L,
            albumArtUriString = LocalArtworkUri.buildSongUri(55L),
            songCount = 5,
            dateAdded = 3000L,
            year = 2022
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isEqualTo(LocalArtworkUri.buildSongUri(55L))
    }

    @Test
    fun toAlbum_keepsRemoteArtworkUriUntouched() {
        val entity = AlbumEntity(
            id = 4L,
            title = "Remote",
            artistName = "Artist",
            artistId = 40L,
            albumArtUriString = "https://example.com/cover.jpg",
            songCount = 3,
            dateAdded = 4000L,
            year = 2021
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isEqualTo("https://example.com/cover.jpg")
    }

    @Test
    fun toAlbum_returnsNullForNullArtworkUri() {
        val entity = AlbumEntity(
            id = 5L,
            title = "No Art",
            artistName = "Artist",
            artistId = 50L,
            albumArtUriString = null,
            songCount = 1,
            dateAdded = 5000L,
            year = 2020
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isNull()
    }

    @Test
    fun toAlbum_returnsNullForBlankArtworkUri() {
        val entity = AlbumEntity(
            id = 6L,
            title = "Blank Art",
            artistName = "Artist",
            artistId = 60L,
            albumArtUriString = "",
            songCount = 2,
            dateAdded = 6000L,
            year = 2019
        )

        val album = entity.toAlbum()

        assertThat(album.albumArtUriString).isNull()
    }
}
