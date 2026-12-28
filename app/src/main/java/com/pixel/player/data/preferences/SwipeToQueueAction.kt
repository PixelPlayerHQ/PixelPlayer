package com.pixel.player.data.preferences

/** What swiping a song row to the right does in playlist, album, artist, genre and mix lists. */
enum class SwipeToQueueAction(val storageKey: String) {
    OFF("off"),

    /** Insert the song after those queued by hand before it, ahead of the rest of the queue. */
    ADD_TO_QUEUE("add_to_queue"),

    /** Insert the song right after the one playing. */
    PLAY_NEXT("play_next"),

    /** Append the song to the end of the queue. */
    PLAY_LAST("play_last");

    companion object {
        val DEFAULT = ADD_TO_QUEUE

        fun fromStorageKey(value: String?): SwipeToQueueAction =
            entries.firstOrNull { it.storageKey == value } ?: DEFAULT
    }
}
