package com.lostf1sh.pixelplayeross.data.preferences

/** What turning shuffle on mixes. */
enum class ShuffleMode(val storageKey: String) {
    /** The songs already in the queue, with the playing song moved to the start. */
    CURRENT_QUEUE("current_queue"),

    /** The whole music library, after the playing song. */
    WHOLE_LIBRARY("whole_library");

    companion object {
        fun fromStorageKey(key: String?): ShuffleMode =
            entries.firstOrNull { it.storageKey == key } ?: CURRENT_QUEUE
    }
}
