package com.pixel.player.presentation.components.player

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeUnifiedIds
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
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

    // Recorded sources

    @Test
    fun `a recorded source is used even when the songs suggest another one`() {
        // An artist page queue whose songs all happen to come from one album.
        val queue = listOf(song("1"), song("2"))

        val source = resolveQueueSource("Joni Mitchell", PlaybackQueueSource.Artist(7L), queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Joni Mitchell", PlaybackQueueSource.Artist(7L)))
    }

    @Test
    fun `a recorded playlist links back under the playlist name`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, album = "Court and Spark"))

        val source = resolveQueueSource("Road trip", PlaybackQueueSource.Playlist("pl-42"), queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Road trip", PlaybackQueueSource.Playlist("pl-42")))
    }

    @Test
    fun `an unnamed recorded album is named after the current song's album`() {
        val queue = listOf(song("1"))

        val source = resolveQueueSource("Current Context", PlaybackQueueSource.Album(10L), queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Blue", PlaybackQueueSource.Album(10L)))
    }

    @Test
    fun `an unnamed recorded artist is named from the current song's credits`() {
        val guest = ArtistRef(id = 9L, name = "Herbie Hancock")
        val queue = listOf(song("1", artists = listOf(guest)))

        val source = resolveQueueSource("None", PlaybackQueueSource.Artist(9L), queue, queue.first())

        assertThat(source.label).isEqualTo("Herbie Hancock")
    }

    @Test
    fun `an unnamed recorded folder is named after its last path segment`() {
        val queue = listOf(song("1"))

        val source = resolveQueueSource("", PlaybackQueueSource.Folder("/storage/Music/Jazz/"), queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Jazz", PlaybackQueueSource.Folder("/storage/Music/Jazz/")))
    }

    // Fallback for queues without a recorded source

    @Test
    fun `an unnamed queue of one album is recognised as that album`() {
        val queue = listOf(song("1"), song("2"), song("3"))

        val source = resolveQueueSource("Current Context", null, queue, queue[1])

        assertThat(source).isEqualTo(
            QueueSource("Blue", PlaybackQueueSource.Album(10L, songIdHint = "2"))
        )
    }

    @Test
    fun `an unnamed queue of one server album is recognised as that album`() {
        val albumId = NavidromeUnifiedIds.albumId("account", "al-1", "Blue")
        val queue = listOf(song("1", albumId = albumId), song("2", albumId = albumId))

        val source = resolveQueueSource("Current Context", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Blue", PlaybackQueueSource.Album(albumId, songIdHint = "1")))
    }

    @Test
    fun `an unnamed queue of one server artist links to the artist`() {
        val artistId = ArtistIds.forName("Joni Mitchell")
        val queue = listOf(
            song("1", albumId = -1L, album = "", artistId = artistId),
            song("2", albumId = -1L, album = "", artistId = artistId)
        )

        val source = resolveQueueSource("Current Context", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Joni Mitchell", PlaybackQueueSource.Artist(artistId)))
    }

    @Test
    fun `an unnamed single song queue claims no source`() {
        val queue = listOf(song("1"))

        val source = resolveQueueSource("None", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource(null, null))
    }

    @Test
    fun `an unnamed queue spanning albums of one artist links to the artist`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, album = "Hejira"))

        val source = resolveQueueSource("Current Context", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Joni Mitchell", PlaybackQueueSource.Artist(7L)))
    }

    @Test
    fun `a queue named after a credited artist links to that artist when every song has them`() {
        val guest = ArtistRef(id = 9L, name = "Herbie Hancock")
        val queue = listOf(
            song("1", artists = listOf(guest)),
            song("2", artistId = 9L, artist = "Herbie Hancock", albumId = 12L, album = "River")
        )

        val source = resolveQueueSource("herbie hancock", null, queue, queue.first())

        assertThat(source.target).isEqualTo(PlaybackQueueSource.Artist(9L))
        assertThat(source.label).isEqualTo("herbie hancock")
    }

    @Test
    fun `a queue named after the current song's genre links to the genre`() {
        val queue = listOf(
            song("1", genre = "Folk; Jazz"),
            song("2", albumId = 11L, artistId = 8L, artist = "Other", genre = "Jazz")
        )

        val source = resolveQueueSource("Jazz", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Jazz", PlaybackQueueSource.Genre("Jazz")))
    }

    @Test
    fun `a named mixed queue keeps its name without a link`() {
        val queue = listOf(song("1"), song("2", albumId = 11L, artistId = 8L, artist = "Other"))

        val source = resolveQueueSource("Daily Mix", null, queue, queue.first())

        assertThat(source).isEqualTo(QueueSource("Daily Mix", null))
    }
}
