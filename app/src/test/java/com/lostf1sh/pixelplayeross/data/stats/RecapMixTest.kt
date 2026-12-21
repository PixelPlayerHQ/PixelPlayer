package com.lostf1sh.pixelplayeross.data.stats

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository.SongPlaybackSummary
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test

class RecapMixTest {

    private val minute = TimeUnit.MINUTES.toMillis(1)

    private fun song(id: String, artist: String) = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = 1L,
        album = "Album $id",
        albumId = 1L,
        path = "/music/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 4 * minute,
        mimeType = "audio/mpeg",
        bitrate = 320_000,
        sampleRate = 44_100
    )

    private fun played(id: String, minutes: Long, plays: Int = 1) =
        SongPlaybackSummary(id, "Song $id", "ignored", null, minutes * minute, plays)

    private fun library(vararg songs: Song): Map<String, Song> = songs.associateBy { it.id }

    @Test
    fun `most listened song opens the mix and songs no longer on the device are left out`() {
        val mix = RecapMix.build(
            played = listOf(played("b", 10), played("gone", 99), played("a", 30)),
            library = library(song("a", "Aurora"), song("b", "Blue"))
        )

        assertThat(mix.map { it.id }).containsExactly("a", "b").inOrder()
    }

    @Test
    fun `ties on listening time go to the more played song`() {
        val mix = RecapMix.build(
            played = listOf(played("a", 10, plays = 2), played("b", 10, plays = 5)),
            library = library(song("a", "Aurora"), song("b", "Blue"))
        )

        assertThat(mix.first().id).isEqualTo("b")
    }

    @Test
    fun `the same artist does not play twice in a row while another one is left`() {
        val mix = RecapMix.build(
            played = listOf(played("a1", 50), played("a2", 40), played("a3", 30), played("b1", 20), played("b2", 10)),
            library = library(
                song("a1", "Aurora"),
                song("a2", "Aurora"),
                song("a3", "Aurora"),
                song("b1", "Blue"),
                song("b2", "Blue")
            )
        )

        assertThat(mix.map { it.id }).containsExactly("a1", "b1", "a2", "b2", "a3").inOrder()
    }

    @Test
    fun `artist names compare without case or surrounding spaces`() {
        val mix = RecapMix.build(
            played = listOf(played("a1", 30), played("a2", 20), played("b", 10)),
            library = library(song("a1", "Aurora"), song("a2", " aurora "), song("b", "Blue"))
        )

        assertThat(mix.map { it.id }).containsExactly("a1", "b", "a2").inOrder()
    }

    @Test
    fun `songs without an artist tag are never treated as one artist`() {
        val mix = RecapMix.build(
            played = listOf(played("x", 30), played("y", 20), played("b", 10)),
            library = library(song("x", ""), song("y", " "), song("b", "Blue"))
        )

        assertThat(mix.map { it.id }).containsExactly("x", "y", "b").inOrder()
    }

    @Test
    fun `one artist takes at most its share while others are left, then the mix fills up`() {
        val auroraSongs = (1..4).map { song("a$it", "Aurora") }
        val played = auroraSongs.mapIndexed { index, song -> played(song.id, 100L - index) } + played("b", 1)

        val capped = RecapMix.build(
            played = played,
            library = library(*(auroraSongs + song("b", "Blue")).toTypedArray()),
            maxSongs = 3,
            maxSongsPerArtist = 2
        )
        // Two Aurora songs, then Blue gets in ahead of the more played third Aurora song.
        assertThat(capped.map { it.id }).containsExactly("a1", "b", "a2").inOrder()

        val filled = RecapMix.build(
            played = played.dropLast(1),
            library = library(*auroraSongs.toTypedArray()),
            maxSongs = 3,
            maxSongsPerArtist = 2
        )
        // Nobody else to play: a short history still gets a full mix.
        assertThat(filled.map { it.id }).containsExactly("a1", "a2", "a3").inOrder()
    }

    @Test
    fun `mix length is capped and unplayed or repeated entries are ignored`() {
        val songs = (1..80).map { song("s$it", "Artist $it") }
        val played = songs.map { played(it.id, minutes = 200L - it.id.drop(1).toLong()) } +
            played("s1", 500) + SongPlaybackSummary("s2", "Song s2", "x", null, 0L, 3)

        val mix = RecapMix.build(played, library(*songs.toTypedArray()))

        assertThat(mix).hasSize(RecapMix.MAX_SONGS)
        assertThat(mix.map { it.id }).containsNoDuplicates()
        assertThat(RecapMix.build(emptyList(), library(*songs.toTypedArray()))).isEmpty()
    }
}
