package com.pixel.player.presentation.viewmodel

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import com.pixel.player.utils.queuedByHandNext
import dagger.hilt.android.scopes.ViewModelScoped
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs

@ViewModelScoped
class QueueUndoStateHolder @Inject constructor() {
    private var queueItemUndoTimerJob: Job? = null

    /** The removed queue entry itself, which knows the playlist it was queued from. */
    private var removedItem: MediaItem? = null
    private var removedAfterCurrent = false

    /** The song that played when one of the songs queued by hand to come next was removed, else null. */
    private var handQueuePlayingId: String? = null

    /**
     * Removes the copy of [songId] at [queueIndex]. The queue may have changed since the row was
     * drawn, so when another song is there now, the nearest copy goes, but not the playing one:
     * without an index, or with an outdated one, playback must not stop for another copy.
     */
    fun removeSongFromQueue(
        scope: CoroutineScope,
        mediaController: MediaController?,
        songId: String,
        queueIndex: Int?,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        val controller = mediaController ?: return
        val copies = (0 until controller.mediaItemCount).filter { controller.getMediaItemAt(it).mediaId == songId }
        val playingIndex = controller.currentMediaItemIndex
        val indexToRemove = queueIndex?.takeIf { it in copies }
            ?: copies.filter { it != playingIndex }.minByOrNull { copy ->
                // Without an index the next copy to play is meant.
                if (queueIndex != null) abs(copy - queueIndex)
                else if (copy > playingIndex) copy - playingIndex
                else copies.last() + playingIndex - copy + 1
            }
            ?: playingIndex.takeIf { queueIndex == null && it in copies }
            ?: return

        val currentQueue = getUiState().currentPlaybackQueue
        val removedSong = currentQueue.find { it.id == songId } ?: return

        removedItem = controller.getMediaItemAt(indexToRemove)
        removedAfterCurrent = indexToRemove > playingIndex
        handQueuePlayingId =
            if (indexToRemove in controller.queuedByHandNext()) controller.mediaIdAt(playingIndex) else null
        controller.removeMediaItem(indexToRemove)

        updateUiState {
            it.copy(
                showQueueItemUndoBar = true,
                lastRemovedQueueSong = removedSong,
                lastRemovedQueueIndex = indexToRemove
            )
        }

        queueItemUndoTimerJob?.cancel()
        queueItemUndoTimerJob = scope.launch {
            delay(4000L)
            hideQueueItemUndoBar(updateUiState)
        }
    }

    fun undoRemoveSongFromQueue(
        mediaController: MediaController?,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        val item = removedItem ?: return
        val index = getUiState().lastRemovedQueueIndex
        if (index < 0) return

        mediaController?.let { controller ->
            // Shuffle can have moved the playing song past the old place meanwhile. A song that
            // was still to come must not end up behind it, where it would not play any more.
            val earliest = if (removedAfterCurrent && controller.currentMediaItemIndex != C.INDEX_UNSET) {
                controller.currentMediaItemIndex + 1
            } else {
                0
            }
            val place = index.coerceAtLeast(earliest).coerceAtMost(controller.mediaItemCount)
            controller.addMediaItem(if (removedAfterCurrent) controller.placeByHandQueue(place) else place, item)
        }

        hideQueueItemUndoBar(updateUiState)
    }

    /**
     * [place], unless songs queued by hand came or went meanwhile: the removed song must neither
     * split those that come next nor, if it was one of them, end up behind other songs. After a
     * jump to another song it goes back to its old place, as it no longer comes next.
     */
    private fun Player.placeByHandQueue(place: Int): Int {
        val handQueueEnd = queuedByHandNext().last + 1
        val stillComesNext = handQueuePlayingId != null && handQueuePlayingId == mediaIdAt(currentMediaItemIndex)
        return if (stillComesNext) minOf(place, handQueueEnd) else maxOf(place, handQueueEnd)
    }

    private fun Player.mediaIdAt(index: Int): String? =
        if (index in 0 until mediaItemCount) getMediaItemAt(index).mediaId else null

    fun hideQueueItemUndoBar(
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        queueItemUndoTimerJob?.cancel()
        removedItem = null
        updateUiState {
            it.copy(
                showQueueItemUndoBar = false,
                lastRemovedQueueSong = null,
                lastRemovedQueueIndex = -1
            )
        }
    }

    fun onCleared() {
        queueItemUndoTimerJob?.cancel()
    }
}
