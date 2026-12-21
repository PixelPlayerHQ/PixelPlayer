package com.lostf1sh.pixelplayeross.data.service.player

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi

/**
 * Applies "Circular queue playback" to the session-facing player so Next from the notification,
 * lock screen, headset/Bluetooth keys, Android Auto, and the home-screen widget wraps from the
 * last song back to the first when repeat is off.
 */
@OptIn(UnstableApi::class)
class CircularQueuePlayer(
    val innerPlayer: Player,
    private val enabledProvider: () -> Boolean,
) : ForwardingPlayer(innerPlayer) {

    private fun canWrapToFirst(): Boolean =
        enabledProvider() &&
            repeatMode == REPEAT_MODE_OFF &&
            !super.hasNextMediaItem() &&
            mediaItemCount > 0 &&
            !currentTimeline.isEmpty

    override fun hasNextMediaItem(): Boolean = super.hasNextMediaItem() || canWrapToFirst()

    override fun isCommandAvailable(command: Int): Boolean {
        if ((command == COMMAND_SEEK_TO_NEXT || command == COMMAND_SEEK_TO_NEXT_MEDIA_ITEM) && canWrapToFirst()) {
            return true
        }
        return super.isCommandAvailable(command)
    }

    override fun getAvailableCommands(): Player.Commands {
        val commands = super.getAvailableCommands()
        if (!canWrapToFirst()) return commands
        return commands.buildUpon()
            .add(COMMAND_SEEK_TO_NEXT)
            .add(COMMAND_SEEK_TO_NEXT_MEDIA_ITEM)
            .build()
    }

    override fun seekToNext() {
        if (canWrapToFirst()) {
            seekToFirstItem()
        } else {
            super.seekToNext()
        }
    }

    override fun seekToNextMediaItem() {
        if (canWrapToFirst()) {
            seekToFirstItem()
        } else {
            super.seekToNextMediaItem()
        }
    }

    private fun seekToFirstItem() {
        val firstIndex = currentTimeline.getFirstWindowIndex(shuffleModeEnabled)
        if (firstIndex != C.INDEX_UNSET) {
            seekTo(firstIndex, 0L)
        }
    }
}
