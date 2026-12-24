package com.pixel.player.data.service

import android.content.Context
import android.content.Intent

/**
 * Sleep-timer commands from the Live Update notification's actions and the Quick Settings tile,
 * which go to a running [MusicService] through [SleepTimerSession]. The app's own controller sends
 * them as [MusicNotificationProvider.CUSTOM_COMMAND_SLEEP_TIMER_CONTROL].
 */
object SleepTimerCommands {
    const val ACTION_START = "com.pixel.player.action.SLEEP_TIMER_START"
    const val ACTION_PAUSE = "com.pixel.player.action.SLEEP_TIMER_PAUSE"
    const val ACTION_RESUME = "com.pixel.player.action.SLEEP_TIMER_RESUME"
    const val ACTION_EXTEND = "com.pixel.player.action.SLEEP_TIMER_EXTEND"
    const val ACTION_CANCEL = "com.pixel.player.action.SLEEP_TIMER_CANCEL"

    /** The user swiped the countdown notification away; not a timer change. */
    const val ACTION_DISMISSED = "com.pixel.player.action.SLEEP_TIMER_NOTIFICATION_DISMISSED"

    /** Minutes for [ACTION_START] and [ACTION_EXTEND]. */
    const val EXTRA_MINUTES = "com.pixel.player.extra.SLEEP_TIMER_COMMAND_MINUTES"

    /** What "+ N min" adds, in the sheet and on the notification. */
    const val EXTEND_STEP_MINUTES = 5

    /** The tile's first duration, before the user has ever chosen one. */
    const val DEFAULT_MINUTES = 30

    /** Upper bound for sleep timer durations and extensions (24 hours), preventing Int overflow. */
    const val MAX_MINUTES = 24 * 60

    val ACTIONS = setOf(ACTION_START, ACTION_PAUSE, ACTION_RESUME, ACTION_EXTEND, ACTION_CANCEL)

    /** Broadcast targeting the non-exported [SleepTimerReceiver] for notification actions. */
    fun broadcastIntent(context: Context, action: String, minutes: Int = 0): Intent =
        Intent(context, SleepTimerReceiver::class.java)
            .setAction(action)
            .putExtra(EXTRA_MINUTES, minutes)
}
