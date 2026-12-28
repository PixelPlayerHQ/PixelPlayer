package com.pixel.player.data.preferences

/** How the album cards of the Library grid look. */
enum class AlbumCardStyle(val storageKey: String) {
    /** A 3:2 cut of the cover that fades into the card's color, with the texts below. */
    FADE("fade"),

    /** The whole square cover, with the texts on the card's color below. */
    CLEAN("clean"),

    /** The whole square cover alone. */
    COVER_ONLY("cover_only");

    companion object {
        fun fromStorageKey(key: String?): AlbumCardStyle = entries.firstOrNull { it.storageKey == key } ?: FADE
    }
}
