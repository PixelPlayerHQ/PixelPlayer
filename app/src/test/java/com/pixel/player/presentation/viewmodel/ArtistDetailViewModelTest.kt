package com.pixel.player.presentation.viewmodel

import android.net.Uri
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.di.DispatcherProvider
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.ArtistImageRepository
import com.pixel.player.data.repository.CustomArtistImageResult
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.RegisterExtension

@OptIn(ExperimentalCoroutinesApi::class)
class ArtistDetailViewModelTest {

    @JvmField
    @RegisterExtension
    val mainCoroutineExtension = MainCoroutineExtension(UnconfinedTestDispatcher())

    private val collapsedByDefault = MutableStateFlow(true)

    private val artistSongs = MutableStateFlow(
        album(10L, "Morning Static", 2019) + album(20L, "Low Tide", 2021) + album(30L, "Neon Ritual", 2023)
    )

    private val artist = MutableStateFlow<Artist?>(Artist(id = ArtistId, name = "Aurora Fields", songCount = 9))

    private val musicRepository = mockk<MusicRepository> {
        every { getArtistById(ArtistId) } returns artist
        every { getSongsForArtist(ArtistId) } returns artistSongs
        coEvery { getSongsByIdsOnce(any()) } returns emptyList()
    }

    private val themeStateHolder = mockk<ThemeStateHolder> {
        coEvery { getCachedColorScheme(any()) } returns null
        coEvery { getOrGenerateColorScheme(any()) } returns null
    }

    private val artistImageRepository = mockk<ArtistImageRepository> {
        coEvery { getEffectiveArtistImageUrl(any(), any()) } returns null
    }

    private val cloudOfflineRepository = mockk<CloudOfflineRepository>(relaxed = true)

    private val userPreferencesRepository = mockk<UserPreferencesRepository> {
        every { artistAlbumsCollapsedByDefaultFlow } returns collapsedByDefault
        every { groupLocalAlbumsByTitleFlow } returns flowOf(false)
    }

    @Test
    fun `loaded state carries the collapsed default together with the album sections`() {
        val viewModel = createViewModel()

        val state = viewModel.uiState.value
        assertThat(state.isLoading).isFalse()
        assertThat(state.albumSections.map { it.title })
            .containsExactly("Neon Ritual", "Low Tide", "Morning Static")
            .inOrder()
        assertThat(state.albumsCollapsedByDefault).isTrue()
        assertThat(viewModel.albumExpansionOverrides.value).isEmpty()
    }

    @Test
    fun `albums start expanded while the collapsed default is off`() {
        collapsedByDefault.value = false

        val viewModel = createViewModel()

        assertThat(viewModel.uiState.value.albumsCollapsedByDefault).isFalse()
    }

    @Test
    fun `changing the setting does not re-fold a page that is already open`() {
        val viewModel = createViewModel()

        collapsedByDefault.value = false
        artistSongs.value = artistSongs.value.dropLast(1)

        assertThat(viewModel.uiState.value.albumsCollapsedByDefault).isTrue()
    }

    @Test
    fun `toggling one album records only that album`() {
        val viewModel = createViewModel()
        val lowTide = viewModel.sectionKey("Low Tide")

        viewModel.setAlbumSectionExpanded(lowTide, expanded = true)

        assertThat(viewModel.albumExpansionOverrides.value).containsExactly(lowTide, true)
    }

    @Test
    fun `collapse all and expand all set every album`() {
        val viewModel = createViewModel()
        val keys = viewModel.uiState.value.albumSections.map { it.collapseKey() }

        viewModel.setAllAlbumSectionsExpanded(true)
        assertThat(viewModel.albumExpansionOverrides.value).isEqualTo(keys.associateWith { true })

        viewModel.setAlbumSectionExpanded(keys.first(), expanded = false)
        viewModel.setAllAlbumSectionsExpanded(false)
        assertThat(viewModel.albumExpansionOverrides.value).isEqualTo(keys.associateWith { false })
    }

    @Test
    fun `removing the last song of an album drops its expansion choice`() {
        val viewModel = createViewModel()
        val morningStatic = viewModel.sectionKey("Morning Static")
        val lowTide = viewModel.sectionKey("Low Tide")
        viewModel.setAllAlbumSectionsExpanded(true)

        artistSongs.value.filter { it.albumId == 10L }.forEach { viewModel.removeSongFromAlbumSection(it.id) }

        assertThat(viewModel.uiState.value.albumSections.map { it.title }).doesNotContain("Morning Static")
        assertThat(viewModel.albumExpansionOverrides.value).doesNotContainKey(morningStatic)
        assertThat(viewModel.albumExpansionOverrides.value).containsEntry(lowTide, true)
    }

    @Test
    fun `a library update keeps the choices of albums that are still there`() {
        val viewModel = createViewModel()
        val neonRitual = viewModel.sectionKey("Neon Ritual")
        val lowTide = viewModel.sectionKey("Low Tide")
        viewModel.setAlbumSectionExpanded(neonRitual, expanded = true)
        viewModel.setAlbumSectionExpanded(lowTide, expanded = true)

        artistSongs.value = artistSongs.value.filterNot { it.albumId == 30L }

        assertThat(viewModel.albumExpansionOverrides.value).containsExactly(lowTide, true)
    }

    @Test
    fun `songs show while the image is still being looked up`() {
        val image = CompletableDeferred<String?>()
        coEvery { artistImageRepository.getEffectiveArtistImageUrl(ArtistId, "Aurora Fields") } coAnswers { image.await() }
        coEvery { themeStateHolder.getOrGenerateColorScheme("https://img/aurora") } returns colors

        val viewModel = createViewModel()

        assertThat(viewModel.uiState.value.isLoading).isFalse()
        assertThat(viewModel.uiState.value.songs).hasSize(9)
        assertThat(viewModel.uiState.value.effectiveImageUrl).isNull()

        image.complete("https://img/aurora")

        assertThat(viewModel.uiState.value.effectiveImageUrl).isEqualTo("https://img/aurora")
        assertThat(viewModel.artistColorScheme.value).isEqualTo(colors)

        // Another change of the library must not take the image away again.
        artistSongs.value = artistSongs.value.dropLast(1)
        assertThat(viewModel.uiState.value.effectiveImageUrl).isEqualTo("https://img/aurora")
    }

    @Test
    fun `an image found late does not replace a photo chosen meanwhile`() {
        val image = CompletableDeferred<String?>()
        coEvery { artistImageRepository.getEffectiveArtistImageUrl(ArtistId, "Aurora Fields") } coAnswers { image.await() }
        coEvery { themeStateHolder.getOrGenerateColorScheme("/files/photo.jpg") } returns colors
        val viewModel = createViewModel()

        artist.value = artist.value?.copy(customImageUri = "/files/photo.jpg")
        image.complete("https://img/aurora")

        assertThat(viewModel.uiState.value.effectiveImageUrl).isEqualTo("/files/photo.jpg")
        assertThat(viewModel.artistColorScheme.value).isEqualTo(colors)
    }

    @Test
    fun `a renamed artist stays open under the new id`() {
        val renamed = artistSongs.value.map { it.copy(artistId = 2L, artist = "Aurora") }
        every { musicRepository.getArtistById(2L) } returns flowOf(Artist(id = 2L, name = "Aurora", songCount = 9))
        every { musicRepository.getSongsForArtist(2L) } returns flowOf(renamed)
        val viewModel = createViewModel()

        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns renamed
        artistSongs.value = emptyList()
        artist.value = null

        assertThat(viewModel.uiState.value.artist?.name).isEqualTo("Aurora")
        assertThat(viewModel.uiState.value.songs).hasSize(9)
        assertThat(viewModel.uiState.value.isRemoved).isFalse()
    }

    @Test
    fun `an artist kept only for the custom photo is followed or closed like any other`() {
        artist.value = artist.value?.copy(customImageUri = "/files/photo.jpg")
        val renamed = artistSongs.value.map { it.copy(artistId = 2L, artist = "Aurora") }
        every { musicRepository.getArtistById(2L) } returns flowOf(Artist(id = 2L, name = "Aurora", songCount = 9))
        val renamedSongs = MutableStateFlow(renamed)
        every { musicRepository.getSongsForArtist(2L) } returns renamedSongs
        val viewModel = createViewModel()

        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns renamed
        artistSongs.value = emptyList()

        assertThat(viewModel.uiState.value.artist?.name).isEqualTo("Aurora")
        assertThat(viewModel.uiState.value.songs).hasSize(9)

        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns emptyList()
        renamedSongs.value = emptyList()

        assertThat(viewModel.uiState.value.isRemoved).isTrue()
    }

    @Test
    fun `a photo picked before the artist is loaded again is stored`() {
        every { musicRepository.getArtistById(ArtistId) } returns MutableSharedFlow()
        coEvery { artistImageRepository.setCustomArtistImage(any(), any()) } returns CustomArtistImageResult.SAVED
        val photo = mockk<Uri>()

        createViewModel().setCustomImage(photo)

        coVerify { artistImageRepository.setCustomArtistImage(ArtistId, photo) }
    }

    @Test
    fun `a guest who loses the credits closes the page instead of opening the main artist`() {
        val byTheMainArtist = artistSongs.value.map { it.copy(artistId = 2L) }
        artistSongs.value = byTheMainArtist
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns byTheMainArtist
        val viewModel = createViewModel()

        artist.value = null

        assertThat(viewModel.uiState.value.isRemoved).isTrue()
    }

    @Test
    fun `removing the artist's downloads leaves those of others alone`() {
        val matches = slot<(String) -> Boolean>()
        coEvery { cloudOfflineRepository.removeAll(capture(matches)) } returns Unit
        val local = artistSongs.value.first()
        val server = local.copy(id = "server", contentUriString = "navidrome://account/1")

        createViewModel().removeDownloads(listOf(local, server))

        assertThat(matches.captured("navidrome://account/1")).isTrue()
        assertThat(matches.captured("navidrome://account/2")).isFalse()
        assertThat(matches.captured(local.contentUriString)).isFalse()
    }

    private fun createViewModel() = ArtistDetailViewModel(
        context = mockk(relaxed = true),
        musicRepository = musicRepository,
        artistImageRepository = artistImageRepository,
        userPreferencesRepository = userPreferencesRepository,
        cloudOfflineRepository = cloudOfflineRepository,
        themeStateHolder = themeStateHolder,
        dispatchers = object : DispatcherProvider {
            override val main = Dispatchers.Unconfined
            override val io = Dispatchers.Unconfined
            override val default = Dispatchers.Unconfined
        },
        savedStateHandle = SavedStateHandle(mapOf("artistId" to ArtistId.toString()))
    )

    private fun ArtistDetailViewModel.sectionKey(title: String): String =
        uiState.value.albumSections.first { it.title == title }.collapseKey()

    private fun album(albumId: Long, title: String, year: Int): List<Song> = (1..3).map { track ->
        Song(
            id = "$albumId-$track",
            title = "$title $track",
            artist = "Aurora Fields",
            artistId = ArtistId,
            album = title,
            albumId = albumId,
            path = "/music/$albumId-$track.mp3",
            contentUriString = "content://media/external/audio/media/$albumId$track",
            albumArtUriString = null,
            duration = 180_000L,
            trackNumber = track,
            year = year,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100
        )
    }

    private companion object {
        const val ArtistId = 1L
        val colors = ColorSchemePair(light = lightColorScheme(), dark = darkColorScheme())
    }
}
