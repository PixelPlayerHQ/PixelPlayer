package com.pixel.player.data.model

enum class StorageFilter(val value: Int) {
    ALL(0),

    /** Songs in the device's own library; server songs are never among them, downloaded or not. */
    OFFLINE(1),

    /** Songs of the connected servers. */
    ONLINE(2),

    /** Server songs with a finished download. */
    DOWNLOADED(3);

    /** What this choice shows while "Cloud only" hides the device's own library. */
    fun withoutLocalMedia(): StorageFilter = if (this == DOWNLOADED) DOWNLOADED else ONLINE

    /** The choice that follows this one when the user steps through them. */
    fun next(hideLocalMedia: Boolean): StorageFilter = when {
        hideLocalMedia -> if (this == DOWNLOADED) ALL else DOWNLOADED
        this == ALL -> ONLINE
        this == ONLINE -> DOWNLOADED
        this == DOWNLOADED -> OFFLINE
        else -> ALL
    }
}
