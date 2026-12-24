package com.pixel.player.data.worker

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.LocalAlbumGroupingSource
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.preferences.LocalAlbumGroupingSettings
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class LocalScanIndexerTest {

    private val storedSongs = LinkedHashMap<Long, SongEntity>()
    private val storedAlbums = LinkedHashMap<Long, AlbumEntity>()
    private val storedArtistIds = mutableSetOf<Long>()

    private val musicDao = mockk<MusicDao> {
        coEvery { getLocalAlbumsForSync() } answers { storedAlbums.values.toList() }
        coEvery { getAllArtistIds() } answers { storedArtistIds.toList() }
        coEvery { getLocalSongsByAlbumIdsForSync(any()) } answers {
            val albumIds = firstArg<List<Long>>()
            storedSongs.values.filter { it.albumId in albumIds }
        }
        coEvery { getLocalAlbumGroupingSources(any()) } answers {
            val albumIds = firstArg<List<Long>>()
            storedSongs.values.filter { it.albumId in albumIds }.map {
                LocalAlbumGroupingSource(it.albumId, it.albumName, it.albumArtist, it.parentDirectoryPath)
            }.distinct()
        }
    }

    @Test
    fun `artist tags that differ only in letter case give one artist`() = runTest {
        val result = indexer().index(
            listOf(
                scanned(1L, artist = "The Weeknd"),
                scanned(2L, artist = "THE WEEKND"),
                scanned(3L, artist = "Someone", albumArtist = "the weeknd")
            )
        )

        val weeknd = ArtistIds.forName("The Weeknd")
        assertThat(result.artists.map { it.name }).containsExactly("The Weeknd", "Someone")
        assertThat(result.songs.map { it.artistId })
            .containsExactly(weeknd, weeknd, ArtistIds.forName("Someone")).inOrder()
        assertThat(result.songs.last().albumArtistId).isEqualTo(weeknd)
        assertThat(result.crossRefs.filter { it.artistId == weeknd }.map { it.songId }).containsExactly(1L, 2L)
    }

    @Test
    fun `the batches of one scan build the same album`() = runTest {
        val first = indexer()
        store(first.index(listOf(scanned(1L, albumId = 21L, year = 2001), scanned(2L, albumId = 21L, year = 2002))))
        // MediaStore can list a track of the album under an id of its own.
        store(first.index(listOf(scanned(3L, albumId = 22L, year = 2003))))

        assertThat(storedAlbums.keys).containsExactly(21L)
        assertThat(storedAlbums.getValue(21L).songCount).isEqualTo(3)
        assertThat(storedAlbums.getValue(21L).year).isEqualTo(2001)

        val rescan = indexer()
        store(rescan.index(listOf(scanned(1L, albumId = 21L, year = 2001, previousAlbumId = 21L))))
        store(rescan.index(listOf(scanned(3L, albumId = 22L, year = 2003, previousAlbumId = 21L))))

        assertThat(storedAlbums.keys).containsExactly(21L)
        assertThat(storedAlbums.getValue(21L).songCount).isEqualTo(3)
        assertThat(storedAlbums.getValue(21L).year).isEqualTo(2001)
    }

    @Test
    fun `a full rescan keeps the stored album id of tracks without an album artist`() = runTest {
        store(indexer().index(listOf(scanned(1L, albumId = 21L), scanned(2L, albumId = 21L))))

        // MediaStore was reset and hands out other ids.
        val result = indexer().index(
            listOf(
                scanned(1L, albumId = 31L, previousAlbumId = 21L),
                scanned(2L, albumId = 31L, previousAlbumId = 21L)
            )
        )

        assertThat(result.albums.map { it.id }).containsExactly(21L)
    }

    @Test
    fun `a rebuild ignores what is stored`() = runTest {
        store(indexer().index(listOf(scanned(1L, albumId = 21L), scanned(2L, albumId = 21L))))

        val result = indexer(rebuild = true).index(listOf(scanned(1L, albumId = 31L)))

        assertThat(result.albums.single().id).isEqualTo(31L)
        assertThat(result.albums.single().songCount).isEqualTo(1)
    }

    private suspend fun indexer(rebuild: Boolean = false) = LocalScanIndexer.create(
        musicDao = musicDao,
        artistDelimiters = listOf(";"),
        wordDelimiters = emptyList(),
        extractFromTitle = false,
        groupByAlbumArtist = false,
        albumGrouping = LocalAlbumGroupingSettings(),
        rebuild = rebuild
    )

    private fun store(indexed: IndexedSongs) {
        indexed.songs.associateByTo(storedSongs) { it.id }
        indexed.albums.associateByTo(storedAlbums) { it.id }
        indexed.artists.mapTo(storedArtistIds) { it.id }
    }

    private fun scanned(
        id: Long,
        artist: String = "Artist",
        albumArtist: String? = null,
        albumId: Long = 21L,
        year: Int = 2000,
        previousAlbumId: Long? = null
    ) = ScannedSong(
        entity = SongEntity(
            id = id,
            title = "Track $id",
            artistName = artist,
            artistId = 0L,
            albumArtist = albumArtist,
            albumName = "Album",
            albumId = albumId,
            contentUriString = "content://media/external/audio/media/$id",
            albumArtUriString = null,
            duration = 180_000L,
            genre = null,
            filePath = "/music/album/$id.mp3",
            parentDirectoryPath = "/music/album",
            year = year
        ),
        artistValues = listOf(artist),
        readEmbeddedTags = false,
        mediaStoreAlbum = "Album",
        previousAlbumId = previousAlbumId
    )
}
