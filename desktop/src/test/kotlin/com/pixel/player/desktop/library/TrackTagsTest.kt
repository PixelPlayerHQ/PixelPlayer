package com.pixel.player.desktop.library

import com.google.common.truth.Truth.assertThat
import java.nio.file.Path
import org.junit.jupiter.api.Test

class TrackTagsTest {
    private fun tags(path: String, vararg tags: Pair<String, String>) = readTrackTags(Path.of(path), mapOf(*tags))

    @Test
    fun `reads what FFmpeg makes of each format`() {
        val vorbis = tags(
            "/m/a.flac", "title" to "Song", "artist" to "Playboi Carti;Bryson Tiller", "album_artist" to "Playboi Carti",
            "track" to "03", "disc" to "02", "date" to "2018-05-11", "genre" to "Rap;Hip Hop", "replaygain_track_gain" to "-6.54 dB",
        )
        assertThat(vorbis.artist).isEqualTo("Playboi Carti, Bryson Tiller")
        assertThat(vorbis.artists).containsExactly("Playboi Carti", "Bryson Tiller").inOrder()
        assertThat(listOf(vorbis.trackNumber, vorbis.discNumber, vorbis.year)).containsExactly(3, 2, 2018).inOrder()
        assertThat(vorbis.genre).isEqualTo("Rap, Hip Hop")
        assertThat(vorbis.gainTrackDb).isEqualTo(-6.54f)

        val id3 = tags("/m/a.mp3", "title" to "Song", "albumartist" to "EsDeeKid", "track" to "3/12", "disc" to "1/2", "tyer" to "1999")
        assertThat(id3.albumArtist).isEqualTo("EsDeeKid")
        assertThat(listOf(id3.trackNumber, id3.discNumber, id3.year)).containsExactly(3, 1, 1999).inOrder()

        val opus = tags("/m/a.opus", "r128_track_gain" to "-1280")
        assertThat(opus.gainTrackDb).isEqualTo(0f)
    }

    @Test
    fun `missing tags come from the file and folder name`() {
        val numbered = tags("/m/Discovery/CD 2/1-03 Daft Punk - Digital Love.flac", "title" to " ")
        assertThat(listOf(numbered.title, numbered.artist, numbered.album)).containsExactly("Digital Love", "Daft Punk", "Discovery").inOrder()
        assertThat(listOf(numbered.discNumber, numbered.trackNumber)).containsExactly(1, 3).inOrder()

        assertThat(tags("/m/01. 24 Songs.flac").title).isEqualTo("24 Songs")
        assertThat(tags("/m/01. 24 Songs.flac").artist).isEqualTo(UNKNOWN_ARTIST)
        assertThat(tags("/m/24 Songs.flac").trackNumber).isEqualTo(0)
        assertThat(tags("/m/24 Songs.flac").title).isEqualTo("24 Songs")
        assertThat(tags("/m/07.flac").title).isEqualTo("07")
    }

    @Test
    fun `finds the year in every usual date`() {
        val dates = listOf(
            "2019", "2019-05-01", "2019-05-01T10:20:30Z", "20190501", "01.05.2019", "01052019", "5/1/2019",
            "May 1, 2019", "2019-00-00", "2019;2020", "(c) 2019",
        )
        assertThat(dates.map(::yearOf).distinct()).containsExactly(2019)
        assertThat(listOf("", "0000", "99", "unknown").mapNotNull(::yearOf)).isEmpty()
    }

    @Test
    fun `albums of one title stay apart and compilations together`() {
        fun id(path: String, vararg tags: Pair<String, String>) = tags(path, "album" to "Greatest Hits", *tags).albumId

        val queen = id("/m/all/1.flac", "album_artist" to "Queen")
        assertThat(id("/other/2.flac", "album_artist" to "QUEEN", "artist" to "Queen & David Bowie")).isEqualTo(queen)
        assertThat(id("/m/all/3.flac", "album_artist" to "ABBA")).isNotEqualTo(queen)

        val compilation = id("/m/Hits/CD1/1.flac", "artist" to "Queen")
        assertThat(id("/m/Hits/CD2/1.flac", "artist" to "ABBA")).isEqualTo(compilation)
        assertThat(id("/m/Other hits/1.flac", "artist" to "ABBA")).isNotEqualTo(compilation)
    }
}
