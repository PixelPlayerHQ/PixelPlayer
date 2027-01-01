package com.pixel.player.presentation.youtube

import androidx.lifecycle.SavedStateHandle
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicCatalog
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeAlbum
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeCollectionPage
import com.pixel.player.data.youtube.model.YouTubePlaylist
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrackPage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class YouTubeCollectionViewModelTest {

    private val catalog = mockk<YouTubeMusicCatalog>()
    private val library = mockk<YouTubeLibrary>()
    private val isOn = MutableStateFlow(true)
    private val prefersOwnFiles = MutableStateFlow(false)
    private val preferences = mockk<YouTubeMusicPreferences> {
        every { enabled } returns isOn
        every { preferOwnFiles } returns prefersOwnFiles
    }
    private val account = MutableStateFlow<YouTubeAccount?>(YouTubeAccount("Me"))
    private val accounts = mockk<YouTubeAccounts> { every { account } returns this@YouTubeCollectionViewModelTest.account }

    @BeforeEach
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { library.observeSavedIds() } returns flowOf(emptySet())
        coEvery { library.playable(any()) } coAnswers {
            firstArg<List<YouTubeTrack>>().map { track ->
                Song.emptySong().copy(
                    id = track.videoId,
                    contentUriString = if (prefersOwnFiles.value) "content://own" else YouTubeIds.songUri(track.videoId)
                )
            }
        }
        coEvery { catalog.collection(PLAYLIST) } returns YouTubeCollectionPage(
            header = YouTubePlaylist(PLAYLIST, "Mix"),
            tracks = tracks("a", "b"),
            continuation = "page2"
        )
    }

    @AfterEach
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `a track that is in a playlist twice keeps both places`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("a", "b"), "page3")
        coEvery { catalog.collectionMore("page3") } returns YouTubeTrackPage(tracks("c"))

        assertThat(viewModel().allSongIds()).containsExactly("a", "b", "a", "b", "c").inOrder()
    }

    @Test
    fun `a page that leads back to itself ends the list`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"), "page2")

        assertThat(viewModel().allSongIds()).containsExactly("a", "b", "c").inOrder()
    }

    @Test
    fun `a page that fails leaves the list unfinished until everything is asked for again`() = runTest {
        var isOffline = true
        coEvery { catalog.collectionMore("page2") } coAnswers {
            if (isOffline) throw YouTubeException(YouTubeProblem.OFFLINE, "offline")
            YouTubeTrackPage(tracks("c"))
        }
        val viewModel = viewModel()

        assertThat(viewModel.shown().isComplete).isFalse()
        assertThat(viewModel.shown().moreProblem).isEqualTo(YouTubeProblem.OFFLINE)
        assertThat(viewModel.allSongs()).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.OFFLINE))

        isOffline = false
        assertThat(viewModel.allSongIds()).containsExactly("a", "b", "c").inOrder()
        assertThat(viewModel.shown().moreProblem).isNull()
    }

    @Test
    fun `rows follow the choice of own files without asking YouTube again`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"))
        val viewModel = viewModel()
        assertThat(viewModel.shown().ownFileCount).isEqualTo(0)

        prefersOwnFiles.value = true

        assertThat(viewModel.shown().ownFileCount).isEqualTo(3)
        coVerify(exactly = 1) { catalog.collection(PLAYLIST) }
        coVerify(exactly = 1) { catalog.collectionMore(any()) }
    }

    @Test
    fun `turning YouTube Music off ends a load that is under way`() = runTest {
        var isCancelled = false
        coEvery { catalog.collectionMore("page2") } coAnswers {
            try {
                awaitCancellation()
            } finally {
                isCancelled = true
            }
        }
        val viewModel = viewModel()

        isOn.value = false

        assertThat(isCancelled).isTrue()
        assertThat(viewModel.shown().isComplete).isFalse()
        assertThat(viewModel.shown().moreProblem).isEqualTo(YouTubeProblem.UNAVAILABLE)
    }

    @Test
    fun `signing out takes a private playlist off its page`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"))
        val viewModel = viewModel()
        assertThat(viewModel.shown().rows).hasSize(3)
        coEvery { catalog.collection(PLAYLIST) } throws YouTubeException(YouTubeProblem.SIGNED_OUT, "signed out")

        account.value = null

        assertThat(viewModel.state.value).isEqualTo(YouTubeLoad.Failed(YouTubeProblem.SIGNED_OUT))
    }

    @Test
    fun `how much of an album is there is known once its list is whole, and follows the library`() = runTest {
        val albumTracks = tracks("a", "b", "a", "c")
        val moreTracks = CompletableDeferred<YouTubeTrackPage>()
        coEvery { catalog.collection(ALBUM) } returns
            YouTubeCollectionPage(YouTubeAlbum(ALBUM, "Album", listOf(YouTubeArtistRef("Artist"))), tracks = albumTracks, continuation = "more")
        coEvery { catalog.collectionMore("more") } coAnswers { moreTracks.await() }
        val owned = MutableStateFlow(setOf("a"))
        every { library.observeOwned(any()) } returns owned
        every { library.toSong(any()) } answers { Song.emptySong().copy(id = firstArg<YouTubeTrack>().videoId) }
        val viewModel = viewModel(ALBUM)
        backgroundScope.launch(UnconfinedTestDispatcher()) { viewModel.completion.collect {} }

        assertThat(viewModel.completion.value).isNull()
        moreTracks.complete(YouTubeTrackPage(tracks("d")))

        val completion = viewModel.completion.value!!
        assertThat(completion.owned).containsExactly(true, false, false, false).inOrder()
        assertThat(completion.ownedCount).isEqualTo(1)
        assertThat(completion.missing.map { it.id }).containsExactly("b", "c", "d").inOrder()
        // Also the ones of the further pages know their album.
        assertThat(viewModel.shown().rows.map { it.track.album }.distinct())
            .containsExactly(YouTubeAlbumRef("Album", ALBUM, "Artist"))

        owned.value = setOf("a", "b", "c", "d")
        assertThat(viewModel.completion.value!!.missing).isEmpty()
        owned.value = emptySet()
        assertThat(viewModel.completion.value).isNull()
    }

    @Test
    fun `a playlist has no completion`() = runTest {
        coEvery { catalog.collectionMore("page2") } returns YouTubeTrackPage(tracks("c"))
        val viewModel = viewModel()
        backgroundScope.launch(UnconfinedTestDispatcher()) { viewModel.completion.collect {} }

        assertThat(viewModel.completion.value).isNull()
        verify(exactly = 0) { library.observeOwned(any()) }
    }

    @Test
    fun `a recording listed twice counts once, two interludes of one name count each`() {
        val recordings = recordingsOf(
            listOf(
                track("a", "Song", 200_000), track("b", "Song (Remastered)", 200_000),
                track("c", "Interlude", 30_000), track("d", "Interlude", 41_000),
                track("e", "Unknown", 0), track("f", "Unknown", 0), track("a", "Song", 200_000),
                // On a compilation, and next to its clean version.
                track("g", "Song", 200_000, artist = "Other"), track("h", "Song", 200_000).copy(isExplicit = true)
            )
        )

        assertThat(recordings.map { ids -> ids.map { it.videoId } }).containsExactly(
            listOf("a", "b"), listOf("c"), listOf("d"), listOf("e"), listOf("f"), listOf("g"), listOf("h")
        ).inOrder()
    }

    @Test
    fun `having any of its ids is having the recording`() = runTest {
        every { library.observeOwned(any()) } returns flowOf(setOf("b"))
        every { library.toSong(any()) } answers { Song.emptySong().copy(id = firstArg<YouTubeTrack>().videoId) }

        val completion = library.observeCompletion(
            listOf(track("a", "Song", 200_000), track("b", "Song", 200_000), track("c", "Next", 100_000))
        ).first()!!

        assertThat(completion.owned).containsExactly(true, false).inOrder()
        assertThat(completion.missing.map { it.id }).containsExactly("c")
    }

    @Test
    fun `saving an album leaves out the songs the user has files of`() = runTest {
        coEvery { catalog.collection(ALBUM) } returns
            YouTubeCollectionPage(YouTubeAlbum(ALBUM, "Album"), tracks = tracks(FILE_ID, STREAM_ID))
        coEvery { library.ownCopies(any()) } returns mapOf(FILE_ID to Song.emptySong())
        coEvery { library.save(any()) } returns Unit
        val viewModel = viewModel(ALBUM)

        viewModel.save(viewModel.shown().songs())

        coVerify(exactly = 1) { library.save(match { songs -> songs.map { it.id } == listOf(STREAM_ID) }) }
    }

    private fun track(id: String, title: String, durationMs: Long, artist: String = "Artist") =
        YouTubeTrack(videoId = id, title = title, artists = listOf(YouTubeArtistRef(artist)), durationMs = durationMs)

    private fun viewModel(browseId: String = PLAYLIST) = YouTubeCollectionViewModel(
        SavedStateHandle(mapOf("browseId" to browseId)), { catalog }, { library }, preferences, { accounts }
    )

    private fun YouTubeCollectionViewModel.shown() = (state.value as YouTubeLoad.Ready).value

    private suspend fun YouTubeCollectionViewModel.allSongIds() =
        (allSongs() as YouTubeLoad.Ready).value.map { it.id }

    private fun tracks(vararg ids: String) =
        ids.map { YouTubeTrack(videoId = it, title = it, artists = emptyList()) }

    private companion object {
        const val PLAYLIST = "VLmix"
        const val ALBUM = "MPREb_album"
        const val FILE_ID = "fffffffffff"
        const val STREAM_ID = "sssssssssss"
    }
}
