package com.pixel.player.presentation.viewmodel

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.session.MediaController
import dagger.hilt.android.scopes.ViewModelScoped
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@ViewModelScoped
class QueueUndoStateHolder @Inject constructor() {
    private var queueItemUndoTimerJob: Job? = null

    /** The removed queue entry itself, which knows the playlist it was queued from. */
    private var removedItem: MediaItem? = null
    private var removedAfterCurrent = false

    fun removeSongFromQueue(
        scope: CoroutineScope,
        mediaController: MediaController?,
        songId: String,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
    ) {
        val controller = mediaController ?: return
        
        var indexToRemove = -1
        for (i in 0 until controller.mediaItemCount) {
            if (controller.getMediaItemAt(i).mediaId == songId) {
                indexToRemove = i
                break
            }
        }
        
        if (indexToRemove == -1) return

        val currentQueue = getUiState().currentPlaybackQueue
        val removedSong = currentQueue.find { it.id == songId } ?: return

        removedItem = controller.getMediaItemAt(indexToRemove)
        removedAfterCurrent = indexToRemove > controller.currentMediaItemIndex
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
            controller.addMediaItem(index.coerceAtLeast(earliest).coerceAtMost(controller.mediaItemCount), item)
        }

        hideQueueItemUndoBar(updateUiState)
    }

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
