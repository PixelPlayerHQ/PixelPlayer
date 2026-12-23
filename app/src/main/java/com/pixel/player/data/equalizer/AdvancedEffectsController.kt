package com.pixel.player.data.equalizer

import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Applies the parametric EQ, headphone correction, crossfeed and night mode to playback at once
 * and stores them. Writes run in the app scope, so leaving a screen mid-edit loses nothing, and
 * each write stores the latest state, so out-of-order writes still end on what the user chose.
 */
@Singleton
class AdvancedEffectsController @Inject constructor(
    private val manager: EqualizerManager,
    private val preferences: EqualizerPreferencesRepository,
    @param:AppScope private val scope: CoroutineScope,
) {
    private val persistLock = Mutex()

    /** The user's own settings (no playlist preset or A/B comparison applied). */
    val settings: StateFlow<AudioEffectsSettings> get() = manager.personalSettings

    fun beginEditing() = manager.beginEditing()

    fun endEditing() = manager.endEditing()

    suspend fun restore() = manager.restoreFromPreferences()

    /** Plays [eq] at once; stores it unless [persist] is false (live slider drags). */
    fun setParametricEq(eq: ParametricEq, persist: Boolean = true) {
        manager.setParametricEq(eq)
        if (persist) persistParametricEq()
    }

    /** Stores the parametric EQ that is playing, e.g. once a drag ends. */
    fun persistParametricEq() = persist { preferences.setParametricEq(it.parametricEq) }

    fun setHeadphoneCorrection(correction: HeadphoneCorrection) {
        manager.setHeadphoneCorrection(correction)
        persist { preferences.setHeadphoneCorrection(it.headphoneCorrection) }
    }

    fun setCrossfeed(enabled: Boolean, level: CrossfeedLevel) {
        manager.setCrossfeed(enabled, level)
        persist { preferences.setCrossfeed(it.crossfeedEnabled, it.crossfeedLevel) }
    }

    fun setNightMode(enabled: Boolean, preset: NightModePreset) {
        manager.setNightMode(enabled, preset)
        persist { preferences.setNightMode(it.nightModeEnabled, it.nightModePreset) }
    }

    private fun persist(write: suspend (AudioEffectsSettings) -> Unit) {
        scope.launch { persistLock.withLock { write(manager.personalSettings.value) } }
    }
}
