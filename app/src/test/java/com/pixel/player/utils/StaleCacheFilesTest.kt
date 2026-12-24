package com.pixel.player.utils

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class StaleCacheFilesTest {

    @TempDir
    lateinit var cache: File

    private val processStart = 1_700_000_000_000L
    private val hour = 60L * 60 * 1000

    private fun file(path: String, modified: Long) = File(cache, path).apply {
        parentFile?.mkdirs()
        writeText("x")
        setLastModified(modified)
    }

    @Test
    fun `only working files of an earlier process are deleted`() {
        file("metadata_edit/copy.flac", processStart - hour)
        file("backup_restore/unpacked/songs.json", processStart - hour)
        file("pending-cover-export-old", processStart - 25 * hour)
        file("shared_zips/old.zip", processStart - 2 * hour)
        val kept = listOf(
            file("metadata_edit/copy.mp3", processStart + hour),
            file("backup_export/backup.pxpl", processStart + hour),
            // Its file picker may still be open.
            file("pending-cover-export-new", processStart - hour),
            // The app it was shared with may still be reading it.
            file("shared_zips/new.zip", processStart - hour / 2),
            file("image_cache/1", processStart - 100 * hour),
            file("navidrome_cover_1.jpg", processStart - 100 * hour)
        )

        StaleCacheFiles.delete(cache, processStartMillis = processStart)

        assertEquals(kept.toSet(), cache.walk().filter { it.isFile }.toSet())
    }
}
