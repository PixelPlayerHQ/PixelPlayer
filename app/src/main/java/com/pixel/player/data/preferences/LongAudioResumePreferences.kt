package com.pixel.player.data.preferences

import androidx.compose.runtime.Immutable
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

enum class LongAudioResumeMode(val storageKey: String) {
    OFF("off"),
    ASK("ask"),
    AUTOMATIC("automatic");

    companion object {
        fun fromStorageKey(key: String?): LongAudioResumeMode = entries.firstOrNull { it.storageKey == key } ?: OFF
    }
}

/** Whether long songs continue where they were left; [minMinutes] is the length that counts as long. */
@Immutable
data class LongAudioResumeSettings(
    val mode: LongAudioResumeMode = LongAudioResumeMode.OFF,
    val minMinutes: Int = DEFAULT_MIN_MINUTES,
    val rewindSeconds: Int = DEFAULT_REWIND_SECONDS,
) {
    val isOn: Boolean get() = mode != LongAudioResumeMode.OFF

    companion object {
        const val MIN_MINUTES_STEP = 10
        const val DEFAULT_MIN_MINUTES = 20
        const val DEFAULT_REWIND_SECONDS = 5
        val MIN_MINUTES_RANGE = 10..180
        val REWIND_SECONDS_OPTIONS = listOf(0, 5, 10, 15, 30)

        fun sanitizeMinMinutes(minutes: Int?): Int =
            minutes?.takeIf { it in MIN_MINUTES_RANGE && it % MIN_MINUTES_STEP == 0 } ?: DEFAULT_MIN_MINUTES

        fun sanitizeRewindSeconds(seconds: Int?): Int =
            seconds?.takeIf { it in REWIND_SECONDS_OPTIONS } ?: DEFAULT_REWIND_SECONDS
    }
}

@Singleton
class LongAudioResumePreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val MODE = stringPreferencesKey("long_audio_resume_mode")
        val MIN_MINUTES = intPreferencesKey("long_audio_resume_min_minutes")
        val REWIND_SECONDS = intPreferencesKey("long_audio_resume_rewind_seconds")
    }

    val settings: Flow<LongAudioResumeSettings> = dataStore.data
        .map { preferences ->
            LongAudioResumeSettings(
                mode = LongAudioResumeMode.fromStorageKey(preferences[Keys.MODE]),
                minMinutes = LongAudioResumeSettings.sanitizeMinMinutes(preferences[Keys.MIN_MINUTES]),
                rewindSeconds = LongAudioResumeSettings.sanitizeRewindSeconds(preferences[Keys.REWIND_SECONDS])
            )
        }
        .distinctUntilChanged()

    suspend fun setMode(mode: LongAudioResumeMode) {
        dataStore.edit { it[Keys.MODE] = mode.storageKey }
    }

    suspend fun setMinMinutes(minutes: Int) {
        dataStore.edit { it[Keys.MIN_MINUTES] = LongAudioResumeSettings.sanitizeMinMinutes(minutes) }
    }

    suspend fun setRewindSeconds(seconds: Int) {
        dataStore.edit { it[Keys.REWIND_SECONDS] = LongAudioResumeSettings.sanitizeRewindSeconds(seconds) }
    }
}
