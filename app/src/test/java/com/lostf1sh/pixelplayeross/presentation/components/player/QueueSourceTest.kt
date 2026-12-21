package com.lostf1sh.pixelplayeross.presentation.components.player

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.model.ArtistRef
import com.lostf1sh.pixelplayeross.data.model.Song
import org.junit.jupiter.api.Test

class QueueSourceTest {

    private fun song(
        id: String,
        albumId: Long = 10L,
        album: String = "Blue",
        artistId: Long = 7L,
        artist: String = "Joni Mitchell",
        artists: List<ArtistRef> = emptyList(),
        genre: String? = null
    ) = Song(
        id = id,
        title = "Song $id",
        artist = artist,
        artistId = artistId,
        artists = artists,
        album = album,
        albumId = albumId,
        path = "/music/$id.flac",
        contentUriString = "content://media/$id",
        albumArtUriString = null,
        duration = 1_000L,
        genre = genre,
        mimeType = null,
        bitrate = null,
        sampleRate = null
    )

    @Test
    fun `a playlist queue links to its playlist under the playlist name`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, album = "Court and Spark"))

        val source = resolveQueueSource("Road trip", "pl-42", queue, queue.first())

        assertThat(source).isEqualTo(
            QueueSource("Road trip", QueueSourceTarget.Playlist("pl-42"))
        )
    }

    @Test
    fun `an unnamed queue of one album is recognised as that album`() {
        val queue = listOf(song("1"), song("2"), song("3"))

        val source = resolveQueueSource("Current Context", null, queue, queue[1])

        assertThat(source).isEqualTo(QueueSource("Blue", QueueSourceTarget.Album(10L, "2")))
    }

    @Test
    fun `an unnamed single song queue claims no source`() {
        val queue = listOf(song("1"))

        val source = resolveQueueSource("None", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource(null, QueueSourceTarget.None))
    }

    @Test
    fun `an unnamed queue spanning albums of one artist links to the artist`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, album = "Hejira"))

        val source = resolveQueueSource("Current Context", null, queue, queue.first())

        assertThat(source).isEqualTo(
            QueueSource("Joni Mitchell", QueueSourceTarget.Artist(7L))
        )
    }

    @Test
    fun `a queue named after a credited artist links to that artist when every song has them`() {
        val guest = ArtistRef(id = 9L, name = "Herbie Hancock")
        val queue = listOf(
            song("1", artists = listOf(guest)),
            song("2", artistId = 9L, artist = "Herbie Hancock", albumId = 12L, album = "River")
        )

        val source = resolveQueueSource("herbie hancock", null, queue, queue.first())

        assertThat(source.target).isEqualTo(QueueSourceTarget.Artist(9L))
        assertThat(source.label).isEqualTo("herbie hancock")
    }

    @Test
    fun `a queue named after the current song's genre links to the genre`() {
        val queue = listOf(
            song("1", genre = "Folk; Jazz"),
            song("2", albumId = 11L, artistId = 8L, artist = "Other", genre = "Jazz")
        )

        val source = resolveQueueSource("Jazz", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Jazz", QueueSourceTarget.Genre("Jazz")))
    }

    @Test
    fun `a named mixed queue keeps its name without a link`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, artistId = 8L, artist = "Other"))

        val source = resolveQueueSource("Daily Mix", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Daily Mix", QueueSourceTarget.None))
    }
}
