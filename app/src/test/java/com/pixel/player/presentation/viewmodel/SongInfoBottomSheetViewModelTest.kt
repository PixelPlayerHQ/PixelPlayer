package com.pixel.player.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.musicbrainz.MusicBrainzRepository
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.presentation.viewmodel.SongInfoBottomSheetViewModel.MusicBrainzUiState
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SongInfoBottomSheetViewModelTest {

    private val musicBrainzRepository = mockk<MusicBrainzRepository>(relaxed = true)
    private val radioLibraryStore = mockk<RadioLibraryStore>(relaxed = true)

    private lateinit var viewModel: SongInfoBottomSheetViewModel

    @BeforeEach
    fun setUp() {
        // viewModelScope picks its dispatcher while the view model is built.
        Dispatchers.setMain(UnconfinedTestDispatcher())
        viewModel = SongInfoBottomSheetViewModel(
            musicDao = mockk(relaxed = true),
            cloudOfflineRepository = mockk(relaxed = true),
            musicBrainzRepository = musicBrainzRepository,
            mixPreferences = mockk(relaxed = true),
            appContext = mockk(relaxed = true),
            navidromeAccounts = { mockk(relaxed = true) { every { this@mockk.get(any<String>()) } returns null } },
            radioLibraryStore = radioLibraryStore,
            songSharer = mockk(relaxed = true),
        )
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `cancelling a MusicBrainz search ends the request and closes its dialog`() {
        var requestEnded = false
        coEvery { musicBrainzRepository.search(any()) } coAnswers {
            try {
                awaitCancellation()
            } finally {
                requestEnded = true
            }
        }

        viewModel.searchMusicBrainz(song(path = "", contentUri = ""))
        assertThat(viewModel.musicBrainzState.value).isEqualTo(MusicBrainzUiState.Loading)
        viewModel.dismissMusicBrainz()

        assertThat(requestEnded).isTrue()
        assertThat(viewModel.musicBrainzState.value).isEqualTo(MusicBrainzUiState.Idle)
    }

    @Test
    fun `the heart of a station is its place among the favorite stations`() {
        val station = RadioStation(uuid = "st-1", name = "Station", streamUrl = "https://example.org/stream")
        val favorites = MutableStateFlow(emptyList<RadioStation>())
        every { radioLibraryStore.favorites } returns favorites
        coEvery { radioLibraryStore.knownStations() } returns emptyMap()
        coEvery { radioLibraryStore.toggleFavorite(any()) } answers {
            favorites.value = listOf(firstArg())
            true
        }
        val playing = RadioStationMedia.withNowPlaying(RadioStationMedia.toSong(station), "Song on air", "Artist")

        viewModel.bindSong(playing)
        assertThat(viewModel.isFavoriteStation.value).isFalse()
        viewModel.toggleFavoriteStation(playing)

        assertThat(viewModel.isFavoriteStation.value).isTrue()
        assertThat(favorites.value.single().name).isEqualTo("Station")
        assertThat(favorites.value.single().streamUrl).isEqualTo(station.streamUrl)
    }

    @Test
    fun `local song shows its file path under the localized path label`() {
        val info = viewModel.getSongLocationInfo(
            song(path = "/storage/emulated/0/Music/song.flac", contentUri = "content://media/external/audio/media/1")
        )

        assertThat(info.labelRes).isEqualTo(R.string.song_info_label_path)
        assertThat(info.value).isEqualTo("/storage/emulated/0/Music/song.flac")
        assertThat(info.isCloud).isFalse()
    }

    @Test
    fun `navidrome song shows the provider name under the localized provider label`() {
        val info = viewModel.getSongLocationInfo(song(path = "", contentUri = "navidrome://song-1"))

        assertThat(info.labelRes).isEqualTo(R.string.song_info_label_provider)
        assertThat(info.value).isEqualTo("Navidrome")
        assertThat(info.isCloud).isTrue()
    }

    @Test
    fun `jellyfin song shows the provider name under the localized provider label`() {
        val info = viewModel.getSongLocationInfo(song(path = "", contentUri = "jellyfin://item-1"))

        assertThat(info.labelRes).isEqualTo(R.string.song_info_label_provider)
        assertThat(info.value).isEqualTo("Jellyfin")
        assertThat(info.isCloud).isTrue()
    }

    private fun song(path: String, contentUri: String) = Song(
        id = "1",
        title = "Song",
        artist = "Artist",
        artistId = 1L,
        album = "Album",
        albumId = 1L,
        path = path,
        contentUriString = contentUri,
        albumArtUriString = null,
        duration = 60_000L,
        mimeType = "audio/flac",
        bitrate = null,
        sampleRate = null,
    )
}
