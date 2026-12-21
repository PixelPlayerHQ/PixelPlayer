package com.lostf1sh.pixelplayeross.presentation.settings.icons

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import javax.inject.Inject

sealed interface AppIconEvent {
    data class Changed(val icon: AppIcon) : AppIconEvent
    data object Failed : AppIconEvent
}

/**
 * State of the app icon picker. PackageManager is the source of truth, so there is no stored
 * preference: the icon is device state, like the launcher layout it belongs to.
 */
@HiltViewModel
class AppIconViewModel @Inject constructor(
    private val switcher: AppIconSwitcher,
) : ViewModel() {

    private val _selected = MutableStateFlow<AppIcon?>(null)

    /** The icon the launcher shows; null until it has been read. */
    val selected: StateFlow<AppIcon?> = _selected.asStateFlow()

    private val _events = Channel<AppIconEvent>(Channel.BUFFERED)
    val events: Flow<AppIconEvent> = _events.receiveAsFlow()

    // Rapid taps queue up here; each switch applies only if it is still the latest choice.
    private val applyLock = Mutex()
    private var applied: AppIcon? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            val current = switcher.current()
            applied = current
            _selected.compareAndSet(null, current)
        }
    }

    fun select(icon: AppIcon) {
        if (_selected.value == icon) return
        _selected.value = icon
        viewModelScope.launch(Dispatchers.IO) {
            applyLock.withLock {
                if (_selected.value != icon || applied == icon) return@withLock
                runCatching { switcher.apply(icon) }
                    .onSuccess {
                        applied = icon
                        _events.send(AppIconEvent.Changed(icon))
                    }
                    .onFailure { error ->
                        Timber.w(error, "Could not switch the app icon to %s", icon)
                        _selected.value = applied
                        _events.send(AppIconEvent.Failed)
                    }
            }
        }
    }
}
