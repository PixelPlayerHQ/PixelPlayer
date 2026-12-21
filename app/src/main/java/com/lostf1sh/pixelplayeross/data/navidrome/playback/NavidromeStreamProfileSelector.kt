package com.lostf1sh.pixelplayeross.data.navidrome.playback

import android.content.Context
import android.net.ConnectivityManager
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.preferences.NavidromeStreamingPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/** Whether the active network is metered, as Android rates it (a Wi-Fi hotspot can be metered). */
@Singleton
class ActiveNetworkMeteredState @Inject constructor(@ApplicationContext context: Context) {
    private val connectivityManager =
        context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

    fun isMetered(): Boolean = connectivityManager.isActiveNetworkMetered
}

/**
 * Picks the transcoding profile for the next stream or download from the account's server
 * ([api]; null when unknown). Read once per track: a network change applies to the next track,
 * never in the middle of one.
 */
@Singleton
class NavidromeStreamProfileSelector @Inject constructor(
    private val preferences: NavidromeStreamingPreferencesRepository,
    private val network: ActiveNetworkMeteredState
) {
    suspend fun streamProfile(api: NavidromeApiService?): NavidromeTranscodeProfile =
        selectStreamProfile(preferences.settingsFlow.first(), network.isMetered(), api?.cachedCapabilities)

    suspend fun downloadProfile(api: NavidromeApiService?): NavidromeTranscodeProfile =
        preferences.settingsFlow.first().download.resolveFor(api?.cachedCapabilities)
}

internal fun selectStreamProfile(
    settings: NavidromeTranscodeSettings,
    metered: Boolean,
    capabilities: ServerCapabilities?
): NavidromeTranscodeProfile = settings.forNetwork(metered).resolveFor(capabilities)
