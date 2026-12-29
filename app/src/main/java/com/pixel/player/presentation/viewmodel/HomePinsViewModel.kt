package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.presentation.components.HomeMediaItem
import dagger.Lazy
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class HomePinsViewModel @Inject constructor(
    private val preferences: UserPreferencesRepository,
    private val resolver: Lazy<HomePinResolver>,
) : ViewModel() {
    // Menus only need membership. Resolve media only for a visible Home section with pins.
    @OptIn(ExperimentalCoroutinesApi::class)
    val items: StateFlow<ImmutableList<HomeMediaItem>> by lazy {
        preferences.homePinsFlow.flatMapLatest { pins ->
            if (pins.isEmpty()) flowOf(persistentListOf()) else resolver.get().observe(pins)
        }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), persistentListOf())
    }

    fun isPinned(pin: HomePin): Flow<Boolean> = preferences.homePinsFlow
        .map { pin in it }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    fun setPinned(pin: HomePin, pinned: Boolean) {
        viewModelScope.launch { preferences.setHomePinned(pin, pinned) }
    }
}
