package com.pixel.player.utils

import java.security.MessageDigest

private val sha256 = ThreadLocal.withInitial { MessageDigest.getInstance("SHA-256") }

/** The first 60 bits of this text's SHA-256: the same on every device, and collisions are negligible. */
internal fun String.stableHash60(): Long {
    val bytes = sha256.get()!!.digest(toByteArray(Charsets.UTF_8))
    var hash = 0L
    for (i in 0 until 8) hash = (hash shl 8) or (bytes[i].toLong() and 0xFF)
    return hash and ((1L shl 60) - 1)
}
