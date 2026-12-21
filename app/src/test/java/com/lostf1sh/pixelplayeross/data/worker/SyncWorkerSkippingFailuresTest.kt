package com.lostf1sh.pixelplayeross.data.worker

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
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
}
