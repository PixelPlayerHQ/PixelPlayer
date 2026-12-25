package com.pixel.player.utils

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class SharedWorkTest {

    @Test
    fun `a cancelled caller leaves the run to the others`() = runTest {
        val shared = SharedWork<String, String>(backgroundScope)
        val gate = CompletableDeferred<String>()

        val first = async { shared.await("cover") { gate.await() } }
        val second = async { shared.await("cover") { gate.await() } }
        runCurrent()
        first.cancelAndJoin()
        gate.complete("colors")

        assertEquals("colors", second.await())
    }

    @Test
    fun `the run stops with its last caller`() = runTest {
        val shared = SharedWork<String, Nothing>(backgroundScope)
        var stopped = false

        val callers = List(2) {
            launch {
                shared.await("cover") {
                    try {
                        awaitCancellation()
                    } finally {
                        stopped = true
                    }
                }
            }
        }
        runCurrent()
        callers[0].cancelAndJoin()
        runCurrent()
        assertFalse(stopped)

        callers[1].cancelAndJoin()
        runCurrent()
        assertTrue(stopped)
    }

    @Test
    fun `callers of a retired run get the result of a new one`() = runTest {
        val shared = SharedWork<String, String>(backgroundScope)
        val gate = CompletableDeferred<Unit>()
        var image = "old"
        val cached = mutableListOf<String>()

        val caller = async {
            shared.await("cover") { isRetired ->
                val read = image
                gate.await()
                if (!isRetired()) cached += read
                read
            }
        }
        runCurrent()
        image = "new"
        shared.retire { it == "cover" }
        gate.complete(Unit)

        assertEquals("new", caller.await())
        assertEquals(listOf("new"), cached)
    }
}
