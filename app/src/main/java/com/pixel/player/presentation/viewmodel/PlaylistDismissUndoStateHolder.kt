package com.pixel.player.presentation.viewmodel

import android.content.Context
import androidx.compose.runtime.Immutable
import com.pixel.player.R
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.android.scopes.ViewModelScoped
import javax.inject.Inject
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/** The playback that was dismissed at the song [songId]; [restore] brings it back unchanged. */
@Immutable
class DismissedPlayback(val songId: String, val restore: () -> Unit)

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
        setCurrentPosition: (Long) -> Unit
    ) {
        clearPlayback()
        clearStablePlaybackState()
        updateUiState {
            it.copy(
                currentPlaybackQueue = persistentListOf(),
                dismissedPlayback = dismissed,
                showDismissUndoBar = dismissed != null
            )
        }
        setCurrentPosition(0L)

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
                        newSongId != uiState.dismissedPlayback?.songId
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
        setSheetCollapsed: () -> Unit,
        emitToast: suspend (String) -> Unit
    ) {
        val dismissed = getUiState().dismissedPlayback
        hideDismissUndoBar(updateUiState)
        if (dismissed == null) return

        dismissed.restore()
        setSheetCollapsed()
        scope.launch { emitToast(context.getString(R.string.playlist_restored_toast)) }
    }

    fun onCleared() {
        dismissUndoTimerJob?.cancel()
        undoObserverJob?.cancel()
    }
}
