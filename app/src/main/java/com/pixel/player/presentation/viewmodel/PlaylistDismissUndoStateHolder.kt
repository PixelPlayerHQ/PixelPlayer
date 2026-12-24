package com.pixel.player.presentation.viewmodel

import android.content.Context
import androidx.compose.runtime.Immutable
import com.pixel.player.R
import com.pixel.player.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ViewModelScoped
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * What the player held when it was dismissed, so that Undo can bring it back unchanged.
 * [playlistIds] and [originalPlaylistIds] are the playlist of each entry of [queue] and of
 * [originalQueue], the order shuffle off goes back to.
 */
@Immutable
data class DismissedPlayback(
    val queue: ImmutableList<Song>,
    val index: Int,
    val positionMs: Long,
    val playWhenReady: Boolean,
    val queueName: String,
    val source: PlaybackQueueSource?,
    val playlistIds: List<String?>,
    val isShuffleEnabled: Boolean,
    val originalQueue: List<Song>,
    val originalPlaylistIds: List<String?>?
) {
    val song: Song get() = queue[index]
}

@ViewModelScoped
class PlaylistDismissUndoStateHolder @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private var dismissUndoTimerJob: Job? = null
    private var undoObserverJob: Job? = null

    /** Empties the player and offers to undo that when it held anything ([dismissed]). */
    fun dismissPlaylistAndShowUndo(
        scope: CoroutineScope,
        dismissed: DismissedPlayback?,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
        clearPlayback: () -> Unit,
        clearStablePlaybackState: () -> Unit,
        setCurrentPosition: (Long) -> Unit,
        setSheetVisible: (Boolean) -> Unit
    ) {
        clearPlayback()
        clearStablePlaybackState()
        updateUiState {
            it.copy(
                currentPlaybackQueue = persistentListOf(),
                currentQueueSourceName = "",
                currentQueueSource = null,
                dismissedPlayback = dismissed,
                showDismissUndoBar = dismissed != null
            )
        }
        setCurrentPosition(0L)
        setSheetVisible(false)

        dismissUndoTimerJob?.cancel()
        dismissUndoTimerJob = scope.launch {
            delay(getUiState().undoBarVisibleDuration)
            hideDismissUndoBar(updateUiState)
        }
    }

    fun hideDismissUndoBar(
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit)
    ) {
        dismissUndoTimerJob?.cancel()
        updateUiState {
            it.copy(showDismissUndoBar = false, dismissedPlayback = null)
        }
    }

    fun observeUndoStateAgainstPlayback(
        scope: CoroutineScope,
        currentSongIdFlow: Flow<String?>,
        getUiState: () -> PlayerUiState,
        onHideDismissUndoBar: () -> Unit
    ) {
        undoObserverJob?.cancel()
        undoObserverJob = scope.launch {
            currentSongIdFlow
                .distinctUntilChanged()
                .collect { newSongId ->
                    val uiState = getUiState()
                    if (uiState.showDismissUndoBar &&
                        newSongId != null &&
                        newSongId != uiState.dismissedPlayback?.song?.id
                    ) {
                        onHideDismissUndoBar()
                    }
                }
        }
    }

    fun undoDismissPlaylist(
        scope: CoroutineScope,
        getUiState: () -> PlayerUiState,
        updateUiState: (((PlayerUiState) -> PlayerUiState) -> Unit),
        restorePlayback: (DismissedPlayback) -> Unit,
        setSheetVisible: (Boolean) -> Unit,
        setSheetCollapsed: () -> Unit,
        emitToast: suspend (String) -> Unit
    ) {
        val dismissed = getUiState().dismissedPlayback
        hideDismissUndoBar(updateUiState)
        if (dismissed == null) return

        restorePlayback(dismissed)
        setSheetVisible(true)
        setSheetCollapsed()
        scope.launch { emitToast(context.getString(R.string.playlist_restored_toast)) }
    }

    fun onCleared() {
        dismissUndoTimerJob?.cancel()
        undoObserverJob?.cancel()
    }
}
