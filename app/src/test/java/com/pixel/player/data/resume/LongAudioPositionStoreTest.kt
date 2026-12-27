package com.pixel.player.data.resume

import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class LongAudioPositionStoreTest {

    @TempDir
    lateinit var directory: File

    private val file get() = File(directory, "positions.json")

    @Test
    fun `beyond the cap the song played longest ago is dropped`() = runTest {
        val store = LongAudioPositionStore(file, maxEntries = 2)
        store.put(position("a", 40_000))
        store.put(position("b", 40_000))
        store.put(position("a", 50_000))
        store.put(position("c", 40_000))

        val reopened = LongAudioPositionStore(file, maxEntries = 2)

        assertThat(reopened.get("b")).isNull()
        assertThat(reopened.get("a")).isEqualTo(position("a", 50_000))
        assertThat(reopened.get("c")).isEqualTo(position("c", 40_000))
    }

    @Test
    fun `a forgotten song stays forgotten`() = runTest {
        val store = LongAudioPositionStore(file)
        store.put(position("a", 40_000))
        store.remove("a")

        assertThat(LongAudioPositionStore(file).get("a")).isNull()
    }

    @Test
    fun `a damaged file counts as empty and is replaced`() = runTest {
        file.writeText("[{\"songId\":")
        val store = LongAudioPositionStore(file)

        assertThat(store.get("a")).isNull()
        store.put(position("a", 40_000))

        assertThat(LongAudioPositionStore(file).get("a")).isEqualTo(position("a", 40_000))
    }

    private fun position(id: String, positionMs: Long) = LongAudioPosition(id, positionMs, 3_600_000)
}
