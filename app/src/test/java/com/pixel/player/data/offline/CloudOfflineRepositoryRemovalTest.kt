package com.pixel.player.data.offline

import android.app.NotificationManager
import android.content.Context
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.Futures
import com.pixel.player.data.database.OfflineFileOwner
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.worker.CloudTrackDownloadWorker
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CloudOfflineRepositoryRemovalTest {

    @TempDir
    lateinit var filesDir: File

    private val rows = LinkedHashMap<String, OfflineTrackEntity>()
    private val dao = mockk<OfflineTrackDao> {
        every { observeAll() } answers { flow { emit(rows.values.toList()) } }
        coEvery { getFileOwners() } coAnswers {
            rows.values.map { OfflineFileOwner(it.downloadId, it.attemptId, it.state, it.localPath) }
        }
        coEvery { getBySourceUris(any()) } coAnswers { firstArg<List<String>>().mapNotNull(rows::get) }
        coEvery { getDownloading() } returns emptyList()
        coEvery { getQueuedWithError(any()) } returns emptyList()
        // Nothing to start: a work request can't be built without Android.
        coEvery { getQueuedDownloads(any()) } returns emptyList()
        coEvery { upsertAll(any()) } coAnswers {
            firstArg<List<OfflineTrackEntity>>().forEach { rows[it.sourceUri] = it }
        }
        coEvery { deleteBySourceUris(any()) } coAnswers { rows.keys.removeAll(firstArg<List<String>>().toSet()) }
    }
    private val done = mockk<Operation> {
        every { result } returns Futures.immediateFuture(Operation.SUCCESS)
    }
    private val runningWork = mutableListOf<WorkInfo>()
    private val cancelledWork = mutableListOf<String>()
    private val workManager = mockk<WorkManager> {
        every { getWorkInfosByTagFlow(any()) } answers { flowOf(runningWork.toList()) }
        every { cancelAllWorkByTag(any()) } answers {
            cancelledWork += firstArg<String>()
            done
        }
    }
    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val device = DownloadTestStorage { filesDir }
    private val repository by lazy {
        CloudOfflineRepository(
            context = mockk<Context> {
                every { getSystemService(NotificationManager::class.java) } returns mockk(relaxed = true)
            },
            dao = dao,
            workManager = { workManager },
            navidromeAccountStore = { error("not needed") },
            youTubeLibrary = { error("not needed") },
            preferences = device.preferences,
            locations = device.locations,
            storage = DownloadStorage { Long.MAX_VALUE },
            appScope = appScope
        )
    }

    /** Adds a download of [sourceUri] with the file and work it has in [status], and returns that file. */
    private fun addDownload(sourceUri: String, status: OfflineDownloadStatus): File {
        val downloadId = CloudOfflineRepository.downloadId(sourceUri)
        if (status == OfflineDownloadStatus.DOWNLOADING) {
            runningWork += WorkInfo(
                id = UUID.randomUUID(),
                state = WorkInfo.State.RUNNING,
                tags = setOf(CloudTrackDownloadWorker.TAG, CloudOfflineRepository.workName(downloadId))
            )
        }
        val extension = if (status == OfflineDownloadStatus.COMPLETE) "flac" else "part"
        val file = File(filesDir, "cloud_downloads/$downloadId.attempt.$extension")
        file.parentFile!!.mkdirs()
        file.writeText("audio")
        rows[sourceUri] = OfflineTrackEntity(
            downloadId = downloadId,
            attemptId = "attempt",
            songId = "1",
            sourceUri = sourceUri,
            provider = "jellyfin",
            title = sourceUri,
            mimeType = null,
            localPath = file.absolutePath.takeIf { status == OfflineDownloadStatus.COMPLETE },
            state = status.storageValue,
            createdAt = 0L,
            updatedAt = 0L
        )
        return file
    }

    @Test
    fun `removing an account's downloads deletes rows, running work and files of that account only`() = runTest {
        val finished = addDownload("jellyfin://finished", OfflineDownloadStatus.COMPLETE)
        val running = addDownload("jellyfin://running", OfflineDownloadStatus.DOWNLOADING)
        addDownload("jellyfin://waiting", OfflineDownloadStatus.QUEUED)
        val other = addDownload("navidrome://other", OfflineDownloadStatus.COMPLETE)
        val otherRunning = addDownload("navidrome://running", OfflineDownloadStatus.DOWNLOADING)

        repository.removeAll { it.startsWith("jellyfin://") }

        assertThat(rows.keys).containsExactly("navidrome://other", "navidrome://running")
        assertThat(cancelledWork).containsExactly(
            CloudOfflineRepository.workName(CloudOfflineRepository.downloadId("jellyfin://running"))
        )
        assertThat(finished.exists()).isFalse()
        assertThat(running.exists()).isFalse()
        assertThat(other.exists()).isTrue()
        assertThat(otherRunning.exists()).isTrue()
    }

    @Test
    fun `resuming the downloads deletes stranded files and keeps those of saved downloads`() = runTest {
        val stranded = addDownload("jellyfin://finished", OfflineDownloadStatus.COMPLETE)
        rows.clear()
        val finished = addDownload("navidrome://finished", OfflineDownloadStatus.COMPLETE)
        val waiting = addDownload("navidrome://waiting", OfflineDownloadStatus.QUEUED)

        repository.resumePendingDownloads()

        assertThat(stranded.exists()).isFalse()
        assertThat(finished.exists()).isTrue()
        assertThat(waiting.exists()).isTrue()
    }

    @Test
    fun `a long list is queued to the end after the screen that started it is gone`() = runTest {
        val firstBatchSaved = CompletableDeferred<Unit>()
        val screenClosed = CompletableDeferred<Unit>()
        coEvery { dao.upsertAll(any()) } coAnswers {
            firstArg<List<OfflineTrackEntity>>().forEach { rows[it.sourceUri] = it }
            if (firstBatchSaved.complete(Unit)) screenClosed.await()
        }
        val songs = List(250) { Song.emptySong().copy(id = "$it", contentUriString = "jellyfin://$it") }

        val screen = launch(start = CoroutineStart.UNDISPATCHED) { repository.enqueueAll(songs) }
        firstBatchSaved.await()
        screen.cancel()
        screen.join()
        screenClosed.complete(Unit)
        // Takes the same lock, so it returns only once the queueing has finished.
        repository.removeAll { false }

        assertThat(rows).hasSize(250)
    }
}
