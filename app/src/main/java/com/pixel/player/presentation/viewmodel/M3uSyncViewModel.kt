package com.pixel.player.presentation.viewmodel

import android.net.Uri
import androidx.annotation.StringRes
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.playlist.M3uSyncRepository
import com.pixel.player.data.playlist.M3uSyncState
import com.pixel.player.utils.UserText
import com.pixel.player.utils.userText
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import timber.log.Timber

@HiltViewModel
class M3uSyncViewModel @Inject constructor(
    private val repository: M3uSyncRepository,
) : ViewModel() {
    val state: StateFlow<M3uSyncState> = repository.state

    private val _messages = MutableSharedFlow<UserText>(extraBufferCapacity = 1)
    val messages: SharedFlow<UserText> = _messages

    fun selectFolder(uri: Uri) {
        viewModelScope.launch {
            runCatching { repository.configure(uri) }
                .onFailure { error ->
                    report(error, R.string.m3u_folder_error)
                }
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            runCatching { repository.syncNow() }
                .onFailure { error ->
                    report(error, R.string.m3u_sync_error)
                }
        }
    }

    fun disable() {
        viewModelScope.launch {
            runCatching { repository.disable() }
                .onFailure { error ->
                    report(error, R.string.m3u_disable_error)
                }
        }
    }

    private suspend fun report(error: Throwable, @StringRes message: Int) {
        if (error is CancellationException) throw error
        Timber.w(error, "Playlist folder sync failed")
        _messages.emit(userText(message))
    }
}
