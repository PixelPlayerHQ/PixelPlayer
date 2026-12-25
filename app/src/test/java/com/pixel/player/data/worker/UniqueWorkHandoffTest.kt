package com.pixel.player.data.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class UniqueWorkHandoffTest {

    private val workManager = mockk<WorkManager>(relaxed = true)
    private val request = mockk<OneTimeWorkRequest>()

    private suspend fun enqueueNextTo(vararg states: WorkInfo.State) {
        every { workManager.getWorkInfosForUniqueWorkFlow(NAME) } returns
            flowOf(states.map { jobState -> mockk<WorkInfo> { every { state } returns jobState } })
        workManager.enqueueUniqueAfterRunning(NAME, request)
    }

    @Test
    fun `a job follows a running one, which may be done looking`() = runTest {
        enqueueNextTo(WorkInfo.State.RUNNING)

        verify { workManager.enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request) }
    }

    @Test
    fun `a job that has yet to start is enough`() = runTest {
        enqueueNextTo(WorkInfo.State.ENQUEUED)
        enqueueNextTo(WorkInfo.State.RUNNING, WorkInfo.State.BLOCKED)

        verify(exactly = 0) { workManager.enqueueUniqueWork(any(), any(), any<OneTimeWorkRequest>()) }
    }

    private companion object {
        const val NAME = "retry"
    }
}
