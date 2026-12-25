package com.pixel.player.presentation.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.loudness.LoudnessScanProgress
import com.pixel.player.data.loudness.LoudnessScanScheduler
import com.pixel.player.data.loudness.LoudnessStore
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

/** Backs the "Analyze now" row: scan progress and how many songs have a measured loudness. */
@HiltViewModel
class LoudnessScanViewModel @Inject constructor(
    private val scheduler: LoudnessScanScheduler,
    store: LoudnessStore,
) : ViewModel() {

    val progress: StateFlow<LoudnessScanProgress?> = scheduler.progress
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val isWaitingForBattery: StateFlow<Boolean> = scheduler.isWaitingForBattery
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    val measuredCount: StateFlow<Int> = store.measuredCount

    init {
        viewModelScope.launch(Dispatchers.IO) { store.load() }
    }

    /** Returns whether the scan can start now; otherwise it waits until the battery isn't low. */
    fun scanNow(): Boolean {
        scheduler.scanNow()
        return !scheduler.isBatteryLow()
    }
}
