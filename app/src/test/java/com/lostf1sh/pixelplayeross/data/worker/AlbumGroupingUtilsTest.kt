package com.lostf1sh.pixelplayeross.data.worker

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.LocalAlbumGroupingSource
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import org.junit.jupiter.api.Test

class AlbumGroupingUtilsTest {

    @Test
    fun `title grouping reuses the existing local album id across differing album artists`() {
        val firstTrack = testSong("Artist", "Artist", albumId = 21L)
        val guestTrack = testSong("Artist", "Artist & Guest", albumId = 22L, albumName = " HURRY UP TOMORROW ")
        val existingAlbum = AlbumEntity(21L, firstTrack.albumName, "Artist", 1L, null, 1, 0L, 0)

        val titleIndex = LocalAlbumIndex(listOf(existingAlbum), groupByTitle = true)
        assertThat(titleIndex.idFor(guestTrack)).isEqualTo(21L)
        assertThat(titleIndex.idFor(firstTrack)).isEqualTo(21L)

        val defaultIndex = LocalAlbumIndex(listOf(existingAlbum), groupByTitle = false)
        assertThat(defaultIndex.idFor(guestTrack)).isEqualTo(22L)
        assertThat(defaultIndex.idFor(firstTrack)).isEqualTo(21L)
    }

    @Test
    fun `different titles stay separate even when MediaStore reuses an album id`() {
        val first = testSong("Artist", "Artist", albumId = 21L)
        val second = first.copy(albumName = "Dawn FM")
        val albumIndex = LocalAlbumIndex(emptyList(), groupByTitle = true)

        assertThat(albumIndex.idFor(first)).isEqualTo(21L)
        assertThat(albumIndex.idFor(second)).isNotEqualTo(21L)
        assertThat(albumIndex.idFor(second.copy(albumArtist = "Different Artist")))
            .isEqualTo(albumIndex.idFor(second))
    }

    @Test
    fun `title grouping does not merge unknown albums or group remote tracks by title`() {
        val first = testSong("Artist A", "Artist A", albumId = 21L)
        val second = testSong("Artist B", "Artist B", albumId = 22L)

        assertThat(buildAlbumGroupingKey(first.copy(albumName = "Unknown Album"), groupByTitle = true))
            .isNotEqualTo(buildAlbumGroupingKey(second.copy(albumName = "Unknown Album"), groupByTitle = true))
        assertThat(buildAlbumGroupingKey(first.copy(contentUriString = "navidrome://123"), groupByTitle = true))
            .isNotEqualTo(buildAlbumGroupingKey(second, groupByTitle = true))
    }

    @Test
    fun `title grouping reuses a stored directory group without merging other unknown albums`() {
        val track = testSong("Artist", null, parentDirectoryPath = "/music/first", albumName = "Unknown Album")
        val album = AlbumEntity(77L, track.albumName, "Artist", 1L, null, 2, 0L, 0)
        val index = LocalAlbumIndex(
            existingAlbums = listOf(album),
            groupByTitle = true,
            existingSources = listOf(LocalAlbumGroupingSource(album.id, track.albumName, null, "/music/first")),
        )

        assertThat(index.idFor(track)).isEqualTo(album.id)
        assertThat(index.idFor(track.copy(albumId = album.id, parentDirectoryPath = "/music/second")))
            .isNotEqualTo(album.id)
    }

    @Test
    fun `a new track joins the album its stored tracks are grouped under`() {
        val soundtrack = AlbumEntity(21L, "Soundtrack", "Various Artists", 0L, null, 2, 0L, 0)
        val mixtape = AlbumEntity(31L, "Mixtape", "Various Artists", 0L, null, 2, 0L, 0)
        val index = LocalAlbumIndex(
            existingAlbums = listOf(soundtrack, mixtape),
            groupByTitle = false,
            existingSources = listOf(
                LocalAlbumGroupingSource(soundtrack.id, soundtrack.title, "Composer", "/music/ost/cd1"),
                LocalAlbumGroupingSource(mixtape.id, mixtape.title, null, "/music/mixtape")
            ),
        )
        // MediaStore gives both tracks an album id of their own.
        val secondDisc = testSong(
            "Artist A", "Composer", parentDirectoryPath = "/music/ost/cd2", albumName = "Soundtrack", albumId = 22L
        )
        val untagged = testSong(
            "Artist B", null, parentDirectoryPath = "/music/mixtape", albumName = "Mixtape", albumId = 32L
        )

        assertThat(index.idFor(secondDisc)).isEqualTo(21L)
        assertThat(index.idFor(untagged)).isEqualTo(31L)
        assertThat(index.idFor(untagged.copy(parentDirectoryPath = "/music/other"))).isEqualTo(32L)
    }

    @Test
    fun `a track renamed to another album leaves its old album when it is rescanned`() {
        val oldAlbum = AlbumEntity(21L, "Old Album", "Artist", 1L, null, 2, 0L, 0)
        val index = LocalAlbumIndex(
            existingAlbums = listOf(oldAlbum),
            groupByTitle = false,
            existingSources = listOf(
                LocalAlbumGroupingSource(oldAlbum.id, "Old Album", "Artist", "/music/default"),
                // Renamed in the tag editor, which leaves the album id as it was.
                LocalAlbumGroupingSource(oldAlbum.id, "New Album", "Artist", "/music/default")
            ),
        )

        assertThat(index.idFor(testSong("Artist", "Artist", albumName = "New Album", albumId = 40L))).isEqualTo(40L)
        assertThat(index.idFor(testSong("Artist", "Artist", albumName = "Old Album", albumId = 41L))).isEqualTo(21L)
    }

    @Test
    fun `resolveAlbumArtist prefers embedded album artist`() {
        val resolved = resolveAlbumArtist(
            rawAlbumArtist = null,
            metadataAlbumArtist = "The Weeknd"
        )

        assertThat(resolved).isEqualTo("The Weeknd")
    }

    @Test
    fun `buildAlbumGroupingKey ignores per-track artist when title and art match`() {
        val soloTrack = testSong(
            artistName = "The Weeknd",
            albumArtist = null,
            albumArtUriString = "content://art/hurry-up",
            parentDirectoryPath = "/music/The Weeknd & Justice - Hurry Up Tomorrow"
        )
        val collabTrack = testSong(
            artistName = "The Weeknd, Justice",
            albumArtist = null,
            albumArtUriString = "content://art/hurry-up",
            parentDirectoryPath = "/music/The Weeknd & Justice - Hurry Up Tomorrow"
        )

        assertThat(buildAlbumGroupingKey(soloTrack)).isEqualTo(buildAlbumGroupingKey(collabTrack))
    }

    @Test
    fun `buildAlbumGroupingKey keeps same-titled albums apart when directories differ`() {
        val firstAlbum = testSong(
            artistName = "Artist A",
            albumArtist = null,
            albumArtUriString = null,
            parentDirectoryPath = "/music/Artist A/Greatest Hits"
        )
        val secondAlbum = testSong(
            artistName = "Artist B",
            albumArtist = null,
            albumArtUriString = null,
            parentDirectoryPath = "/music/Artist B/Greatest Hits"
        )

        assertThat(buildAlbumGroupingKey(firstAlbum)).isNotEqualTo(buildAlbumGroupingKey(secondAlbum))
    }

    @Test
    fun `buildAlbumGroupingKey ignores reused artwork for local same-titled albums`() {
        val firstAlbum = testSong(
            artistName = "Artist A",
            albumArtist = null,
            albumArtUriString = "pixelplayer_local_art://song/10",
            parentDirectoryPath = "/music/Artist A/Feels",
            albumName = "Unknown Album",
            albumId = 10L
        )
        val secondAlbum = testSong(
            artistName = "Artist B",
            albumArtist = null,
            albumArtUriString = "pixelplayer_local_art://song/10",
            parentDirectoryPath = "/music/Artist B/Feels",
            albumName = "Unknown Album",
            albumId = 11L
        )

        assertThat(buildAlbumGroupingKey(firstAlbum)).isNotEqualTo(buildAlbumGroupingKey(secondAlbum))
    }

    @Test
    fun `buildAlbumGroupingKeys keeps media fallback even when artwork exists`() {
        val album = AlbumEntity(
            id = 77L,
            title = "Unknown Album",
            artistName = "",
            artistId = 0L,
            albumArtUriString = "pixelplayer_local_art://song/10",
            songCount = 1,
            dateAdded = 0L,
            year = 0
        )

        val keys = buildAlbumGroupingKeys(album)

        assertThat(keys).contains(
            AlbumGroupingKey(
                normalizedTitle = "unknown album",
                identity = "media:77"
            )
        )
    }

    @Test
    fun `chooseAlbumDisplayArtist prefers dominant track artist when grouping is off`() {
        val songs = listOf(
            testSong(artistName = "The Weeknd", albumArtist = "The Weeknd & Justice"),
            testSong(artistName = "The Weeknd", albumArtist = "The Weeknd & Justice"),
            testSong(artistName = "The Weeknd, Justice", albumArtist = "The Weeknd & Justice")
        )

        val displayArtist = chooseAlbumDisplayArtist(
            songs = songs,
            preferAlbumArtist = false
        )

        assertThat(displayArtist).isEqualTo("The Weeknd")
    }

    @Test
    fun `chooseAlbumDisplayArtist prefers album artist when grouping is on`() {
        val songs = listOf(
            testSong(artistName = "The Weeknd", albumArtist = "The Weeknd & Justice"),
            testSong(artistName = "The Weeknd, Justice", albumArtist = "The Weeknd & Justice")
        )

        val displayArtist = chooseAlbumDisplayArtist(
            songs = songs,
            preferAlbumArtist = true
        )

        assertThat(displayArtist).isEqualTo("The Weeknd & Justice")
    }

    @Test
    fun `incremental guest edit keeps the full album credit and track count`() {
        val stored = listOf(
            testSong("Main Artist", "Main Artist").copy(id = 1),
            testSong("Main Artist", "Main Artist").copy(id = 2),
            testSong("Main Artist", "Main Artist").copy(id = 3)
        )
        val updated = listOf(stored.last().copy(artistName = "Main Artist & Guest"))

        val release = mergeAlbumTracks(updated = updated, stored = stored)

        assertThat(release.map { it.id }).containsExactly(3L, 1L, 2L).inOrder()
        assertThat(release.first().artistName).isEqualTo("Main Artist & Guest")
        assertThat(chooseAlbumDisplayArtist(release, preferAlbumArtist = true)).isEqualTo("Main Artist")
        assertThat(chooseAlbumDisplayArtist(release, preferAlbumArtist = false)).isEqualTo("Main Artist")
    }

    @Test
    fun `a track added to an album comes after its stored tracks`() {
        val first = testSong("Main Artist", "Main Artist").copy(id = 1)
        val second = first.copy(id = 2)
        val added = first.copy(id = 3)

        // The first track gives the album its title, year, date added and cover.
        assertThat(mergeAlbumTracks(updated = listOf(added), stored = listOf(second, first)).map { it.id })
            .containsExactly(1L, 2L, 3L).inOrder()
    }

    @Test
    fun `collaboration single keeps all performers despite primary-only album tag`() {
        assertThat(chooseAlbumDisplayArtist(listOf(testSong("Artist A & Artist B", "Artist A")), true))
            .isEqualTo("Artist A & Artist B")
    }

    @Test
    fun `untagged compilation does not borrow a track artist`() {
        val songs = listOf(testSong("Artist A", null), testSong("Artist B", null), testSong("Artist C", null))

        assertThat(chooseAlbumDisplayArtist(songs, true)).isEqualTo("Various Artists")
        assertThat(
            resolveAlbumDisplayArtistId("Various Artists", songs, mapOf("Artist A" to 1L), listOf("&"))
        ).isEqualTo(0L)
    }

    @Test
    fun `unknown album artist tag is ignored`() {
        val songs = listOf(testSong("Artist A", "<unknown>"), testSong("Artist B", "<unknown>"))

        assertThat(chooseAlbumDisplayArtist(songs, true)).isEqualTo("Various Artists")
    }

    @Test
    fun `nfd and mojibake track artists are normalized before majority comparison`() {
        val nfdSongs = listOf(
            testSong("Beyonce\u0301", null),
            testSong("Beyonce\u0301", null),
            testSong("Beyonce\u0301 & Jay-Z", null)
        )
        assertThat(chooseAlbumDisplayArtist(nfdSongs, preferAlbumArtist = false)).isEqualTo("Beyoncé")

        val mojibakeSongs = listOf(
            testSong("Beyonc\u00C3\u00A9", null),
            testSong("Beyonc\u00C3\u00A9", null),
            testSong("Beyonc\u00C3\u00A9 & Guest", null)
        )
        assertThat(chooseAlbumDisplayArtist(mojibakeSongs, preferAlbumArtist = false)).isEqualTo("Beyoncé")
    }

    @Test
    fun `uniform unknown track artist does not override valid album artist`() {
        val unknownTagSongs = listOf(
            testSong("<unknown>", "Daft Punk"),
            testSong("<unknown>", "Daft Punk")
        )
        assertThat(chooseAlbumDisplayArtist(unknownTagSongs, preferAlbumArtist = true)).isEqualTo("Daft Punk")

        val unknownArtistSongs = listOf(
            testSong("Unknown Artist", "Daft Punk"),
            testSong("Unknown Artist", "Daft Punk")
        )
        assertThat(chooseAlbumDisplayArtist(unknownArtistSongs, preferAlbumArtist = true)).isEqualTo("Daft Punk")
    }

    private fun testSong(
        artistName: String,
        albumArtist: String?,
        albumArtUriString: String? = null,
        parentDirectoryPath: String = "/music/default",
        albumName: String = "Hurry Up Tomorrow",
        albumId: Long = 42L
    ): SongEntity {
        return SongEntity(
            id = albumId,
            title = "Track",
            artistName = artistName,
            artistId = 1L,
            albumArtist = albumArtist,
            albumName = albumName,
            albumId = albumId,
            contentUriString = "content://media/$albumId",
            albumArtUriString = albumArtUriString,
            duration = 180_000L,
            genre = null,
            filePath = "$parentDirectoryPath/track.flac",
            parentDirectoryPath = parentDirectoryPath
        )
    }
}
