package com.pixel.player.utils

import java.io.File
import java.io.IOException
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.StandardOpenOption

/** The `.lrc` file Save Lyrics writes next to a song. */
internal object LyricsFile {

    fun nextTo(songPath: String): File {
        val songFile = File(songPath)
        return File(songFile.parentFile, "${songFile.nameWithoutExtension}.lrc")
    }

    /**
     * Writes [content] into [file]. Without [replaceExisting] an existing file is left untouched
     * and false is returned. The file system decides that while it creates the file, so one that
     * another app has just written is safe too.
     */
    @Throws(IOException::class)
    fun write(file: File, content: String, replaceExisting: Boolean): Boolean {
        if (replaceExisting) {
            file.writeText(content)
            return true
        }
        val output = try {
            Files.newOutputStream(file.toPath(), StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        } catch (_: FileAlreadyExistsException) {
            return false
        }
        try {
            output.use { it.write(content.toByteArray()) }
        } catch (e: IOException) {
            // A cut-off file would be read as the song's lyrics from now on.
            file.delete()
            throw e
        }
        return true
    }
}
