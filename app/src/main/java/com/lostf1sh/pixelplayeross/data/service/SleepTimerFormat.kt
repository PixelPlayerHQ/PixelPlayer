package com.lostf1sh.pixelplayeross.data.service

import java.util.Locale

/** Text forms of a sleep-timer countdown shared by the sheet, the notification and the tile. */
object SleepTimerFormat {

    /** "h:mm:ss" from an hour up, "m:ss" below, rounding partial seconds up so 0:00 means done. */
    fun clock(remainingMillis: Long): String {
        val totalSeconds = (remainingMillis.coerceAtLeast(0L) + 999L) / 1000L
        val hours = totalSeconds / 3600L
        val minutes = (totalSeconds % 3600L) / 60L
        val seconds = totalSeconds % 60L
        return if (hours > 0L) {
            String.format(Locale.ROOT, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.ROOT, "%d:%02d", minutes, seconds)
        }
    }

    /** Whole minutes left, rounded up, so the last minute reads "1" until the timer ends. */
    fun minutesLeft(remainingMillis: Long): Int =
        ((remainingMillis.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt()
}
