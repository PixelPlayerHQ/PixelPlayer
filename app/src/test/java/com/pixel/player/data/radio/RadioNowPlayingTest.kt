package com.pixel.player.data.radio

import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.extractor.metadata.icy.IcyInfo
import androidx.media3.extractor.metadata.id3.PrivFrame
import androidx.media3.extractor.metadata.id3.TextInformationFrame
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.api.Test

class RadioNowPlayingTest {

    @ParameterizedTest(name = "\"{0}\" -> {1} / {2}")
    @CsvSource(
        "'Daft Punk - One More Time', One More Time, Daft Punk",
        "'  Miles Davis -  So What ', So What, Miles Davis",
        "'Artist - Title - Radio Edit', Title - Radio Edit, Artist",
        "'Sigur Rós – Hoppípolla', Hoppípolla, Sigur Rós",
        "'Just a title', Just a title, ",
        "'AC-DC', AC-DC, ",
        "' - Title only', Title only, ",
        "'Artist only - ', Artist only, ",
    )
    fun `stream titles split into artist and title`(raw: String, title: String, artist: String?) {
        assertThat(RadioNowPlaying.parseStreamTitle(raw)).isEqualTo(RadioTrack(title = title, artist = artist))
    }

    @Test
    fun `placeholders and the station's own name announce nothing`() {
        assertThat(RadioNowPlaying.parseStreamTitle(null)).isNull()
        assertThat(RadioNowPlaying.parseStreamTitle("   ")).isNull()
        assertThat(RadioNowPlaying.parseStreamTitle(" - ")).isNull()
        assertThat(RadioNowPlaying.parseStreamTitle("Jazz FM", stationName = "jazz fm ")).isNull()
    }

    @Test
    fun `icy and id3 metadata both give the track`() {
        val icy = Metadata(IcyInfo(ByteArray(0), "Nina Simone - Sinnerman", null))
        val id3 = Metadata(
            TextInformationFrame("TIT2", null, listOf("Teardrop")),
            TextInformationFrame("TPE1", null, listOf("Massive Attack")),
        )

        assertThat(RadioNowPlaying.announcementFrom(icy, "Station"))
            .isEqualTo(RadioAnnouncement(RadioTrack("Sinnerman", "Nina Simone")))
        assertThat(RadioNowPlaying.announcementFrom(id3, "Station"))
            .isEqualTo(RadioAnnouncement(RadioTrack("Teardrop", "Massive Attack")))
    }

    @Test
    fun `metadata without a title field says nothing about the song`() {
        // What HLS streams with packed AAC audio carry at the start of every segment.
        val segmentTimestamp = Metadata(PrivFrame("com.apple.streaming.transportStreamTimestamp", ByteArray(8)))
        val icyUrl = Metadata(IcyInfo(ByteArray(0), null, "https://station.example"))

        assertThat(RadioNowPlaying.announcementFrom(segmentTimestamp, "Station")).isNull()
        assertThat(RadioNowPlaying.announcementFrom(icyUrl, "Station")).isNull()
    }

    @Test
    fun `a blank title announces that no song is named`() {
        val icy = Metadata(IcyInfo(ByteArray(0), "", null))
        val id3 = Metadata(
            TextInformationFrame("TIT2", null, listOf("")),
            TextInformationFrame("TPE1", null, listOf("Massive Attack")),
        )

        assertThat(RadioNowPlaying.announcementFrom(icy, "Station")).isEqualTo(RadioAnnouncement(null))
        assertThat(RadioNowPlaying.announcementFrom(id3, "Station")).isEqualTo(RadioAnnouncement(null))
    }

    @Test
    fun `the station item shows the announced track and keeps the station as album`() {
        val station = MediaItem.Builder()
            .setMediaId(RadioStationMedia.mediaId("uuid"))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Jazz FM")
                    .setArtist("United Kingdom · jazz")
                    .setAlbumTitle("Jazz FM")
                    .build()
            )
            .build()

        val updated = RadioNowPlaying.itemWithTrack(station, RadioTrack("So What", "Miles Davis"))!!

        assertThat(updated.mediaId).isEqualTo(station.mediaId)
        assertThat(updated.mediaMetadata.title.toString()).isEqualTo("So What")
        assertThat(updated.mediaMetadata.artist.toString()).isEqualTo("Miles Davis")
        assertThat(updated.mediaMetadata.albumTitle.toString()).isEqualTo("Jazz FM")
        assertThat(RadioNowPlaying.itemWithTrack(updated, RadioTrack("So What", "Miles Davis"))).isNull()
        assertThat(RadioNowPlaying.itemWithTrack(updated, RadioTrack("Interlude", null))!!.mediaMetadata.artist.toString())
            .isEqualTo("Jazz FM")
    }
}
