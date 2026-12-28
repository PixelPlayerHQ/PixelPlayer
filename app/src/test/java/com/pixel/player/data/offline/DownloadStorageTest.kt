package com.pixel.player.data.offline

import com.google.common.truth.Truth.assertThat
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class DownloadStorageTest {
    private var free = DownloadStorage.RESERVED_BYTES + 1_000L
    private val storage = DownloadStorage { free }
    private val directory = File("internal")

    @Test
    fun `a download has to fit next to what the others still have to write`() {
        assertThat(storage.claim("a", 700L, directory)).isTrue()
        assertThat(storage.claim("b", 400L, directory)).isFalse()
        assertThat(storage.claim("c", 300L, directory)).isTrue()

        storage.release("a")

        assertThat(storage.claim("b", 400L, directory)).isTrue()
    }

    @Test
    fun `a running download needs less with every byte it writes`() {
        assertThat(storage.claim("a", 1_000L, directory)).isTrue()
        free -= 600L

        assertThat(storage.claim("a", 400L, directory)).isTrue()
        assertThat(storage.hasRoomFor(1L, directory)).isFalse()
    }

    @Test
    fun `downloads to another volume don't take room from this one`() {
        assertThat(storage.claim("a", 1_000L, File("card"))).isTrue()

        assertThat(storage.claim("b", 1_000L, directory)).isTrue()
        assertThat(storage.hasRoomFor(1L, directory)).isFalse()
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `a resumed run waits until the paused one has let go of its track`() = runTest {
        val pausedRunEnds = CompletableDeferred<Unit>()
        val steps = mutableListOf<String>()
        launch { storage.withTrack("a") { pausedRunEnds.await(); steps += "paused run" } }
        runCurrent()
        launch { storage.withTrack("a") { steps += "resumed run" } }
        launch { storage.withTrack("b") { steps += "other track" } }
        runCurrent()
        assertThat(steps).containsExactly("other track")

        pausedRunEnds.complete(Unit)
        runCurrent()

        assertThat(steps).containsExactly("other track", "paused run", "resumed run").inOrder()
    }
}
