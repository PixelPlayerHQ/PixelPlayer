package com.pixel.player.desktop

import java.util.concurrent.ConcurrentHashMap

/**
 * Prints when the start of the app got where for the first time, in milliseconds since the process
 * exists, if PIXELPLAYER_TRACE is set.
 */
internal object StartTrace {
    private val startedAt: Long? = if (System.getenv("PIXELPLAYER_TRACE") == null) {
        null
    } else {
        ProcessHandle.current().info().startInstant().map { it.toEpochMilli() }.orElse(null)
    }

    private val seen = ConcurrentHashMap.newKeySet<String>()

    fun mark(name: String) {
        val startedAt = startedAt ?: return
        if (!seen.add(name)) return
        println("start %5d ms  %s".format(System.currentTimeMillis() - startedAt, name))
    }
}
