package com.lostf1sh.pixelplayeross.presentation.navidrome.streaming

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamFormat
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeSettings
import com.lostf1sh.pixelplayeross.data.navidrome.playback.supportedTranscodeFormats
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.preferences.NavidromeStreamingPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.NavidromeStreamingPreferencesRepository.Target
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class NavidromeStreamingSettingsViewModel @Inject constructor(
    private val preferences: NavidromeStreamingPreferencesRepository,
    accounts: NavidromeAccounts
) : ViewModel() {

    val settings: StateFlow<NavidromeTranscodeSettings> = preferences.settingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), NavidromeTranscodeSettings())

    /**
     * Formats the connected servers transcode to (the settings apply to every server); every
     * format while a server's capabilities are unknown.
     */
    val supportedFormats: Set<NavidromeStreamFormat> = accounts.enabledRepositories.value
        .map { it.api.cachedCapabilities?.serverType?.supportedTranscodeFormats() }
        .takeIf { perServer -> perServer.isNotEmpty() && perServer.none { it == null } }
        ?.flatMapTo(LinkedHashSet()) { it.orEmpty() }
        ?: NavidromeStreamFormat.entries.filterNot { it == NavidromeStreamFormat.ORIGINAL }.toSet()

    fun setFormat(target: Target, format: NavidromeStreamFormat) = update(target) { it.copy(format = format) }

    fun setBitRate(target: Target, bitRateKbps: Int) = update(target) { it.copy(bitRateKbps = bitRateKbps) }

    private fun update(target: Target, change: (NavidromeTranscodeProfile) -> NavidromeTranscodeProfile) {
        viewModelScope.launch { preferences.updateProfile(target, change) }
    }
}
