package com.pixel.player.data.preferences

/**
 * What tapping a song in a list does while a different song is the current
 * one (playing or paused with a session). Tapping the current song, Play
 * all / Shuffle and the Play action in the song menu are not affected.
 */
enum class SongTapAction(val storageKey: String) {

    /** Replace the queue and play the tapped song, as before this setting. */
    PLAY_NOW("play_now"),

    /** Insert the song right after the one playing. */
    PLAY_NEXT("play_next"),

    /** Insert the song after those queued by hand before it, ahead of the rest of the queue. */
    ADD_TO_QUEUE("add_to_queue"),

    /** Append the song to the end of the queue. */
    PLAY_LAST("play_last"),

    /** Ask each time with a sheet offering the actions above. */
    ASK("ask");

    /**
     * The action a list tap on [tappedSongId] actually performs. Without a live
     * session (nothing loaded, or the queue ended/idle) or when tapping the
     * current song there is nothing to protect, so the tap plays as before.
     */
    fun effectiveFor(
        tappedSongId: String,
        currentSongId: String?,
        hasActiveSession: Boolean
    ): SongTapAction =
        if (currentSongId == null || currentSongId == tappedSongId || !hasActiveSession) {
            PLAY_NOW
        } else {
            this
        }

    companion object {
        val DEFAULT = PLAY_NOW

        fun fromStorageKey(value: String?): SongTapAction =
            entries.firstOrNull { it.storageKey == value } ?: DEFAULT
    }
}
