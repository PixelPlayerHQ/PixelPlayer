package com.lostf1sh.pixelplayeross.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Navidrome/Subsonic transcoding choices. They live in the app DataStore, so settings backups
 * carry them. A user preference rather than per-server state: every connected server uses it.
 */
@Singleton
class NavidromeStreamingPreferencesRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    /** Which of the three profiles a setter changes. */
    enum class Target(internal val formatKey: Preferences.Key<String>, internal val bitRateKey: Preferences.Key<Int>) {
        UNMETERED(
            stringPreferencesKey("navidrome_transcode_unmetered_format"),
            intPreferencesKey("navidrome_transcode_unmetered_bitrate")
        ),
        METERED(
            stringPreferencesKey("navidrome_transcode_metered_format"),
            intPreferencesKey("navidrome_transcode_metered_bitrate")
        ),
        DOWNLOAD(
            stringPreferencesKey("navidrome_transcode_download_format"),
            intPreferencesKey("navidrome_transcode_download_bitrate")
        )
    }

    val settingsFlow: Flow<NavidromeTranscodeSettings> = dataStore.data
        .map { prefs ->
            NavidromeTranscodeSettings(
                unmetered = prefs.profile(Target.UNMETERED),
                metered = prefs.profile(Target.METERED),
                download = prefs.profile(Target.DOWNLOAD)
            )
        }
        .distinctUntilChanged()

    /** Applies [change] to [target]'s stored profile in one DataStore transaction. */
    suspend fun updateProfile(target: Target, change: (NavidromeTranscodeProfile) -> NavidromeTranscodeProfile) {
        dataStore.edit { prefs ->
            val profile = change(prefs.profile(target))
            prefs[target.formatKey] = profile.format.storageKey
            prefs[target.bitRateKey] = profile.bitRateKbps
        }
    }

    private fun Preferences.profile(target: Target): NavidromeTranscodeProfile =
        NavidromeTranscodeProfile.of(this[target.formatKey], this[target.bitRateKey])
}
