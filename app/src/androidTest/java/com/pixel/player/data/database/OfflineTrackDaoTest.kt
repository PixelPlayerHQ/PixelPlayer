package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class OfflineTrackDaoTest {
    private lateinit var database: PixelPlayerDatabase
    private lateinit var dao: OfflineTrackDao

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            PixelPlayerDatabase::class.java
        ).build()
        dao = database.offlineTrackDao()
    }

    @After
    fun tearDown() = database.close()

    private fun track(id: String, state: String, createdAt: Long, updatedAt: Long = 0L, error: String? = null) =
        OfflineTrackEntity(
            downloadId = id,
            attemptId = "attempt",
            songId = id,
            sourceUri = "navidrome://$id",
            provider = "navidrome",
            title = id,
            mimeType = null,
            localPath = null,
            state = state,
            createdAt = createdAt,
            updatedAt = updatedAt,
            errorCode = error
        )

    @Test
    fun progressLeavesTheOrderOfTheListAlone() = runBlocking {
        dao.upsertAll(
            listOf(
                track("waiting-late", "queued", createdAt = 9),
                track("waiting-b", "queued", createdAt = 3),
                track("waiting-a", "queued", createdAt = 3),
                track("running-second", "downloading", createdAt = 2),
                track("running-first", "downloading", createdAt = 1),
                track("finished-old", "complete", createdAt = 0, updatedAt = 10),
                track("finished-new", "complete", createdAt = 0, updatedAt = 20)
            )
        )
        val expected = listOf(
            "running-first", "running-second", "waiting-a", "waiting-b", "waiting-late", "finished-new", "finished-old"
        )
        assertThat(dao.observeAll().first().map { it.downloadId }).isEqualTo(expected)

        dao.updateState("running-second", "attempt", "downloading", 1L, 2L, null, null, updatedAt = 99L)

        assertThat(dao.observeAll().first().map { it.downloadId }).isEqualTo(expected)
        assertThat(dao.getQueuedDownloads(2).map { it.downloadId }).containsExactly("waiting-a", "waiting-b").inOrder()
    }

    @Test
    fun aMovedFileIsOnlyNamedByTheDownloadItBelongsTo() = runBlocking {
        dao.upsert(track("moved", "complete", createdAt = 1).copy(localPath = "/old/song.flac"))

        assertThat(dao.updateLocalPath("moved", "/other/song.flac", "/new/song.flac")).isEqualTo(0)
        assertThat(dao.updateLocalPath("moved", "/old/song.flac", "/new/song.flac")).isEqualTo(1)

        assertThat(dao.getComplete().single().localPath).isEqualTo("/new/song.flac")
    }

    @Test
    fun aMissingFileOnlyDropsTheDownloadThatStillNamesIt() = runBlocking {
        dao.upsert(track("moved", "complete", createdAt = 1).copy(localPath = "/card/song.flac"))

        assertThat(dao.deleteMissing("moved", "attempt", "/internal/song.flac")).isEqualTo(0)
        assertThat(dao.deleteMissing("moved", "older attempt", "/card/song.flac")).isEqualTo(0)
        assertThat(dao.getComplete()).hasSize(1)

        assertThat(dao.deleteMissing("moved", "attempt", "/card/song.flac")).isEqualTo(1)
        assertThat(dao.getComplete()).isEmpty()
    }

    @Test
    fun cancellingTheQueueOnlyDropsWhatStillWaits() = runBlocking {
        dao.upsertAll(listOf(track("waiting", "queued", createdAt = 1), track("running", "downloading", createdAt = 2)))

        dao.deleteQueued(listOf("navidrome://waiting", "navidrome://running"))

        assertThat(dao.observeAll().first().map { it.downloadId }).containsExactly("running")
        Unit
    }

    @Test
    fun onlyWaitingTracksAreFoundByTheirErrorInQueueOrder() = runBlocking {
        dao.upsertAll(
            listOf(
                track("full-late", "queued", createdAt = 4, error = "no_space"),
                track("full", "queued", createdAt = 1, error = "no_space"),
                track("lost", "queued", createdAt = 2, error = "connection"),
                track("failed", "failed", createdAt = 3, error = "no_space")
            )
        )

        assertThat(dao.getQueuedWithError("no_space").map { it.downloadId })
            .containsExactly("full", "full-late").inOrder()
    }
}
