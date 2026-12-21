package com.lostf1sh.pixelplayeross.data.preferences

/** How the mini player shows track progress. */
enum class MiniPlayerProgressStyle(val storageKey: String) {
    /** A ring drawn around the artwork. */
    RING("ring"),

    /** A tonal fill growing behind the mini player content. */
    FILL("fill"),

    /** A thin line along the bottom edge. */
    LINE("line"),

    OFF("off");

    companion object {
        val DEFAULT = RING

        fun fromStorageKey(key: String?): MiniPlayerProgressStyle =
            entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/** Shape the play/pause container takes while playing; it is always a pill while paused. */
enum class PlayPauseShapeStyle(val storageKey: String) {
    ROUNDED_SQUARE("rounded_square"),
    COOKIE("cookie"),

    /** The cookie, slowly turning while playing (stops when system animations are off). */
    SPINNING_COOKIE("spinning_cookie");

    val isCookie: Boolean get() = this != ROUNDED_SQUARE

    companion object {
        val DEFAULT = ROUNDED_SQUARE

        fun fromStorageKey(key: String?): PlayPauseShapeStyle =
            entries.firstOrNull { it.storageKey == key } ?: DEFAULT
    }
}

/** Now Playing control options read together by the player sheet. */
data class NowPlayingControlsPreferences(
    val miniPlayerProgressStyle: MiniPlayerProgressStyle = MiniPlayerProgressStyle.DEFAULT,
    val playPauseShapeStyle: PlayPauseShapeStyle = PlayPauseShapeStyle.DEFAULT,
    val coverDoubleTapSeek: Boolean = true
)
