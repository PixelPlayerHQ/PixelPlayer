package com.pixel.player.data.offline

import android.app.NotificationManager
import android.content.Context
import android.net.Uri
import androidx.work.WorkManager
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.OfflineFileOwner
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import java.io.File
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

/** Finished downloads that are moved to a card, and what becomes of them when the card is taken out. */
class DownloadMoverTest {
    @TempDir
    lateinit var filesDir: File

    private val rows = LinkedHashMap<String, OfflineTrackEntity>()
    private val dao = mockk<OfflineTrackDao>(relaxed = true) {
        every { observeAll() } answers { flowOf(rows.values.toList()) }
        coEvery { getDownloading() } returns emptyList()
        coEvery { getQueuedWithError(any()) } returns emptyList()
        coEvery { getQueuedDownloads(any()) } returns emptyList()
        coEvery { getComplete() } coAnswers { rows.values.filter { it.state == "complete" } }
        coEvery { getByDownloadId(any()) } coAnswers { rows.values.firstOrNull { it.downloadId == firstArg<String>() } }
        coEvery { getBySourceUri(any()) } coAnswers { rows[firstArg()] }
        coEvery { getBySourceUris(any()) } coAnswers { firstArg<List<String>>().mapNotNull(rows::get) }
        coEvery { deleteMissing(any(), any(), any()) } coAnswers {
            val row = rows.values.firstOrNull {
                it.downloadId == firstArg<String>() && it.attemptId == secondArg<String>() && it.localPath == thirdArg<String?>()
            }
            if (row == null) 0 else 1.also { rows.remove(row.sourceUri) }
        }
        coEvery { getFileOwners() } coAnswers {
            rows.values.map { OfflineFileOwner(it.downloadId, it.attemptId, it.state, it.localPath) }
        }
        coEvery { updateLocalPath(any(), any(), any()) } coAnswers {
            val row = rows.values.firstOrNull { it.downloadId == firstArg<String>() && it.localPath == secondArg<String>() }
            row?.let { rows[it.sourceUri] = it.copy(localPath = thirdArg()) }
            if (row == null) 0 else 1
        }
    }
    private val device = DownloadTestStorage { filesDir }
    private val phone get() = File(filesDir, "cloud_downloads").apply { mkdirs() }
    private val card by lazy { DownloadVolume("CARD", "SD card", File(filesDir, "card/cloud_downloads").apply { mkdirs() }) }
    private var freeBytes: (File) -> Long = { Long.MAX_VALUE }
    private val storage = DownloadStorage { freeBytes(it) }
    private val workManager = mockk<WorkManager> { every { getWorkInfosByTagFlow(any()) } returns flowOf(emptyList()) }
    private val repository by lazy {
        CloudOfflineRepository(
            context = mockk<Context> { every { getSystemService(NotificationManager::class.java) } returns mockk(relaxed = true) },
            dao = dao,
            workManager = { workManager },
            navidromeAccountStore = { error("not needed") },
            youTubeLibrary = { error("not needed") },
            preferences = device.preferences,
            locations = device.locations,
            storage = storage,
            appScope = CoroutineScope(Dispatchers.IO)
        )
    }
    private val mover by lazy {
        DownloadMover(dao, device.locations, storage, repository, workManager = { error("not needed") })
    }

    private fun finished(id: String, directory: File = phone, bytes: Int = 600 * 1024): ByteArray {
        val content = Random(id.hashCode()).nextBytes(bytes)
        val file = File(directory, "$id.attempt.flac").apply { writeBytes(content) }
        rows["jellyfin://$id"] = OfflineTrackEntity(
            downloadId = id,
            attemptId = "attempt",
            songId = id,
            sourceUri = "jellyfin://$id",
            provider = "jellyfin",
            title = id,
            mimeType = null,
            localPath = file.path,
            state = "complete",
            createdAt = 0L,
            updatedAt = 0L
        )
        return content
    }

    private fun fileOf(id: String) = File(rows.getValue("jellyfin://$id").localPath!!)

    private fun chooseCard() = runBlocking {
        if (card !in device.volumes) device.volumes += card
        device.preferences.setVolumeId(card.id)
    }

    @Test
    fun `downloads are moved to the card and back`() = runBlocking {
        val first = finished("first")
        val second = finished("second")
        chooseCard()
        var last = DownloadMoveProgress()

        assertThat(mover.moveAll { last = it }).isEqualTo(DownloadMoveResult.FINISHED)

        assertThat(last.movedFiles).isEqualTo(2)
        assertThat(last.fraction).isEqualTo(1f)
        assertThat(fileOf("first").parentFile).isEqualTo(card.directory)
        assertThat(fileOf("first").readBytes().contentEquals(first)).isTrue()
        assertThat(fileOf("second").readBytes().contentEquals(second)).isTrue()
        assertThat(phone.list()!!.toList()).isEmpty()

        device.preferences.setVolumeId(null)
        assertThat(mover.moveAll { }).isEqualTo(DownloadMoveResult.FINISHED)

        assertThat(fileOf("first").parentFile).isEqualTo(phone)
        assertThat(card.directory.list()!!.toList()).isEmpty()
    }

    @Test
    fun `a move that is stopped loses nothing and the next one does the rest`() = runBlocking {
        finished("first")
        val second = finished("second")
        chooseCard()

        val stopped = runCatching {
            mover.moveAll { progress ->
                val isInSecondFile = progress.movedFiles == 1 && progress.movedBytes > 700 * 1024
                if (isInSecondFile) throw CancellationException("stopped")
            }
        }

        assertThat(stopped.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
        assertThat(fileOf("first").parentFile).isEqualTo(card.directory)
        assertThat(fileOf("second").parentFile).isEqualTo(phone)
        assertThat(fileOf("second").readBytes().contentEquals(second)).isTrue()
        assertThat(card.directory.list()!!.toList()).containsExactly("first.attempt.flac")

        assertThat(mover.moveAll { }).isEqualTo(DownloadMoveResult.FINISHED)
        assertThat(fileOf("second").parentFile).isEqualTo(card.directory)
        assertThat(fileOf("second").readBytes().contentEquals(second)).isTrue()
    }

    @Test
    fun `what a killed move leaves behind is cleaned up without touching the file in use`() = runBlocking {
        chooseCard()
        // Killed while copying, before the row named the copy, and before the original was deleted.
        val copying = finished("copying")
        File(card.directory, "copying.attempt.flac.moving").writeBytes(ByteArray(10))
        val copied = finished("copied")
        File(card.directory, "copied.attempt.flac").writeBytes(copied)
        val moved = finished("moved", card.directory)
        File(phone, "moved.attempt.flac").writeBytes(moved)

        repository.resumePendingDownloads()

        assertThat(phone.list()!!.toList()).containsExactly("copying.attempt.flac", "copied.attempt.flac")
        assertThat(card.directory.list()!!.toList()).containsExactly("moved.attempt.flac")
        assertThat(fileOf("copying").readBytes().contentEquals(copying)).isTrue()
        assertThat(fileOf("copied").readBytes().contentEquals(copied)).isTrue()
        assertThat(fileOf("moved").readBytes().contentEquals(moved)).isTrue()
    }

    @Test
    fun `a cleanup during a move leaves the copy alone`() = runBlocking {
        finished("song")
        chooseCard()

        val result = mover.moveAll { if (it.movedBytes > 0L) repository.resumePendingDownloads() }

        assertThat(result).isEqualTo(DownloadMoveResult.FINISHED)
        assertThat(fileOf("song").isFile).isTrue()
        assertThat(fileOf("song").parentFile).isEqualTo(card.directory)
    }

    @Test
    fun `a card taken out during a move ends it with the originals in place`() = runBlocking {
        val song = finished("song")
        chooseCard()

        val result = mover.moveAll {
            if (it.movedBytes > 0L) {
                device.volumes.clear()
                card.directory.deleteRecursively()
            }
        }

        assertThat(result).isEqualTo(DownloadMoveResult.LOCATION_UNAVAILABLE)
        assertThat(fileOf("song").readBytes().contentEquals(song)).isTrue()
    }

    @Test
    fun `a card without room takes nothing`() = runBlocking {
        val song = finished("song")
        chooseCard()
        freeBytes = { if (it == card.directory) DownloadStorage.RESERVED_BYTES + 1L else Long.MAX_VALUE }

        assertThat(mover.moveAll { }).isEqualTo(DownloadMoveResult.NO_SPACE)

        assertThat(fileOf("song").readBytes().contentEquals(song)).isTrue()
        assertThat(card.directory.list()!!.toList()).isEmpty()
    }

    @Test
    fun `a download that is removed while it is copied leaves no copy`() = runBlocking {
        finished("song")
        chooseCard()

        mover.moveAll { if (it.movedBytes > 0L) rows.clear() }

        assertThat(card.directory.list()!!.toList()).isEmpty()
    }

    @Test
    fun `a download on a card that was taken out is streamed, kept and played again when the card returns`() = runBlocking {
        mockkStatic(Uri::class)
        try {
            val localUri = mockk<Uri>()
            every { Uri.fromFile(any()) } returns localUri
            finished("song", card.directory)
            device.volumes += card
            assertThat(repository.resolveLocalUri("jellyfin://song")).isSameInstanceAs(localUri)
            assertThat(repository.downloadedAmong(listOf("jellyfin://song"))).containsExactly("jellyfin://song")

            device.volumes.clear()
            val elsewhere = File(filesDir, "taken_out")
            check(card.directory.renameTo(elsewhere))

            assertThat(repository.resolveLocalUri("jellyfin://song")).isNull()
            repository.resumePendingDownloads()
            assertThat(rows).hasSize(1)
            assertThat(repository.observeAll().first().single().isAvailable).isFalse()
            assertThat(repository.downloadedAmong(listOf("jellyfin://song"))).isEmpty()

            check(elsewhere.renameTo(card.directory))
            device.volumes += card
            assertThat(repository.resolveLocalUri("jellyfin://song")).isSameInstanceAs(localUri)
        } finally {
            unmockkStatic(Uri::class)
        }
    }

    @Test
    fun `playback that read the old path of a download just moved to a card keeps it when the card is out`() = runBlocking {
        val content = finished("song")
        chooseCard()
        val takenOut = File(filesDir, "taken_out")
        var isFirstRead = true
        coEvery { dao.getBySourceUri("jellyfin://song") } coAnswers {
            val row = rows["jellyfin://song"]
            if (isFirstRead) {
                isFirstRead = false
                mover.moveAll { }
                device.volumes.clear()
                check(card.directory.renameTo(takenOut))
            }
            row
        }

        assertThat(repository.resolveLocalUri("jellyfin://song")).isNull()

        assertThat(fileOf("song").parentFile).isEqualTo(card.directory)
        check(takenOut.renameTo(card.directory))
        device.volumes += card
        repository.resumePendingDownloads()
        assertThat(fileOf("song").readBytes().contentEquals(content)).isTrue()
    }

    @Test
    fun `an empty file on the card doesn't cost the original that a killed move left`() = runBlocking {
        val content = finished("song")
        val original = fileOf("song")
        val empty = File(card.directory, original.name).apply { createNewFile() }
        device.volumes += card
        rows["jellyfin://song"] = rows.getValue("jellyfin://song").copy(localPath = empty.path)

        repository.resumePendingDownloads()

        assertThat(original.readBytes().contentEquals(content)).isTrue()
    }

    @Test
    fun `a file that was deleted from a connected volume loses its record`() = runBlocking {
        finished("song", card.directory)
        device.volumes += card
        fileOf("song").delete()

        assertThat(repository.resolveLocalUri("jellyfin://song")).isNull()

        assertThat(rows).isEmpty()
    }
}
