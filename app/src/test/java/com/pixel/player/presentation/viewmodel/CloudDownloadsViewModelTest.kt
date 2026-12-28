package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.viewModelScope
import com.google.common.truth.Truth.assertThat
import com.pixel.player.MainCoroutineExtension
import com.pixel.player.R
import com.pixel.player.data.offline.CloudDownloadExports
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.offline.DownloadLocation
import com.pixel.player.data.offline.DownloadLocations
import com.pixel.player.data.offline.DownloadMoveState
import com.pixel.player.data.offline.DownloadMover
import com.pixel.player.data.offline.DownloadVolume
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.model.Song
import com.pixel.player.data.repository.MusicRepository
import app.cash.turbine.test
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

@OptIn(ExperimentalCoroutinesApi::class)
@ExtendWith(MainCoroutineExtension::class)
class CloudDownloadsViewModelTest {

    @Test
    fun `downloads are grouped and storage includes completed and partial files`() {
        val downloads = listOf(
            download("complete", OfflineDownloadStatus.COMPLETE, bytes = 12_000L),
            download("queued", OfflineDownloadStatus.QUEUED),
            download("downloading", OfflineDownloadStatus.DOWNLOADING, bytes = 4_000L),
            download("failed", OfflineDownloadStatus.FAILED, bytes = 8_000L)
        )

        val state = downloads.toCloudDownloadsUiState()

        assertThat(state.completed.map { it.downloadId }).containsExactly("complete")
        assertThat(state.active.map { it.downloadId })
            .containsExactly("queued", "downloading")
            .inOrder()
        assertThat(state.failed.map { it.downloadId }).containsExactly("failed")
        assertThat(state.usedBytes).isEqualTo(24_000L)
        assertThat(state.totalCount).isEqualTo(4)
    }

    @Test
    fun `a paused queue doesn't ask for free storage`() {
        val waiting = download("waiting", OfflineDownloadStatus.QUEUED).copy(error = OfflineDownloadError.NO_SPACE)

        val state = listOf(waiting).toCloudDownloadsUiState(isPaused = true)

        assertThat(state.isPaused).isTrue()
        assertThat(state.hasQueued).isTrue()
        assertThat(state.waitsForSpace).isFalse()
    }

    @Test
    fun `new downloads are reported as waiting while the queue is paused`() = runTest {
        val repository = mockk<CloudOfflineRepository>(relaxed = true)
        every { repository.observeAll() } returns flowOf(emptyList())
        coEvery { repository.enqueueAll(any()) } returns 2
        val viewModel = viewModel(repository, isPaused = true)

        viewModel.feedback.test {
            viewModel.downloadSelected(listOf(song("one", "navidrome://one"), song("two", "navidrome://two")))
            assertThat(awaitItem()).isEqualTo(CloudDownloadFeedback.Queued(2, isPaused = true))
        }
    }

    @Test
    fun `only readable downloads outside the chosen volume are offered to be moved`() {
        val internal = File("internal")
        val card = DownloadVolume("CARD", "SD card", File("card"))
        fun finished(directory: File, isAvailable: Boolean = true) = download("$directory", OfflineDownloadStatus.COMPLETE)
            .copy(localPath = File(directory, "song.flac").path, isAvailable = isAvailable)
        val downloads = listOf(finished(internal), finished(card.directory), finished(File("usb"), isAvailable = false))

        val state = DownloadLocation(internal, listOf(card), "CARD")
            .toUiState(downloads, DownloadMoveState.Idle(null)) { 5L }

        assertThat(state.elsewhereCount).isEqualTo(1)
        assertThat(state.options.map { it.volumeId to it.isChosen }).containsExactly(null to false, "CARD" to true).inOrder()
        assertThat(state.isUnavailable).isFalse()
    }

    @Test
    fun `a chosen volume that is missing stays listed and nothing is offered to be moved`() {
        val internal = File("internal")
        val finished = download("song", OfflineDownloadStatus.COMPLETE).copy(localPath = File(internal, "song.flac").path)

        val state = DownloadLocation(internal, emptyList(), "CARD")
            .toUiState(listOf(finished), DownloadMoveState.Idle(null)) { 5L }

        assertThat(state.isUnavailable).isTrue()
        assertThat(state.elsewhereCount).isEqualTo(0)
        assertThat(state.options.single { it.isChosen }.freeBytes).isNull()
    }

    @Test
    fun `remove and retry actions are delegated to repository`() = runTest {
        val failed = download("failed", OfflineDownloadStatus.FAILED)
        val repository = mockk<CloudOfflineRepository>(relaxed = true)
        every { repository.observeAll() } returns flowOf(listOf(failed))
        val viewModel = viewModel(repository)

        advanceUntilIdle()
        viewModel.retry(failed)
        viewModel.remove(failed)
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.retry(failed.sourceUri) }
        coVerify(exactly = 1) { repository.remove(failed.sourceUri) }
    }

    @Test
    fun `retry ignores downloads that are not failed`() = runTest {
        val complete = download("complete", OfflineDownloadStatus.COMPLETE)
        val repository = mockk<CloudOfflineRepository>(relaxed = true)
        every { repository.observeAll() } returns flowOf(listOf(complete))
        val viewModel = viewModel(repository)

        viewModel.retry(complete)
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.retry(any()) }
    }

    @Test
    fun `batch download keeps supported cloud songs and removes duplicates`() = runTest {
        val navidrome = song("navidrome", "navidrome://one")
        val duplicate = song("duplicate", "navidrome://one")
        val jellyfin = song("jellyfin", "jellyfin://two")
        val local = song("local", "content://media/audio/3")
        val repository = mockk<CloudOfflineRepository>(relaxed = true)
        every { repository.observeAll() } returns flowOf(emptyList())
        val viewModel = viewModel(repository)

        viewModel.downloadSelected(listOf(navidrome, duplicate, jellyfin, local))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.enqueueAll(listOf(navidrome, jellyfin)) }
    }

    @Test
    fun `batch download ignores a local only selection`() = runTest {
        val repository = mockk<CloudOfflineRepository>(relaxed = true)
        every { repository.observeAll() } returns flowOf(emptyList())
        val viewModel = viewModel(repository)

        viewModel.downloadSelected(listOf(song("local", "content://media/audio/3")))
        advanceUntilIdle()

        coVerify(exactly = 0) { repository.enqueueAll(any()) }
    }

    @Test
    fun `download all snapshots the synced cloud library and reports the number newly queued`() = runTest {
        val navidrome = song("navidrome", "navidrome://one")
        val jellyfin = song("jellyfin", "jellyfin://two")
        val music = mockk<MusicRepository>()
        coEvery { music.getAllSongsOnce() } returns listOf(
            navidrome,
            navidrome.copy(id = "duplicate"),
            song("local", "content://media/audio/3"),
            jellyfin
        )
        val repository = mockk<CloudOfflineRepository>()
        every { repository.observeAll() } returns flowOf(emptyList())
        coEvery { repository.enqueueAll(listOf(navidrome, jellyfin)) } returns 1
        val viewModel = viewModel(repository, music)

        viewModel.feedback.test {
            viewModel.downloadAll()
            viewModel.downloadAll()
            assertThat(awaitItem()).isEqualTo(CloudDownloadFeedback.Queued(1))
            coVerify(exactly = 1) { repository.enqueueAll(listOf(navidrome, jellyfin)) }
        }
    }

    @Test
    fun `download all still queues the library when the screen closes while it is read`() = runTest {
        val library = CompletableDeferred<List<Song>>()
        val music = mockk<MusicRepository>()
        coEvery { music.getAllSongsOnce() } coAnswers { library.await() }
        val repository = mockk<CloudOfflineRepository>()
        every { repository.observeAll() } returns flowOf(emptyList())
        coEvery { repository.enqueueAll(any()) } returns 1
        val viewModel = viewModel(repository, music)

        viewModel.downloadAll()
        advanceUntilIdle()
        viewModel.viewModelScope.cancel()
        library.complete(listOf(song("jellyfin", "jellyfin://two")))
        advanceUntilIdle()

        coVerify(exactly = 1) { repository.enqueueAll(match { songs -> songs.single().id == "jellyfin" }) }
    }

    @Test
    fun `download all does not queue local tracks when no cloud library has been synced`() = runTest {
        val music = mockk<MusicRepository>()
        coEvery { music.getAllSongsOnce() } returns listOf(song("local", "content://media/audio/3"))
        val repository = mockk<CloudOfflineRepository>()
        every { repository.observeAll() } returns flowOf(emptyList())
        val viewModel = viewModel(repository, music)

        viewModel.feedback.test {
            viewModel.downloadAll()
            assertThat(awaitItem()).isEqualTo(CloudDownloadFeedback.Message(R.string.cloud_download_no_synced_tracks))
            coVerify(exactly = 0) { repository.enqueueAll(any()) }
        }
    }

    private fun viewModel(
        repository: CloudOfflineRepository,
        music: MusicRepository = mockk(),
        isPaused: Boolean = false
    ): CloudDownloadsViewModel {
        val exports = mockk<CloudDownloadExports>()
        every { exports.folder } returns flowOf(null)
        coEvery { repository.resumePendingDownloads() } returns false
        every { repository.isPaused } returns flowOf(isPaused)
        val locations = mockk<DownloadLocations> { every { location } returns emptyFlow() }
        val mover = mockk<DownloadMover> { every { state } returns emptyFlow() }
        return CloudDownloadsViewModel(repository, music, exports, locations, mover, CoroutineScope(Dispatchers.Main))
    }

    private fun download(
        id: String,
        status: OfflineDownloadStatus,
        bytes: Long = 0L
    ) = OfflineDownload(
        downloadId = id,
        sourceUri = "navidrome://$id",
        status = status,
        bytesDownloaded = bytes,
        totalBytes = null,
        localPath = null,
        error = null,
        title = id,
        provider = "navidrome"
    )

    private fun song(id: String, uri: String) = Song.emptySong().copy(
        id = id,
        title = id,
        contentUriString = uri
    )
}
