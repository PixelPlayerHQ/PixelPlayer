package com.pixel.player.data.service

/**
 * A sleep timer asked for from outside the app while nothing plays, when no service runs or it may
 * end at any time. It starts with the music, unless that comes so late that it is a new listening
 * session.
 */
data class SleepTimerRequest(val minutes: Int, val expiresAtMillis: Long) {

    fun isValid(nowMillis: Long): Boolean = minutes > 0 && expiresAtMillis - nowMillis in 1L..VALID_MILLIS

    companion object {
        private const val VALID_MILLIS = 30 * 60_000L

        /**
         * Whether a new timer has to wait for the music. While one counts already, also with the
         * music paused, the new one replaces it: a request would lose to it once the music plays.
         */
        fun isNeeded(isMusicOn: Boolean, runningTimer: SleepTimerSession.Timer?): Boolean =
            !isMusicOn && runningTimer == null

        fun of(minutes: Int, nowMillis: Long) = SleepTimerRequest(
            minutes = minutes.coerceAtMost(SleepTimerCommands.MAX_MINUTES),
            expiresAtMillis = nowMillis + VALID_MILLIS
        )
    }
}
