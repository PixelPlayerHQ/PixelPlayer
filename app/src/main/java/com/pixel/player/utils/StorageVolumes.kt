package com.pixel.player.utils

import android.os.Environment
import timber.log.Timber
import java.io.File

/** Whether the volume holding [file] is mounted; false for a removed SD card, or when unknown. */
fun isOnMountedVolume(file: File): Boolean = try {
    when (Environment.getExternalStorageState(file)) {
        Environment.MEDIA_MOUNTED, Environment.MEDIA_MOUNTED_READ_ONLY -> true
        else -> false
    }
} catch (e: Exception) {
    Timber.w(e, "Could not tell whether the volume of ${file.path} is mounted")
    false
}
