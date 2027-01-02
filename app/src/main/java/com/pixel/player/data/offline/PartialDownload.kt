package com.pixel.player.data.offline

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import okhttp3.Response

/**
 * The beginning of a track that is not completely downloaded, `<stem>.part`. A note beside it says
 * what it is the beginning of, so that a later run can ask the server for the rest.
 */
internal class PartialDownload(directory: File, stem: String) {
    private val file = File(directory, "$stem$PART_SUFFIX")
    private val note = File(directory, "$stem$NOTE_SUFFIX")

    /**
     * What the file is the beginning of. [variant] is the quality that was asked for: a server can
     * give two qualities of a song the same [validator] (its ETag or modification date).
     */
    data class Origin(
        val variant: String,
        val validator: String,
        val totalBytes: Long,
        val contentType: String
    ) {
        /** Whether [response] carries on exactly where a file of [length] bytes ends, to its end or for a piece. */
        fun isContinuedBy(response: Response, length: Long): Boolean =
            response.code == 206 &&
                response.header("Content-Range")?.let { it.startsWith("bytes $length-") && it.endsWith("/$totalBytes") } == true &&
                response.header("Content-Type").orEmpty() == contentType

        companion object {
            /** Null when the server names no version to continue, so that the next run starts over. */
            fun of(response: Response, variant: String): Origin? {
                val total = totalOf(response)?.takeIf { it > 0L } ?: return null
                // If-Range needs a strong validator.
                val validator = response.header("ETag")?.takeUnless { it.startsWith("W/") }
                    ?: response.header("Last-Modified")
                    ?: return null
                return Origin(variant, validator, total, response.header("Content-Type").orEmpty())
            }

            /** The size of the whole track that [response] is the beginning of, or null when it does not tell. */
            fun totalOf(response: Response): Long? = when (response.code) {
                200 -> response.body.contentLength().takeIf { it >= 0L }
                206 -> response.header("Content-Range")?.takeIf { it.startsWith("bytes 0-") }
                    ?.substringAfter('/')?.toLongOrNull()
                else -> null
            }
        }
    }

    val length: Long get() = file.length()

    /** What can be continued, or null when the next run has to start over. */
    fun origin(): Origin? {
        val lines = try {
            note.readLines()
        } catch (_: IOException) {
            return null
        }
        if (lines.size != 4) return null
        val total = lines[2].toLongOrNull() ?: return null
        return Origin(lines[0], lines[1], total, lines[3]).takeIf { length in 1 until total }
    }

    /** Drops what is there; what is written from now on is the beginning of [origin]. */
    fun startOver(origin: Origin?) {
        delete()
        origin?.run { note.writeText("$variant\n$validator\n$totalBytes\n$contentType") }
    }

    fun append(): OutputStream = FileOutputStream(file, true)

    fun moveTo(target: File) {
        if (!file.renameTo(target)) file.copyTo(target, overwrite = true)
        delete()
    }

    fun delete() {
        file.delete()
        note.delete()
    }

    /** Hands both files over to a new attempt at the same track. */
    fun handOverTo(attempt: PartialDownload) {
        if (note.renameTo(attempt.note)) file.renameTo(attempt.file)
    }

    private companion object {
        const val PART_SUFFIX = ".part"
        const val NOTE_SUFFIX = ".part.info"
    }
}
