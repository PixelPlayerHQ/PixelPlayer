package com.lostf1sh.pixelplayeross.presentation.navidrome.playqueue

import android.content.Context
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.NavidromePlayQueueSync
import com.lostf1sh.pixelplayeross.data.navidrome.playqueue.NavidromeServerPlayQueue
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** "Continue from server" and the queue-saving switch for Navidrome/Subsonic. */
@HiltViewModel
class NavidromePlayQueueViewModel @Inject constructor(
    private val playQueueSync: NavidromePlayQueueSync,
    @ApplicationContext private val context: Context
) : ViewModel() {

    /** Whether a server is connected, so its queue can be loaded. */
    val isAvailable: StateFlow<Boolean> = playQueueSync.isAvailable

    val isSaveEnabled: StateFlow<Boolean> = playQueueSync.isSaveEnabledFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    fun setSaveEnabled(enabled: Boolean) {
        viewModelScope.launch { playQueueSync.setSaveEnabled(enabled) }
    }

    /** Loads the server's queue and hands it to [play]; says so when there is none or it fails. */
    fun continueFromServer(play: (NavidromeServerPlayQueue) -> Unit) {
        if (_isLoading.value) return
        _isLoading.value = true
        viewModelScope.launch {
            playQueueSync.loadServerQueue()
                .onSuccess { queue ->
                    if (queue != null) play(queue) else toast(R.string.subsonic_play_queue_empty)
                }
                .onFailure { toast(R.string.subsonic_play_queue_load_failed) }
            _isLoading.value = false
        }
    }

    private fun toast(message: Int) {
        Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show()
    }
}
