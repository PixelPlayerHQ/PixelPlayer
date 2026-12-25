package com.pixel.player.data.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.Operation
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.SettableFuture
import com.pixel.player.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class SyncManagerSchedulingTest {

    private val refresh = mockk<OneTimeWorkRequest> { every { id } returns UUID.randomUUID() }
    private val fullScan = mockk<OneTimeWorkRequest> { every { id } returns UUID.randomUUID() }
    private val enqueued = CopyOnWriteArrayList<OneTimeWorkRequest>()
    private val workManager = mockk<WorkManager>()
    private val preferences = mockk<UserPreferencesRepository> {
        coEvery { getLastSyncTimestamp() } returns 1L
    }

    @BeforeEach
    fun setUp() {
        mockkObject(WorkManager.Companion, SyncWorker.Companion)
        every { WorkManager.getInstance(any()) } returns workManager
        every { SyncWorker.incrementalSyncWork(any(), any(), any()) } returns refresh
        every { SyncWorker.fullSyncWork(any()) } returns fullScan
        every { workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>()) } answers {
            enqueued += thirdArg<OneTimeWorkRequest>()
            mockk<Operation> { every { result } returns Futures.immediateFuture(Operation.SUCCESS) }
        }
    }

    @AfterEach
    fun tearDown() {
        unmockkObject(WorkManager.Companion, SyncWorker.Companion)
    }

    @Test
    fun `a full rescan requested while a refresh looks at the pending work is not replaced by it`() {
        val pendingWork = SettableFuture.create<List<WorkInfo>>()
        every { workManager.getWorkInfosForUniqueWork(any()) } returns pendingWork
        val manager = SyncManager(mockk(), preferences, mockk(relaxed = true), mockk(relaxed = true))

        manager.incrementalSync()
        verify(timeout = 5_000) { workManager.getWorkInfosForUniqueWork(any()) }
        manager.fullSync()
        // Time for a full rescan that doesn't wait for the refresh to be stored first.
        Thread.sleep(200)
        pendingWork.set(emptyList())

        verify(timeout = 5_000, exactly = 2) {
            workManager.enqueueUniqueWork(any(), any<ExistingWorkPolicy>(), any<OneTimeWorkRequest>())
        }
        assertEquals(listOf(refresh, fullScan), enqueued.toList())
    }
}
