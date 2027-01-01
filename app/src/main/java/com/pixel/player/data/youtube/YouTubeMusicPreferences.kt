package com.pixel.player.data.youtube

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import java.time.YearMonth
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

enum class YouTubeAudioQuality {
    /** About 50 kbit/s. */
    LOW,

    /** About 70 kbit/s Opus, or 130 kbit/s AAC for a song without it. */
    MEDIUM,

    /** The best there is without an account, about 130 to 160 kbit/s. */
    HIGH,
}

/** What streaming has used in one month, by the kind of network. */
@Immutable
data class YouTubeDataUsage(val wifiBytes: Long = 0L, val mobileBytes: Long = 0L)

/** Settings of the YouTube Music beta, in the shared settings store. */
@Singleton
class YouTubeMusicPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
) {
    private object Keys {
        val ENABLED = booleanPreferencesKey("youtube_music_enabled")
        val WIFI_QUALITY = stringPreferencesKey("youtube_music_wifi_quality")
        val MOBILE_QUALITY = stringPreferencesKey("youtube_music_mobile_quality")
        val PREFER_OWN_FILES = booleanPreferencesKey("youtube_music_prefer_own_files")
        val STATIONS_FROM_HISTORY = booleanPreferencesKey("youtube_music_stations_from_history")
        val SIGN_IN_HINT_DISMISSED = booleanPreferencesKey("youtube_music_sign_in_hint_dismissed")
        val USAGE_MONTH = stringPreferencesKey("youtube_music_usage_month")
        val USAGE_WIFI_BYTES = longPreferencesKey("youtube_music_usage_wifi_bytes")
        val USAGE_MOBILE_BYTES = longPreferencesKey("youtube_music_usage_mobile_bytes")
    }

    /** Nothing contacts YouTube while this is false. */
    val enabled: Flow<Boolean> = setting { it[Keys.ENABLED] ?: false }

    /** For networks that are not metered, and for downloads. */
    val wifiQuality: Flow<YouTubeAudioQuality> =
        setting { qualityOf(it[Keys.WIFI_QUALITY]) ?: YouTubeAudioQuality.HIGH }

    /** For metered networks, as Android rates them. */
    val mobileQuality: Flow<YouTubeAudioQuality> =
        setting { qualityOf(it[Keys.MOBILE_QUALITY]) ?: YouTubeAudioQuality.MEDIUM }

    val preferOwnFiles: Flow<Boolean> = setting { it[Keys.PREFER_OWN_FILES] ?: true }

    val stationsFromHistory: Flow<Boolean> = setting { it[Keys.STATIONS_FROM_HISTORY] ?: true }

    /** Whether Discover no longer suggests to sign in. */
    val signInHintDismissed: Flow<Boolean> = setting { it[Keys.SIGN_IN_HINT_DISMISSED] ?: false }

    /** What streaming has used in the current month. */
    val monthlyUsage: Flow<YouTubeDataUsage> = setting { it.usageIn(currentMonth()) }

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[Keys.ENABLED] = enabled }
    }

    suspend fun setWifiQuality(quality: YouTubeAudioQuality) {
        dataStore.edit { it[Keys.WIFI_QUALITY] = quality.name }
    }

    suspend fun setMobileQuality(quality: YouTubeAudioQuality) {
        dataStore.edit { it[Keys.MOBILE_QUALITY] = quality.name }
    }

    suspend fun setPreferOwnFiles(prefer: Boolean) {
        dataStore.edit { it[Keys.PREFER_OWN_FILES] = prefer }
    }

    suspend fun setStationsFromHistory(enabled: Boolean) {
        dataStore.edit { it[Keys.STATIONS_FROM_HISTORY] = enabled }
    }

    suspend fun dismissSignInHint() {
        dataStore.edit { it[Keys.SIGN_IN_HINT_DISMISSED] = true }
    }

    /** Adds to the current month; the first bytes of a new month replace the last one's. */
    internal suspend fun addUsage(wifiBytes: Long, mobileBytes: Long) {
        dataStore.edit { prefs ->
            val month = currentMonth()
            val usage = prefs.usageIn(month)
            prefs[Keys.USAGE_MONTH] = month
            prefs[Keys.USAGE_WIFI_BYTES] = usage.wifiBytes + wifiBytes
            prefs[Keys.USAGE_MOBILE_BYTES] = usage.mobileBytes + mobileBytes
        }
    }

    private fun <T> setting(read: (Preferences) -> T): Flow<T> = dataStore.data.map { read(it) }.distinctUntilChanged()

    private fun Preferences.usageIn(month: String): YouTubeDataUsage =
        if (this[Keys.USAGE_MONTH] != month) {
            YouTubeDataUsage()
        } else {
            YouTubeDataUsage(this[Keys.USAGE_WIFI_BYTES] ?: 0L, this[Keys.USAGE_MOBILE_BYTES] ?: 0L)
        }

    private fun currentMonth(): String = YearMonth.now().toString()

    private fun qualityOf(name: String?): YouTubeAudioQuality? =
        YouTubeAudioQuality.entries.firstOrNull { it.name == name }

    companion object {
        /** What this phone streamed, which means nothing on another one. */
        internal val USAGE_KEYS: Set<String> =
            setOf(Keys.USAGE_MONTH.name, Keys.USAGE_WIFI_BYTES.name, Keys.USAGE_MOBILE_BYTES.name)
    }
}
