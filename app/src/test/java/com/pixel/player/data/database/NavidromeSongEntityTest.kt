package com.pixel.player.data.database

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.model.NavidromeReplayGain
import com.pixel.player.data.navidrome.model.NavidromeSong
import org.junit.jupiter.api.Test

class NavidromeSongEntityTest {

    private fun entity(trackNumber: Int = 1, discNumber: Int = 1) = NavidromeSongEntity(
        accountId = ACCOUNT,
        id = "__library___song-1",
        navidromeId = "song-1",
        playlistId = "__library__",
        title = "Track",
        artist = "Artist",
        artistId = "artist-1",
        album = "Album",
        albumId = "album-1",
        coverArtId = "cover-1",
        duration = 180_000L,
        trackNumber = trackNumber,
        discNumber = discNumber,
        year = 2024,
        genre = "Genre",
        bitRate = 320,
        mimeType = "audio/mpeg",
        suffix = "mp3",
        path = "Artist/Album/Track.mp3",
        dateAdded = 123L
    )

    @Test
    fun `toSong keeps server id separate from playlist scoped row id`() {
        val song = entity().toSong()

        assertThat(song.id).isEqualTo("navidrome___library___song-1")
        assertThat(song.navidromeId).isEqualTo("song-1")
        assertThat(song.contentUriString).isEqualTo("navidrome://$ACCOUNT/song-1")
        assertThat(song.albumArtUriString).isEqualTo("navidrome_cover://$ACCOUNT/cover-1")
    }

    @Test
    fun `toSong carries the disc and track number`() {
        val song = entity(trackNumber = 3, discNumber = 2).toSong()

        assertThat(song.discNumber).isEqualTo(2)
        assertThat(song.trackNumber).isEqualTo(3)
    }

    @Test
    fun `toSong reports no disc when the server sent none`() {
        assertThat(entity(discNumber = 0).toSong().discNumber).isNull()
    }

    private fun navidromeSong(created: Long) = NavidromeSong(
        id = "song-1",
        title = "Track",
        artist = "Artist",
        album = "Album",
        duration = 180_000L,
        created = created
    )

    @Test
    fun `toEntity uses server created time as date added`() {
        val entity = navidromeSong(created = 1_700_000_000_000L)
            .toEntity(accountId = ACCOUNT, playlistId = "__library__", nowMs = 1_800_000_000_000L)

        assertThat(entity.dateAdded).isEqualTo(1_700_000_000_000L)
    }

    @Test
    fun `toEntity falls back to sync time when server created time is missing`() {
        val entity = navidromeSong(created = 0L)
            .toEntity(accountId = ACCOUNT, playlistId = "__library__", nowMs = 1_800_000_000_000L)

        assertThat(entity.dateAdded).isEqualTo(1_800_000_000_000L)
    }

    @Test
    fun `toEntity keeps the server's gains, and its fallback only for a song without any`() {
        fun entity(gain: NavidromeReplayGain?) = navidromeSong(created = 1L).copy(replayGain = gain)
            .toEntity(accountId = ACCOUNT, playlistId = "__library__")
            .let { it.replayGainTrackDb to it.replayGainAlbumDb }

        assertThat(entity(NavidromeReplayGain(trackGain = -6f, albumGain = -5f, fallbackGain = -9f))).isEqualTo(-6f to -5f)
        assertThat(entity(NavidromeReplayGain(albumGain = -5f, fallbackGain = -9f))).isEqualTo(null to -5f)
        assertThat(entity(NavidromeReplayGain(fallbackGain = -9f))).isEqualTo(-9f to null)
        assertThat(entity(null)).isEqualTo(null to null)
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
