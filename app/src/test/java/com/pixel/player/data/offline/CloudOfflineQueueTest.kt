package com.pixel.player.data.offline

import android.app.NotificationManager
import android.content.Context
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.Futures
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.worker.CloudTrackDownloadWorker
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CloudOfflineQueueTest {
    @TempDir
    lateinit var filesDir: File

    private var free = DownloadStorage.RESERVED_BYTES
    private val rows = LinkedHashMap<String, OfflineTrackEntity>()
    private val dao = mockk<OfflineTrackDao>(relaxed = true) {
        coEvery { getDownloading() } returns emptyList()
        coEvery { getBySourceUri(any()) } coAnswers { rows[firstArg()] }
        coEvery { upsert(any()) } coAnswers { rows[firstArg<OfflineTrackEntity>().sourceUri] = firstArg() }
        coEvery { getQueuedDownloads(any()) } coAnswers { rows.values.filter { it.state == "queued" } }
        coEvery { getQueuedWithError(any()) } coAnswers {
            rows.values.filter { it.state == "queued" && it.errorCode == firstArg<String>() }
        }
    }
    private val done = mockk<Operation> { every { result } returns Futures.immediateFuture(Operation.SUCCESS) }
    private val workManager = mockk<WorkManager> {
        every { getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())
        every { enqueue(any<List<WorkRequest>>()) } returns done
        every { enqueueUniqueWork(any<String>(), any(), any<androidx.work.OneTimeWorkRequest>()) } returns done
    }
    private val notifications = mockk<NotificationManager>(relaxed = true)
    private val repository by lazy {
        CloudOfflineRepository(
            context = mockk<Context> {
                every { filesDir } returns this@CloudOfflineQueueTest.filesDir
                every { getSystemService(NotificationManager::class.java) } returns notifications
            },
            dao = dao,
            workManager = { workManager },
            navidromeAccountStore = { error("not needed") },
            storage = DownloadStorage { free },
            appScope = TestScope()
        )
    }

    private fun track(id: String, state: String, error: String? = null, bytes: Long = 0L, total: Long? = null) =
        OfflineTrackEntity(
            downloadId = id,
            attemptId = "old",
            songId = id,
            sourceUri = "navidrome://$id",
            provider = "navidrome",
            title = id,
            mimeType = null,
            localPath = null,
            state = state,
            bytesDownloaded = bytes,
            totalBytes = total,
            createdAt = 0L,
            updatedAt = 0L,
            errorCode = error
        ).also { rows[it.sourceUri] = it }

    @Test
    fun `a track that doesn't fit holds the queue back until there is room for its rest`() = runTest {
        track("big", "queued", error = "no_space", bytes = 400L, total = 1_000L)
        track("next", "queued")
        free = DownloadStorage.RESERVED_BYTES + 599L

        assertThat(repository.resumePendingDownloads()).isTrue()
        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }
        verify(exactly = 0) { notifications.cancel(any<Int>()) }

        free = DownloadStorage.RESERVED_BYTES + 600L

        assertThat(repository.resumePendingDownloads()).isFalse()
        assertThat(started()).containsExactly("big")
        verify(exactly = 1) { notifications.cancel(any<Int>()) }
    }

    @Test
    fun `tracks that only fit one by one don't start together`() = runTest {
        track("first", "queued", error = "no_space", total = 600L)
        track("second", "queued", error = "no_space", total = 600L)
        track("next", "queued")
        free = DownloadStorage.RESERVED_BYTES + 1_000L

        assertThat(repository.resumePendingDownloads()).isTrue()
        assertThat(started()).containsExactly("first")

        // The first one is scheduled but has not claimed its room yet.
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(
            listOf(
                WorkInfo(
                    id = UUID.randomUUID(),
                    state = WorkInfo.State.ENQUEUED,
                    tags = setOf(CloudTrackDownloadWorker.TAG, CloudOfflineRepository.workName("first"))
                )
            )
        )
        assertThat(repository.resumePendingDownloads()).isTrue()
        assertThat(started()).containsExactly("first")
        verify(exactly = 0) { notifications.cancel(any<Int>()) }
    }

    /** The downloads that were handed to WorkManager so far. */
    private fun started(): List<String> {
        val requests = mutableListOf<List<WorkRequest>>()
        verify { workManager.enqueue(capture(requests)) }
        return requests.flatten().flatMap { it.tags }.mapNotNull(CloudOfflineRepository::downloadIdFromWorkName)
    }

    @Test
    fun `trying a failed download again continues its part`() = runTest {
        val failed = track("track", "failed", error = "connection")
        val directory = File(filesDir, "cloud_downloads").apply { mkdirs() }
        PartialDownload(directory, "track.old").run {
            startOver(PartialDownload.Origin("original", "\"etag\"", 1_000L, "audio/flac"))
            append().use { it.write(ByteArray(400)) }
        }

        repository.retry(failed.sourceUri)

        val retried = rows.getValue(failed.sourceUri)
        assertThat(retried.attemptId).isNotEqualTo("old")
        assertThat(retried.state).isEqualTo("queued")
        assertThat(retried.errorCode).isNull()
        assertThat(retried.bytesDownloaded).isEqualTo(400L)
        assertThat(PartialDownload(directory, "track.${retried.attemptId}").origin()?.totalBytes).isEqualTo(1_000L)
        assertThat(directory.list()!!.none { it.startsWith("track.old") }).isTrue()
    }
}
