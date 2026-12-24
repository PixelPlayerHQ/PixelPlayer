package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.di.DispatcherProvider
import io.mockk.coJustRun
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class GenreDetailViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(testDispatcher)

    private val dispatchers = object : DispatcherProvider {
        override val main: CoroutineDispatcher = testDispatcher
        override val io: CoroutineDispatcher = testDispatcher
        override val default: CoroutineDispatcher = testDispatcher
    }

    private val libraryGenres = listOf(
        Genre(id = "alternative", name = "Alternative", songCount = 5),
        Genre(id = "indie_rock", name = "Indie Rock", songCount = 2),
        Genre(id = "unknown", name = "Unknown", songCount = 1)
    )

    private val musicRepository = mockk<MusicRepository>(relaxed = true) {
        every { getGenres() } returns flowOf(libraryGenres)
        every { getMusicByGenre(any()) } returns flowOf(emptyList())
        every { getArtistsByIds(any()) } returns flowOf(emptyList())
    }

    private val artistImageRepository = mockk<ArtistImageRepository> {
        coJustRun { prefetchArtistImages(any()) }
    }

    private fun artistHeaderImages(viewModel: GenreDetailViewModel) = viewModel.uiState.value.let { state ->
        state.flattenedItems
            .filterIsInstance<GenreDetailListItem.ArtistHeader>()
            .associate { it.artistName to it.artistIds.firstNotNullOfOrNull(state.artistImages::get) }
    }

    /** Two artists; one has two albums whose track order is not alphabetical. */
    private val shuffledSongs = listOf(
        Song.emptySong().copy(id = "a2", title = "Apple", artist = "Mira", album = "Fruit", albumId = 1L, trackNumber = 2),
        Song.emptySong().copy(id = "z1", title = "Zebra", artist = "alto", album = "Zoo", albumId = 3L, trackNumber = 1),
        Song.emptySong().copy(id = "c1", title = "Cherry", artist = "Mira", album = "Fruit", albumId = 1L, trackNumber = 1),
        Song.emptySong().copy(id = "b1", title = "Banana", artist = "Mira", album = "Early", albumId = 2L, trackNumber = 1)
    )

    @Test
    fun `playback follows the order of the rows for every sort`() = runTest {
        every { musicRepository.getMusicByGenre(any()) } returns flowOf(shuffledSongs)
        val viewModel = createViewModel("indie_rock")

        val rowsBySort = SortOption.entries.associateWith { sort ->
            viewModel.updateSortOption(sort)
            val state = viewModel.uiState.value
            val rows = state.flattenedItems.filterIsInstance<GenreDetailListItem.SongItem>().map { it.song.id }
            assertEquals(rows, state.sortedSongs.map { it.id }, "sorted by $sort")
            rows
        }

        assertEquals(listOf("z1", "c1", "a2", "b1"), rowsBySort[SortOption.ARTIST])
        assertEquals(listOf("b1", "c1", "a2", "z1"), rowsBySort[SortOption.ALBUM])
        assertEquals(listOf("a2", "b1", "c1", "z1"), rowsBySort[SortOption.TITLE])
    }

    @Test
    fun `a genre that failed to load can be loaded again`() = runTest {
        every { musicRepository.getMusicByGenre(any()) } returns flow { error("database is locked") }
        val viewModel = createViewModel("indie_rock")
        assertTrue(viewModel.uiState.value.loadFailed)
        assertFalse(viewModel.uiState.value.isLoadingSongs)

        every { musicRepository.getMusicByGenre(any()) } returns flowOf(shuffledSongs)
        viewModel.retry()

        assertFalse(viewModel.uiState.value.loadFailed)
        assertEquals(4, viewModel.uiState.value.songs.size)
    }

    @Test
    fun `artist headers show the image the user picked`() = runTest {
        every { musicRepository.getArtistsByIds(any()) } returns flowOf(
            listOf(Artist(1L, "Camellia", 1, imageUrl = "https://deezer/camellia", customImageUri = "/files/camellia.jpg"))
        )
        every { musicRepository.getMusicByGenre(any()) } returns
            flowOf(listOf(Song.emptySong().copy(id = "1", artist = "Camellia", artistId = 1L)))

        assertEquals(mapOf("Camellia" to "/files/camellia.jpg"), artistHeaderImages(createViewModel("indie_rock")))
    }

    @Test
    fun `a credit with several artists shows the first of them that has an image, the primary one first`() = runTest {
        every { musicRepository.getArtistsByIds(any()) } returns flowOf(
            listOf(
                Artist(1L, "siromaru", 1, imageUrl = "siromaru.jpg"),
                Artist(2L, "BlackY", 1, imageUrl = "blacky.jpg"),
                Artist(3L, "Unpictured", 1)
            )
        )
        every { musicRepository.getMusicByGenre(any()) } returns flowOf(
            listOf(
                Song.emptySong().copy(
                    id = "1",
                    artist = "siromaru, BlackY",
                    artists = listOf(ArtistRef(2L, "BlackY"), ArtistRef(1L, "siromaru", isPrimary = true))
                ),
                Song.emptySong().copy(
                    id = "2",
                    artist = "Unpictured, BlackY",
                    artists = listOf(ArtistRef(3L, "Unpictured", isPrimary = true), ArtistRef(2L, "BlackY"))
                ),
                Song.emptySong().copy(id = "3", artist = "Nobody")
            )
        )

        assertEquals(
            mapOf("siromaru, BlackY" to "siromaru.jpg", "Unpictured, BlackY" to "blacky.jpg", "Nobody" to null),
            artistHeaderImages(createViewModel("indie_rock"))
        )
    }

    @Test
    fun `albums of the same name by different artists stay apart when sorted by album`() = runTest {
        fun track(id: String, artist: String, albumId: Long) =
            Song.emptySong().copy(id = id, artist = artist, album = "Greatest Hits", albumId = albumId)
        every { musicRepository.getMusicByGenre(any()) } returns flowOf(
            listOf(track("1", "Aurora", 1L), track("2", "Mira", 2L), track("3", "Aurora", 1L))
        )
        val viewModel = createViewModel("indie_rock")

        viewModel.updateSortOption(SortOption.ALBUM)

        val items = viewModel.uiState.value.flattenedItems
        assertEquals(
            listOf("Aurora" to listOf("1", "3"), "Mira" to listOf("2")),
            items.filterIsInstance<GenreDetailListItem.AlbumHeader>()
                .map { header -> header.album.artist to header.album.songs.map { it.id } }
        )
        assertEquals(items.size, items.map { it.key }.distinct().size)
    }

    @Test
    fun `a song edited while the page is open shows its new tags and keeps the sort order`() = runTest {
        val songs = MutableStateFlow(
            listOf(Song.emptySong().copy(id = "1", title = "B"), Song.emptySong().copy(id = "2", title = "C"))
        )
        every { musicRepository.getMusicByGenre(any()) } returns songs
        val viewModel = createViewModel("indie_rock")
        viewModel.updateSortOption(SortOption.TITLE)

        songs.value = listOf(songs.value[0], songs.value[1].copy(title = "A"))

        val state = viewModel.uiState.value
        assertEquals(SortOption.TITLE, state.sortOption)
        assertEquals(listOf("A", "B"), state.sortedSongs.map { it.title })
        assertEquals(
            listOf("A", "B"),
            state.flattenedItems.filterIsInstance<GenreDetailListItem.SongItem>().map { it.song.title }
        )
    }

    @Test
    fun `a genre tile id opens that genre`() = runTest {
        val viewModel = createViewModel("indie_rock")

        assertEquals("Indie Rock", viewModel.uiState.value.genre?.name)
        verify { musicRepository.getMusicByGenre("Indie Rock") }
    }

    @Test
    fun `a song's whole multi-genre value opens its first genre`() = runTest {
        val viewModel = createViewModel("Alternative; Indie Rock")

        assertEquals("alternative", viewModel.uiState.value.genre?.id)
        verify { musicRepository.getMusicByGenre("Alternative") }
    }

    @Test
    fun `a genre name in other casing resolves to the library genre`() = runTest {
        val viewModel = createViewModel("INDIE ROCK")

        assertEquals("indie_rock", viewModel.uiState.value.genre?.id)
    }

    @Test
    fun `percent and plus signs in a genre name are part of the name`() = runTest {
        listOf("100% Hits", "Jazz+Funk").forEach { name ->
            every { musicRepository.getGenres() } returns flowOf(listOf(Genre(id = name.lowercase(), name = name, songCount = 1)))

            val viewModel = createViewModel(name)

            assertEquals(name, viewModel.uiState.value.genre?.name)
            verify { musicRepository.getMusicByGenre(name) }
        }
    }

    @Test
    fun `a genre missing from the library falls back to its first name`() = runTest {
        val viewModel = createViewModel("Shoegaze, Dream Pop")

        assertEquals("Shoegaze", viewModel.uiState.value.genre?.name)
        assertEquals("shoegaze", viewModel.uiState.value.genre?.id)
        verify { musicRepository.getMusicByGenre("Shoegaze") }
    }

    @Test
    fun `a placeholder genre value opens the Unknown bucket`() = runTest {
        val viewModel = createViewModel("<unknown>")

        assertEquals("unknown", viewModel.uiState.value.genre?.id)
        verify { musicRepository.getMusicByGenre("Unknown") }
    }

    @Test
    fun `a placeholder genre value lists untagged songs when the library has no Unknown bucket`() = runTest {
        every { musicRepository.getGenres() } returns flowOf(libraryGenres.filterNot { it.id == "unknown" })

        val viewModel = createViewModel("Unknown Genre")

        assertEquals("unknown", viewModel.uiState.value.genre?.id)
        assertEquals("Unknown", viewModel.uiState.value.genre?.name)
        verify { musicRepository.getMusicByGenre("Unknown") }
    }

    private fun createViewModel(genreArgument: String) = GenreDetailViewModel(
        musicRepository = musicRepository,
        artistImageRepository = artistImageRepository,
        savedStateHandle = SavedStateHandle(mapOf("genreId" to genreArgument)),
        dispatchers = dispatchers
    )
}
