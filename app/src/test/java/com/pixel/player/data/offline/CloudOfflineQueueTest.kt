package com.pixel.player.data.offline

import android.app.NotificationManager
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.work.Constraints
import androidx.work.NetworkType
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkRequest
import com.google.common.truth.Truth.assertThat
import com.google.common.util.concurrent.Futures
import com.pixel.player.data.database.OfflineFileOwner
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.worker.CloudTrackDownloadWorker
import com.pixel.player.data.youtube.YouTubeLibrary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkConstructor
import io.mockk.unmockkConstructor
import io.mockk.verify
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class CloudOfflineQueueTest {
    @TempDir
    lateinit var filesDir: File

    private var free = DownloadStorage.RESERVED_BYTES
    private val rows = LinkedHashMap<String, OfflineTrackEntity>()
    private val dao = mockk<OfflineTrackDao>(relaxed = true) {
        coEvery { getBySourceUri(any()) } coAnswers { rows[firstArg()] }
        coEvery { upsert(any()) } coAnswers { rows[firstArg<OfflineTrackEntity>().sourceUri] = firstArg() }
        every { observeAll() } answers { flowOf(rows.values.toList()) }
        coEvery { getDownloading() } coAnswers { rows.values.filter { it.state == "downloading" } }
        coEvery { getFailed() } coAnswers { rows.values.filter { it.state == "failed" } }
        coEvery { getFileOwners() } coAnswers {
            rows.values.map { OfflineFileOwner(it.downloadId, it.attemptId, it.state, it.localPath) }
        }
        coEvery { getBySourceUris(any()) } coAnswers { firstArg<List<String>>().mapNotNull(rows::get) }
        coEvery { upsertAll(any()) } coAnswers {
            firstArg<List<OfflineTrackEntity>>().forEach { rows[it.sourceUri] = it }
        }
        coEvery { deleteBySourceUris(any()) } coAnswers { rows.keys.removeAll(firstArg<List<String>>().toSet()) }
        coEvery { deleteQueued(any()) } coAnswers {
            firstArg<List<String>>().forEach { uri -> if (rows[uri]?.state == "queued") rows.remove(uri) }
        }
        coEvery { requeueDownloading(any(), any(), any()) } coAnswers {
            val row = rows.values.single { it.downloadId == firstArg<String>() }
            rows[row.sourceUri] = row.copy(state = "queued", errorCode = null)
        }
        coEvery { getQueuedDownloads(any()) } coAnswers { rows.values.filter { it.state == "queued" } }
        coEvery { getQueuedWithError(any()) } coAnswers {
            rows.values.filter { it.state == "queued" && it.errorCode == firstArg<String>() }
        }
    }
    private val done = mockk<Operation> { every { result } returns Futures.immediateFuture(Operation.SUCCESS) }
    private val workManager = mockk<WorkManager> {
        every { getWorkInfosByTagFlow(any()) } returns flowOf(emptyList())
        every { enqueue(any<List<WorkRequest>>()) } returns done
        every { cancelAllWorkByTag(any()) } returns done
        every { enqueueUniqueWork(any<String>(), any(), any<androidx.work.OneTimeWorkRequest>()) } returns done
    }
    private val notifications = mockk<NotificationManager>(relaxed = true)
    private val device = DownloadTestStorage { filesDir }

    @BeforeEach
    fun fakeNetworkRequests() {
        mockkConstructor(NetworkRequest.Builder::class)
        every { anyConstructed<NetworkRequest.Builder>().removeCapability(any()) } answers { self as NetworkRequest.Builder }
        every { anyConstructed<NetworkRequest.Builder>().build() } returns mockk()
    }

    @AfterEach
    fun realNetworkRequests() = unmockkConstructor(NetworkRequest.Builder::class)

    private val youTubeLibrary = mockk<YouTubeLibrary>()

    /** A new one is what the app has after a restart. */
    private fun repository() = CloudOfflineRepository(
        context = mockk<Context> {
            every { getSystemService(NotificationManager::class.java) } returns notifications
        },
        dao = dao,
        workManager = { workManager },
        navidromeAccountStore = { error("not needed") },
        youTubeLibrary = { youTubeLibrary },
        preferences = device.preferences,
        locations = device.locations,
        storage = DownloadStorage { free },
        appScope = appScope
    )

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val repository by lazy { repository() }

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

    private fun songs(vararg ids: String) =
        ids.map { Song.emptySong().copy(id = it, title = it, contentUriString = "navidrome://$it") }

    @Test
    fun `downloading a song from YouTube Music takes it into the library first`() = runTest {
        val songs = songs("server") + Song.emptySong().copy(id = "yt", contentUriString = "youtube://dQw4w9WgXcQ")
        coEvery { youTubeLibrary.save(songs) } coAnswers { assertThat(rows).isEmpty() }

        assertThat(repository.enqueueAll(songs)).isEqualTo(2)

        coVerify(exactly = 1) { youTubeLibrary.save(songs) }
        assertThat(rows.getValue("youtube://dQw4w9WgXcQ").provider).isEqualTo("youtube")
    }

    @Test
    fun `a paused queue stays paused after a restart and takes new downloads without starting them`() = runTest {
        track("waiting", "queued")
        track("running", "downloading", bytes = 400L)

        repository.pauseAll()

        verify(exactly = 1) { workManager.cancelAllWorkByTag(CloudTrackDownloadWorker.TAG) }
        assertThat(rows.getValue("navidrome://running").state).isEqualTo("queued")
        assertThat(rows.getValue("navidrome://running").bytesDownloaded).isEqualTo(400L)

        val restarted = repository()
        assertThat(restarted.isPaused.first()).isTrue()
        assertThat(restarted.enqueueAll(songs("new"))).isEqualTo(1)
        assertThat(restarted.resumePendingDownloads()).isFalse()

        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }
        val shown = restarted.observeAll().first()
        assertThat(shown.map { it.downloadId }).hasSize(3)
        assertThat(shown.all { it.isPaused }).isTrue()
    }

    @Test
    fun `resuming starts what was paused`() = runTest {
        track("first", "queued")
        track("second", "queued")
        repository.pauseAll()

        repository.resumeAll()

        assertThat(repository.isPaused.first()).isFalse()
        assertThat(started()).containsExactly("first", "second")
    }

    @Test
    fun `retrying all failed downloads leaves the others alone and waits while paused`() = runTest {
        track("lost", "failed", error = "connection")
        track("refused", "failed", error = "access_denied")
        val waiting = track("waiting", "queued")
        repository.pauseAll()

        repository.retryAllFailed()

        assertThat(rows.values.map { it.state }.toSet()).containsExactly("queued")
        assertThat(rows.values.mapNotNull { it.errorCode }).isEmpty()
        assertThat(rows.getValue("navidrome://lost").attemptId).isNotEqualTo("old")
        assertThat(rows.getValue(waiting.sourceUri).attemptId).isEqualTo("old")
        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }
    }

    @Test
    fun `cancelling the queue keeps running, failed and finished downloads`() = runTest {
        track("waiting", "queued")
        track("running", "downloading")
        track("failed", "failed")
        track("finished", "complete")
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(
            listOf(
                WorkInfo(
                    id = UUID.randomUUID(),
                    state = WorkInfo.State.RUNNING,
                    tags = setOf(CloudTrackDownloadWorker.TAG, CloudOfflineRepository.workName("running"))
                )
            )
        )

        repository.cancelQueued()

        assertThat(rows.values.map { it.downloadId }).containsExactly("running", "failed", "finished")
        verify(exactly = 0) { workManager.cancelAllWorkByTag(any()) }
    }

    @Test
    fun `a download that starts while the queue is cancelled goes on`() = runTest {
        track("waiting", "queued")
        val starting = track("starting", "queued")
        every { dao.observeAll() } answers {
            val read = rows.values.toList()
            rows[starting.sourceUri] = starting.copy(state = "downloading")
            flowOf(read)
        }
        every { workManager.getWorkInfosByTagFlow(any()) } returns flowOf(
            listOf(
                WorkInfo(
                    id = UUID.randomUUID(),
                    state = WorkInfo.State.RUNNING,
                    tags = setOf(CloudTrackDownloadWorker.TAG, CloudOfflineRepository.workName("starting"))
                )
            )
        )

        repository.cancelQueued()

        assertThat(rows.values.map { it.downloadId }).containsExactly("starting")
        verify(exactly = 0) { workManager.cancelAllWorkByTag(any()) }
    }

    @Test
    fun `a download that waits for its server gets new work, but not while the queue is paused`() = runTest {
        repository.pauseAll()
        repository.scheduleAfterWait("track", "old", "navidrome://track", spentRuns = 0, waits = 1)
        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }

        repository.resumeAll()
        repository.scheduleAfterWait("track", "old", "navidrome://track", spentRuns = 0, waits = 1)

        assertThat(started()).containsExactly("track")
    }

    @Test
    fun `waits get longer up to about an hour`() {
        assertThat(CloudOfflineRepository.waitSeconds(0)).isEqualTo(0L)
        assertThat(CloudOfflineRepository.waitSeconds(1)).isEqualTo(30L)
        assertThat(CloudOfflineRepository.waitSeconds(3)).isEqualTo(120L)
        assertThat(CloudOfflineRepository.waitSeconds(1_000)).isEqualTo(CloudOfflineRepository.waitSeconds(8))
    }

    @Test
    fun `the queue waits for the chosen volume instead of filling the internal storage`() = runTest {
        track("waiting", "queued")
        free = Long.MAX_VALUE
        device.preferences.setVolumeId("CARD")

        assertThat(repository.resumePendingDownloads()).isTrue()
        verify(exactly = 0) { workManager.enqueue(any<List<WorkRequest>>()) }

        device.volumes += DownloadVolume("CARD", "SD card", File(filesDir, "card/cloud_downloads"))

        assertThat(repository.resumePendingDownloads()).isFalse()
        assertThat(started()).containsExactly("waiting")
    }

    @Test
    fun `work that waits for internet access is scheduled anew, running work is left alone`() = runTest {
        track("waiting", "queued")
        track("running", "downloading")
        fun work(id: String, state: WorkInfo.State) = WorkInfo(
            id = UUID.randomUUID(),
            state = state,
            tags = setOf(CloudTrackDownloadWorker.TAG, CloudOfflineRepository.workName(id)),
            constraints = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
        )
        val waiting = work("waiting", WorkInfo.State.ENQUEUED)
        val works = mutableListOf(waiting, work("running", WorkInfo.State.RUNNING))
        every { workManager.getWorkInfosByTagFlow(any()) } answers { flowOf(works.toList()) }
        every { workManager.cancelWorkById(any()) } answers {
            works.removeAll { it.id == firstArg<UUID>() }
            done
        }

        repository.resumePendingDownloads()

        verify(exactly = 1) { workManager.cancelWorkById(waiting.id) }
        verify(exactly = 1) { workManager.cancelWorkById(any()) }
        assertThat(started()).containsExactly("waiting")
    }

    @Test
    fun `downloads don't ask for internet access and may use a VPN`() {
        CloudOfflineRepository.onAnyNetwork()

        verify {
            anyConstructed<NetworkRequest.Builder>().removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        }
        verify(exactly = 0) { anyConstructed<NetworkRequest.Builder>().addCapability(any()) }
    }

    @Test
    fun `free space is that of the chosen volume`() = runTest {
        track("big", "queued", error = "no_space", total = 1_000L)
        val card = File(filesDir, "card/cloud_downloads")
        device.volumes += DownloadVolume("CARD", "SD card", card)
        val storage = DownloadStorage { directory -> if (directory == card) Long.MAX_VALUE else 0L }
        val repository = CloudOfflineRepository(
            context = mockk<Context> { every { getSystemService(NotificationManager::class.java) } returns notifications },
            dao = dao,
            workManager = { workManager },
            navidromeAccountStore = { error("not needed") },
            youTubeLibrary = { youTubeLibrary },
            preferences = device.preferences,
            locations = device.locations,
            storage = storage,
            appScope = appScope
        )
        assertThat(repository.resumePendingDownloads()).isTrue()

        repository.chooseLocation("CARD")

        assertThat(started()).containsExactly("big")
    }
}
