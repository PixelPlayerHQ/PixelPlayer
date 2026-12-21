package com.lostf1sh.pixelplayeross.data.keepplaying

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class SingleFlightTest {

    @Test
    fun `a second launch while one runs is dropped`() = runTest {
        val flight = SingleFlight()
        val release = CompletableDeferred<Unit>()
        var runs = 0

        assertThat(flight.launch(this) { runs++; release.await() }).isTrue()
        assertThat(flight.launch(this) { runs++ }).isFalse()
        advanceUntilIdle()
        assertThat(flight.isRunning).isTrue()
        assertThat(runs).isEqualTo(1)

        release.complete(Unit)
        advanceUntilIdle()

        assertThat(flight.isRunning).isFalse()
        assertThat(flight.launch(this) { runs++ }).isTrue()
        advanceUntilIdle()
        assertThat(runs).isEqualTo(2)
    }

    @Test
    fun `cancel frees the guard`() = runTest {
        val flight = SingleFlight()
        flight.launch(this) { CompletableDeferred<Unit>().await() }

        flight.cancel()

        assertThat(flight.isRunning).isFalse()
        assertThat(flight.launch(this) {}).isTrue()
        advanceUntilIdle()
    }
}
