package com.pixel.player.data.service

object MusicNotificationProvider {
    const val CUSTOM_COMMAND_CLOSE_PLAYER = "com.pixel.player.CLOSE_PLAYER"
    const val CUSTOM_COMMAND_TOGGLE_SHUFFLE = "com.pixel.player.TOGGLE_SHUFFLE"
    const val CUSTOM_COMMAND_SHUFFLE_ON = "com.pixel.player.SHUFFLE_ON"
    const val CUSTOM_COMMAND_SHUFFLE_OFF = "com.pixel.player.SHUFFLE_OFF"
    const val CUSTOM_COMMAND_SET_SHUFFLE_STATE = "com.pixel.player.SET_SHUFFLE_STATE"
    /**
     * Asks for the session's shuffle state, which comes back as [EXTRA_SHUFFLE_ENABLED] once the
     * saved queue is restored, with the queue in the order it plays in.
     */
    const val CUSTOM_COMMAND_GET_SHUFFLE_STATE = "com.pixel.player.GET_SHUFFLE_STATE"
    const val EXTRA_SHUFFLE_ENABLED = "com.pixel.player.extra.SHUFFLE_ENABLED"
    /**
     * With [CUSTOM_COMMAND_SET_SHUFFLE_STATE] to the app: the queue is already in the order this
     * state stands for, so only the state shown changes.
     */
    const val EXTRA_SHUFFLE_APPLIED = "com.pixel.player.extra.SHUFFLE_APPLIED"
    const val CUSTOM_COMMAND_CYCLE_REPEAT_MODE = "com.pixel.player.CYCLE_REPEAT"
    const val CUSTOM_COMMAND_LIKE = "com.pixel.player.LIKE"
    const val CUSTOM_COMMAND_SET_FAVORITE_STATE = "com.pixel.player.SET_FAVORITE_STATE"
    const val EXTRA_FAVORITE_ENABLED = "com.pixel.player.extra.FAVORITE_ENABLED"
    const val CUSTOM_COMMAND_COUNTED_PLAY = "com.pixel.player.COUNTED_PLAY"
    const val CUSTOM_COMMAND_CANCEL_COUNTED_PLAY = "com.pixel.player.CANCEL_COUNTED_PLAY"
    const val CUSTOM_COMMAND_SET_SLEEP_TIMER_DURATION = "com.pixel.player.SET_SLEEP_TIMER_DURATION"
    const val CUSTOM_COMMAND_SET_SLEEP_TIMER_END_OF_TRACK = "com.pixel.player.SET_SLEEP_TIMER_END_OF_TRACK"
    const val CUSTOM_COMMAND_CANCEL_SLEEP_TIMER = "com.pixel.player.CANCEL_SLEEP_TIMER"
    const val EXTRA_SLEEP_TIMER_MINUTES = "com.pixel.player.extra.SLEEP_TIMER_MINUTES"
    const val EXTRA_END_OF_TRACK_ENABLED = "com.pixel.player.extra.END_OF_TRACK_ENABLED"
    /** Runs the [SleepTimerCommands] action in [EXTRA_SLEEP_TIMER_COMMAND] with [SleepTimerCommands.EXTRA_MINUTES]. */
    const val CUSTOM_COMMAND_SLEEP_TIMER_CONTROL = "com.pixel.player.SLEEP_TIMER_CONTROL"
    const val EXTRA_SLEEP_TIMER_COMMAND = "com.pixel.player.extra.SLEEP_TIMER_COMMAND"
    /** Gives the song [EXTRA_SONG_ID] its own speed [EXTRA_SONG_PLAYBACK_SPEED], or drops it when absent. */
    const val CUSTOM_COMMAND_SET_SONG_PLAYBACK_SPEED = "com.pixel.player.SET_SONG_PLAYBACK_SPEED"
    /**
     * Pushes the service's active per-song speed override back to the app's own controller:
     * [EXTRA_SONG_ID] with [EXTRA_SONG_PLAYBACK_SPEED]. The id alone means the user turned that
     * song's speed off, and nothing at all that no song with its own speed plays now.
     */
    const val CUSTOM_COMMAND_SYNC_SONG_PLAYBACK_SPEED = "com.pixel.player.SYNC_SONG_PLAYBACK_SPEED"
    const val EXTRA_SONG_ID = "com.pixel.player.extra.SONG_ID"
    const val EXTRA_SONG_PLAYBACK_SPEED = "com.pixel.player.extra.SONG_PLAYBACK_SPEED"
    /** Optional default speed applied atomically when dropping a per-song speed override. */
    const val EXTRA_DEFAULT_PLAYBACK_SPEED = "com.pixel.player.extra.DEFAULT_PLAYBACK_SPEED"
}
