package com.pixel.player.data.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.model.Song
import java.util.concurrent.TimeUnit
import org.junit.jupiter.api.Test

class YouTubeStationsTest {
    private val now = 1_800_000_000_000L

    private fun song(id: String, artist: String) =
        Song.emptySong().copy(id = id, title = "Song $id", artist = artist, artistId = artist.hashCode().toLong())

    private fun plays(vararg plays: Triple<String, Int, Long>) = plays.associate { (id, count, daysAgo) ->
        id to SongEngagementEntity(id, count, 0L, now - TimeUnit.DAYS.toMillis(daysAgo))
    }

    private fun stations(songs: List<Song>, plays: Map<String, SongEngagementEntity>, limit: Int = 10) =
        YouTubeStations.stationsFrom(songs, plays, now, limit)

    @Test
    fun `an artist counts with all songs, and the most played one starts the station`() {
        val songs = listOf(song("1", "Sezen Aksu"), song("2", "Sezen Aksu"), song("3", "Tarkan"))

        val stations = stations(songs, plays(Triple("1", 2, 0), Triple("2", 3, 0), Triple("3", 4, 0)))

        assertThat(stations.map { it.artistName }).containsExactly("Sezen Aksu", "Tarkan").inOrder()
        assertThat(stations.first().seed.id).isEqualTo("2")
    }

    @Test
    fun `what was played lately counts more than an old favourite`() {
        val songs = listOf(song("1", "Old"), song("2", "New"))

        val stations = stations(songs, plays(Triple("1", 20, 365), Triple("2", 3, 1)))

        assertThat(stations.map { it.artistName }).containsExactly("New", "Old").inOrder()
    }

    @Test
    fun `one play or an unknown artist makes no station`() {
        val songs = listOf(song("1", "Once"), song("2", "<unknown>"), song("3", "Various Artists"))

        assertThat(stations(songs, plays(Triple("1", 1, 0), Triple("2", 9, 0), Triple("3", 9, 0)))).isEmpty()
    }

    @Test
    fun `spellings of one artist share a station`() {
        val songs = listOf(song("1", "MABEL MATIZ"), song("2", "Mabel Matiz"))

        assertThat(stations(songs, plays(Triple("1", 1, 0), Triple("2", 1, 0)))).hasSize(1)
    }
}
