package com.pixel.player.utils

import android.content.ContentResolver
import android.net.Uri
import timber.log.Timber
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Opens the document at [uri] to replace its whole content.
 *
 * Plain "w" mode leaves the end of a longer old file in place on Android's storage providers, so
 * this asks for "wt". Providers that refuse that mode get "w", and the old content is cut off here
 * when the stream is a real file.
 */
fun ContentResolver.openReplacingOutputStream(uri: Uri): OutputStream {
    try {
        openOutputStream(uri, "wt")?.let { return it }
    } catch (e: Exception) {
        Timber.d(e, "Provider refused mode \"wt\"")
    }
    val output = openOutputStream(uri, "w") ?: throw IOException("Provider returned no output stream")
    if (output is FileOutputStream) {
        try {
            output.channel.truncate(0L)
        } catch (e: IOException) {
            Timber.d(e, "Output stream can't be truncated")
        }
    }
    return output
}
