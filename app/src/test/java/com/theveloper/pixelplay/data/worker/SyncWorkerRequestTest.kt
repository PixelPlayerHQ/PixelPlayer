package com.theveloper.pixelplay.data.worker

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class SyncWorkerRequestTest {

    @Test
    fun `startup sync request runs maintenance`() {
        val request = SyncWorker.startUpSyncWork()

        assertEquals(SyncMode.INCREMENTAL.name, request.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertTrue(request.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, false))
    }

    @Test
    fun `default incremental sync request runs maintenance`() {
        val request = SyncWorker.incrementalSyncWork()

        assertEquals(SyncMode.INCREMENTAL.name, request.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertTrue(request.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, false))
    }

    @Test
    fun `incremental sync request can skip maintenance`() {
        val request = SyncWorker.incrementalSyncWork(runMaintenance = false)

        assertEquals(SyncMode.INCREMENTAL.name, request.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertFalse(request.workSpec.input.getBoolean(SyncWorker.INPUT_FORCE_METADATA, false))
        assertFalse(request.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, true))
    }

    @Test
    fun `full sync and rebuild requests run maintenance`() {
        val fullRequest = SyncWorker.fullSyncWork()
        val rebuildRequest = SyncWorker.rebuildDatabaseWork()

        assertEquals(SyncMode.FULL.name, fullRequest.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertTrue(fullRequest.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, false))

        assertEquals(SyncMode.REBUILD.name, rebuildRequest.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertTrue(rebuildRequest.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, false))
    }

    @Test
    fun `folder incremental sync request carries userInitiated and targetFolderPath`() {
        val request = SyncWorker.incrementalSyncWork(
            runMaintenance = false,
            userInitiated = true,
            targetFolderPath = "/storage/emulated/0/Music/Rock"
        )

        assertEquals(SyncMode.INCREMENTAL.name, request.workSpec.input.getString(SyncWorker.INPUT_SYNC_MODE))
        assertFalse(request.workSpec.input.getBoolean(SyncWorker.INPUT_RUN_MAINTENANCE, true))
        assertTrue(request.workSpec.input.getBoolean(SyncWorker.INPUT_USER_INITIATED, false))
        assertEquals(
            "/storage/emulated/0/Music/Rock",
            request.workSpec.input.getString(SyncWorker.INPUT_TARGET_FOLDER_PATH)
        )
    }

    @Test
    fun `user initiated sync is never deferred during active playback`() {
        assertFalse(
            shouldDeferSyncForActivePlayback(
                syncMode = SyncMode.INCREMENTAL,
                userInitiated = true,
                isPlaybackActive = true,
                runAttemptCount = 0
            )
        )
    }

    @Test
    fun `background incremental sync defers during active playback until retry limit`() {
        assertTrue(
            shouldDeferSyncForActivePlayback(
                syncMode = SyncMode.INCREMENTAL,
                userInitiated = false,
                isPlaybackActive = true,
                runAttemptCount = 0
            )
        )
        assertFalse(
            shouldDeferSyncForActivePlayback(
                syncMode = SyncMode.INCREMENTAL,
                userInitiated = false,
                isPlaybackActive = false,
                runAttemptCount = 0
            )
        )
        assertFalse(
            shouldDeferSyncForActivePlayback(
                syncMode = SyncMode.INCREMENTAL,
                userInitiated = false,
                isPlaybackActive = true,
                runAttemptCount = SyncWorker.MAX_PLAYBACK_DEFERRALS
            )
        )
        assertFalse(
            shouldDeferSyncForActivePlayback(
                syncMode = SyncMode.FULL,
                userInitiated = false,
                isPlaybackActive = true,
                runAttemptCount = 0
            )
        )
    }
}
