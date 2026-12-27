package com.pixel.player.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.pow

/**
 * How loud 5.1 and 7.1 songs play in stereo, as [gainDb] over the mix that can never clip. The
 * louder levels go through a soft limiter.
 */
enum class SurroundDownmixLevel(val storageKey: String, val gainDb: Double) {
    CLIP_SAFE("clip_safe", 0.0),
    BALANCED("balanced", 4.6),
    FULL("full", 7.7);

    val gain: Double = 10.0.pow(gainDb / 20.0)

    companion object {
        fun fromStorageKey(key: String?): SurroundDownmixLevel =
            entries.firstOrNull { it.storageKey == key } ?: CLIP_SAFE
    }
}

/** Keeps [level] in memory, because the playback threads read it for every buffer. */
@Singleton
class SurroundDownmixPreferences @Inject constructor(
    private val dataStore: DataStore<Preferences>,
    @AppScope scope: CoroutineScope
) {
    val level: StateFlow<SurroundDownmixLevel> = dataStore.data
        .map { SurroundDownmixLevel.fromStorageKey(it[LEVEL]) }
        .stateIn(scope, SharingStarted.Eagerly, SurroundDownmixLevel.CLIP_SAFE)

    suspend fun setLevel(level: SurroundDownmixLevel) {
        dataStore.edit { it[LEVEL] = level.storageKey }
    }

    private companion object {
        val LEVEL = stringPreferencesKey("surround_downmix_level")
    }
}
