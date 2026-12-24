package com.pixel.player.data.worker

import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkInfo
import androidx.work.WorkManager
import kotlinx.coroutines.flow.first

/**
 * Makes sure a job called [uniqueName] starts after this call, to work off something stored before
 * it. A job that hasn't started yet does. A running one may have looked for the last time already,
 * so [request] follows it.
 */
internal suspend fun WorkManager.enqueueUniqueAfterRunning(uniqueName: String, request: OneTimeWorkRequest) {
    val isWaiting = getWorkInfosForUniqueWorkFlow(uniqueName).first()
        .any { it.state == WorkInfo.State.ENQUEUED || it.state == WorkInfo.State.BLOCKED }
    if (!isWaiting) enqueueUniqueWork(uniqueName, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
}
