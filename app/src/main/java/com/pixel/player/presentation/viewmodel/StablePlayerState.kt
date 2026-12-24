package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.media3.common.Player
import androidx.media3.common.util.Util
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.Lyrics

@Immutable
data class StablePlayerState(
    val currentSong: Song? = null,
    val currentMediaItemIndex: Int = -1,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    /**
     * Whether the play/pause button pauses. Unlike [isPlaying] it stays true while a song loads,
     * and unlike [playWhenReady] it is false once the queue has ended or a song has failed.
     */
    val showPauseButton: Boolean = false,
    val totalDuration: Long = 0L,
    val isShuffleEnabled: Boolean = false,
    val isShuffleTransitionInProgress: Boolean = false,
    val repeatMode: Int = Player.REPEAT_MODE_OFF,
    val isLoadingLyrics: Boolean = false,
    val lyrics: Lyrics? = null,
    val isBuffering: Boolean = false
)

internal fun StablePlayerState.withPlayStateOf(player: Player): StablePlayerState = copy(
    isPlaying = player.isPlaying,
    playWhenReady = player.playWhenReady,
    showPauseButton = !Util.shouldShowPlayButton(player)
)

/** The play state to show before the player has reported it, or without a player. */
internal fun StablePlayerState.withPlayState(playing: Boolean): StablePlayerState =
    copy(isPlaying = playing, playWhenReady = playing, showPauseButton = playing)
