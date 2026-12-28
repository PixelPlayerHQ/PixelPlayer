package com.pixel.player.data.preferences

import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList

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

/** A secondary control of the full player: in its toolbar, or else in the toolbar's menu. */
enum class PlayerToolbarButton(val storageKey: String) {
    SHUFFLE("shuffle"),
    REPEAT("repeat"),
    FAVORITE("favorite"),
    LYRICS("lyrics"),
    QUEUE("queue"),
    SLEEP_TIMER("sleep_timer"),
    EQUALIZER("equalizer"),
    VISUALIZER("visualizer"),
    ADD_TO_PLAYLIST("add_to_playlist");

    companion object {
        /** The buttons in the toolbar until the user picks others. */
        val DEFAULT: ImmutableList<PlayerToolbarButton> =
            persistentListOf(SHUFFLE, REPEAT, FAVORITE, LYRICS, QUEUE)

        /** The stored buttons in order, without the unknown ones a newer version may have saved. */
        fun fromStorageKeys(keys: List<String>): ImmutableList<PlayerToolbarButton> =
            keys.mapNotNull { key -> entries.firstOrNull { it.storageKey == key } }
                .distinct()
                .ifEmpty { DEFAULT }
                .toImmutableList()
    }
}

/** Now Playing control options read together by the player sheet. */
data class NowPlayingControlsPreferences(
    val miniPlayerProgressStyle: MiniPlayerProgressStyle = MiniPlayerProgressStyle.DEFAULT,
    val playPauseShapeStyle: PlayPauseShapeStyle = PlayPauseShapeStyle.DEFAULT,
    /** Whether the play button has the colors of Previous and Next instead of its own. */
    val playPauseMatchesSkip: Boolean = false,
    val coverDoubleTapSeek: Boolean = true,
    /** Whether the full player counts down the remaining time instead of showing the track's length. */
    val showRemainingTime: Boolean = false,
    val toolbarButtons: ImmutableList<PlayerToolbarButton> = PlayerToolbarButton.DEFAULT
)
