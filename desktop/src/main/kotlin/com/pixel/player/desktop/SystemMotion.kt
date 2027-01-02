package com.pixel.player.desktop

import java.io.IOException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** "Reduce motion" in the accessibility settings of macOS. The key only exists once it was changed. */
internal suspend fun isMotionReduced(): Boolean = withContext(Dispatchers.IO) {
    try {
        val process = ProcessBuilder("/usr/bin/defaults", "read", "com.apple.universalaccess", "reduceMotion")
            .redirectErrorStream(true)
            .start()
        process.inputStream.bufferedReader().use { it.readText() }.trim() == "1"
    } catch (e: IOException) {
        System.err.println("Can't read the motion setting: $e")
        false
    }
}
