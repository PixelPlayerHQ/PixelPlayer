package com.lostf1sh.pixelplayeross.data.radio

import androidx.media3.common.MimeTypes
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.utils.MediaItemBuilder
import org.junit.jupiter.api.Test

class RadioStationMediaTest {

    private val station = RadioStation(
        uuid = "960e57c5",
        name = "Groove Salad",
        streamUrl = "https://ice1.somafm.com/groovesalad-128-mp3",
        favicon = "https://somafm.com/logo.png",
        tags = listOf("ambient", "chillout", "downtempo"),
        country = "United States",
        codec = "MP3",
        bitrateKbps = 128,
    )

    @Test
    fun `a station plays as a live song outside the library`() {
        val song = RadioStationMedia.toSong(station)

        assertThat(song.id).isEqualTo("radio:960e57c5")
        assertThat(song.title).isEqualTo("Groove Salad")
        assertThat(song.album).isEqualTo("Groove Salad")
        assertThat(song.artist).isEqualTo("United States · ambient, chillout")
        assertThat(song.contentUriString).isEqualTo(station.streamUrl)
        assertThat(song.albumArtUriString).isEqualTo(station.favicon)
        assertThat(song.duration).isEqualTo(0L)
        assertThat(song.path).isEmpty()
        assertThat(song.bitrate).isEqualTo(128_000)
        assertThat(song.genre).isEqualTo("ambient")
        // No numeric library id: favorites, playlists and scrobbling cannot resolve it.
        assertThat(song.id.toLongOrNull()).isNull()
        assertThat(song.navidromeId).isNull()
        assertThat(song.jellyfinId).isNull()
    }

    @Test
    fun `hls stations carry their mime type to the player, other streams are sniffed`() {
        val hls = RadioStationMedia.toSong(station.copy(isHls = true, streamUrl = "https://x.example/live"))
        val mp3 = RadioStationMedia.toSong(station)

        assertThat(hls.mimeType).isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(MediaItemBuilder.playbackMimeType(hls)).isEqualTo(MimeTypes.APPLICATION_M3U8)
        assertThat(mp3.mimeType).isNull()
        assertThat(MediaItemBuilder.playbackMimeType(mp3)).isNull()
    }

    @Test
    fun `station ids are recognised and excluded from listening stats`() {
        val id = RadioStationMedia.mediaId("uuid-1")

        assertThat(RadioStationMedia.isStation(id)).isTrue()
        assertThat(RadioStationMedia.stationUuid(id)).isEqualTo("uuid-1")
        assertThat(RadioStationMedia.countsTowardListeningStats(id)).isFalse()
        assertThat(RadioStationMedia.countsTowardListeningStats("42")).isTrue()
        assertThat(RadioStationMedia.isStation("42")).isFalse()
        assertThat(RadioStationMedia.stationUuid("radio:")).isNull()
        assertThat(RadioStationMedia.isStation(null)).isFalse()
    }

    @Test
    fun `a station without country or genres is described by its name`() {
        val bare = RadioStation(uuid = "u", name = "Pirate", streamUrl = "http://p")

        assertThat(RadioStationMedia.describe(bare)).isEqualTo("Pirate")
    }
}
