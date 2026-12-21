package com.lostf1sh.pixelplayeross.data.worker

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

class SyncWorkerSkippingFailuresTest {

    @Test
    fun `one failing item is skipped and the rest still process in order`() = runTest {
        val failures = mutableListOf<Pair<Int, String?>>()

        val results = mapConcurrentlySkippingFailures(
            items = listOf(1, 2, 3, 4),
            concurrencyLimit = 2,
            onFailure = { item, error -> failures += item to error.message }
        ) { item ->
            if (item == 3) throw IllegalStateException("corrupt file")
            item * 10
        }

        assertEquals(listOf(10, 20, 40), results)
        assertEquals(listOf(3 to "corrupt file"), failures)
    }

    @Test
    fun `all items failing yields an empty result instead of throwing`() = runTest {
        var failureCount = 0

        val results = mapConcurrentlySkippingFailures(
            items = listOf("a", "b"),
            concurrencyLimit = 4,
            onFailure = { _, _ -> failureCount++ }
        ) { throw SecurityException("permission denied") }

        assertEquals(emptyList<String>(), results)
        assertEquals(2, failureCount)
    }

    @Test
    fun `cancellation propagates instead of being treated as an item failure`() {
        var failureCount = 0

        assertThrows(CancellationException::class.java) {
            runBlocking {
                mapConcurrentlySkippingFailures(
                    items = listOf(1),
                    concurrencyLimit = 1,
                    onFailure = { _, _ -> failureCount++ }
                ) { throw CancellationException("sync replaced") }
            }
        }
        assertEquals(0, failureCount)
    }

    @Test
    fun `a scan that skipped songs never commits a rebuild`() {
        // REBUILD replaces the stored library with the scan result, so committing a
        // partial scan would delete the skipped songs instead of preserving them.
        assertFalse(canCommitLocalScan(rebuild = true, skippedCount = 1))
        assertTrue(canCommitLocalScan(rebuild = true, skippedCount = 0))
        // Incremental scans may still upsert what read cleanly.
        assertTrue(canCommitLocalScan(rebuild = false, skippedCount = 3))
    }

    @Test
    fun `a rebuild that keeps skipping songs stops retrying`() {
        // A permanently unreadable row must not keep a REBUILD retrying forever.
        assertTrue(shouldRetryPartialRebuild(runAttemptCount = 0, maxRetries = 3))
        assertTrue(shouldRetryPartialRebuild(runAttemptCount = 2, maxRetries = 3))
        assertFalse(shouldRetryPartialRebuild(runAttemptCount = 3, maxRetries = 3))
    }

    @Test
    fun `the sync watermark only advances after a complete scan`() {
        assertTrue(shouldAdvanceSyncWatermark(skippedCount = 0))
        assertFalse(shouldAdvanceSyncWatermark(skippedCount = 1))
    }

    @Test
    fun `consecutive partial scans eventually advance the watermark to prevent infinite full rescans`() {
        assertFalse(shouldAdvanceSyncWatermark(skippedCount = 1, consecutivePartialScans = 1, maxPartialDeferrals = 3))
        assertFalse(shouldAdvanceSyncWatermark(skippedCount = 1, consecutivePartialScans = 2, maxPartialDeferrals = 3))
        assertTrue(shouldAdvanceSyncWatermark(skippedCount = 1, consecutivePartialScans = 3, maxPartialDeferrals = 3))
    }
}
