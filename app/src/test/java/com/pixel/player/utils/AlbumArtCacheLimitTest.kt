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
    fun `the folder is measured again once a twentieth of the limit has been written`() = runBlocking {
        cacheCover(1L, sizeBytes = 100 * KB)
        assertThat(AlbumArtCacheManager.onCoverCached(context, 100L * KB)).isEqualTo(0)

        (2L..5L).forEach { cacheCover(it, sizeBytes = 400 * KB) }

        assertThat(AlbumArtCacheManager.onCoverCached(context, 10L * KB)).isEqualTo(0)
        assertThat(AlbumArtCacheManager.onCoverCached(context, 60L * KB)).isGreaterThan(0)
    }

    @Test
    fun `a cache left over the limit by the previous process is cleaned on the first write`() = runBlocking {
        (1L..4L).forEach { cacheCover(it, sizeBytes = 400 * KB) }

        assertThat(AlbumArtCacheManager.onCoverCached(context, 1L * KB)).isGreaterThan(0)
    }

    @Test
    fun `covers of an older cache version are removed with the orphans`() = runBlocking {
        cacheCover(1L, sizeBytes = KB)
        val current = AlbumArtUtils.getCachedAlbumArtFile(context, 1L)
        val outdated = File(current.parentFile, "song_art_1_v4.jpg").apply { writeBytes(ByteArray(KB)) }

        AlbumArtCacheManager.cleanOrphanedCacheFiles(context, validSongIds = setOf(1L))

        assertThat(outdated.exists()).isFalse()
        assertThat(current.exists()).isTrue()
    }

    private companion object {
        const val KB = 1024
    }
}
