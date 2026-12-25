package com.pixel.player.utils

import android.content.Context
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir

class AlbumArtCacheLimitTest {

    @TempDir
    lateinit var root: File

    private val context = mockk<Context> {
        every { filesDir } answers { root }
    }

    @BeforeEach
    fun setUp() {
        // Changing the limit starts the accounting again.
        AlbumArtCacheManager.configuredCacheLimitMb = 2L
        AlbumArtCacheManager.configuredCacheLimitMb = 1L
    }

    @AfterEach
    fun tearDown() {
        AlbumArtCacheManager.configuredCacheLimitMb = 200L
    }

    private fun cacheCover(songId: Long, sizeBytes: Int) {
        AlbumArtUtils.getCachedAlbumArtFile(context, songId).writeBytes(ByteArray(sizeBytes))
    }

    @Test
    fun `a cache left over the limit by the previous process is cleaned on the first write`() = runBlocking {
        (1L..4L).forEach { cacheCover(it, sizeBytes = 400 * KB) }

        assertThat(AlbumArtCacheManager.onCoverCached(context, 1L * KB)).isGreaterThan(0)
    }

    @Test
    fun `a lower limit removes the oldest covers at once until the rest fits`() = runBlocking {
        AlbumArtCacheManager.configuredCacheLimitMb = 5L
        (1L..10L).forEach { id ->
            cacheCover(id, sizeBytes = 400 * KB)
            AlbumArtUtils.getCachedAlbumArtFile(context, id).setLastModified(id * 60_000L)
        }

        AlbumArtCacheManager.applyLimit(context, limitMb = 1L)

        val kept = (1L..10L).filter { AlbumArtUtils.getCachedAlbumArtFile(context, it).exists() }
        assertThat(kept).containsExactly(9L, 10L)
        Unit
    }

    @Test
    fun `half-written covers of a killed process are removed but not one being written`() = runBlocking {
        cacheCover(1L, sizeBytes = KB)
        val current = AlbumArtUtils.getCachedAlbumArtFile(context, 1L)
        val abandoned = File(current.parentFile, "${current.name}.1.tmp").apply {
            writeBytes(ByteArray(KB))
            setLastModified(System.currentTimeMillis() - 24L * 60L * 60L * 1000L)
        }
        val beingWritten = File(current.parentFile, "${current.name}.2.tmp").apply { writeBytes(ByteArray(KB)) }

        AlbumArtCacheManager.cleanOrphanedCacheFiles(context, validSongIds = setOf(1L))

        assertThat(abandoned.exists()).isFalse()
        assertThat(beingWritten.exists()).isTrue()
        assertThat(current.exists()).isTrue()
    }

    private companion object {
        const val KB = 1024
    }
}
