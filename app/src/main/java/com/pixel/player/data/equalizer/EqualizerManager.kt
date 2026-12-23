package com.pixel.player.data.equalizer

import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Live effect settings for the software DSP. Every player's [EqualizerAudioSink] reads [settings]
 * on its playback thread, so changes apply to both crossfade players in any output mode, with no
 * audio session or device effect support involved.
 *
 * [personalSettings] are the user's own settings. A playlist preset replaces only their curve in
 * [settings] while that playlist plays; the personal settings are never rewritten by it.
 */
@Singleton
class EqualizerManager @Inject constructor(
    private val preferences: EqualizerPreferencesRepository
) {

    private val lock = Any()

    private val _personalSettings = MutableStateFlow(AudioEffectsSettings())
    /** The user's own settings: what the equalizer screen edits and stores. */
    val personalSettings: StateFlow<AudioEffectsSettings> = _personalSettings.asStateFlow()

    private val _settings = MutableStateFlow(AudioEffectsSettings())
    /** What playback hears: [personalSettings] with an active playlist preset's curve. */
    val settings: StateFlow<AudioEffectsSettings> = _settings.asStateFlow()

    private val _playlistPreset = MutableStateFlow<PlaylistPresetOverride?>(null)
    /** Preset assigned to the playlist that is playing, or null outside an assigned playlist. */
    val playlistPreset: StateFlow<PlaylistPresetOverride?> = _playlistPreset.asStateFlow()

    private val _isBeingEdited = MutableStateFlow(false)
    /** An effects screen is in front; playback then lets changes through sooner. */
    val isBeingEdited: StateFlow<Boolean> = _isBeingEdited.asStateFlow()

    private val restoreLock = Mutex()
    private var restored = false

    // Guarded by [lock].
    private var comparingOriginal = false
    private var openEditors = 0

    /**
     * Loads the stored settings once per process. Later calls are no-ops so a screen opening
     * cannot roll back changes that are still waiting to be persisted.
     */
    suspend fun restoreFromPreferences() = restoreLock.withLock {
        if (!restored) loadFromPreferences()
    }

    /** Replaces the live settings with the stored ones after a backup rewrote the store. */
    suspend fun reloadFromPreferences() = restoreLock.withLock { loadFromPreferences() }

    private suspend fun loadFromPreferences() {
        preferences.migratePresetIdentifiers()
        val presetName = preferences.equalizerPresetFlow.first()
        val bands = when (presetName) {
            "custom" -> preferences.equalizerCustomBandsFlow.first()
            else -> preferences.customPresetsFlow.first().find { it.name == presetName }?.bandLevels
                ?: EqualizerPreset.fromName(presetName).bandLevels
        }
        val stored = AudioEffectsSettings(
            equalizerEnabled = preferences.equalizerEnabledFlow.first(),
            bandLevelsDb = bands.toBands(),
            bassBoostEnabled = preferences.bassBoostEnabledFlow.first(),
            bassBoostStrength = preferences.bassBoostStrengthFlow.first(),
            virtualizerEnabled = preferences.virtualizerEnabledFlow.first(),
            virtualizerStrength = preferences.virtualizerStrengthFlow.first(),
            loudnessEnabled = preferences.loudnessEnhancerEnabledFlow.first(),
            loudnessGainMb = preferences.loudnessEnhancerStrengthFlow.first(),
            parametricEq = preferences.parametricEqFlow.first(),
            headphoneCorrection = preferences.headphoneCorrectionFlow.first(),
            crossfeedEnabled = preferences.crossfeedEnabledFlow.first(),
            crossfeedLevel = preferences.crossfeedLevelFlow.first(),
            nightModeEnabled = preferences.nightModeEnabledFlow.first(),
            nightModePreset = preferences.nightModePresetFlow.first(),
        )
        updatePersonal { stored }
        restored = true
    }

    fun setEnabled(enabled: Boolean) = updatePersonal { it.copy(equalizerEnabled = enabled) }

    fun setBandLevel(bandIndex: Int, level: Int) = updatePersonal { current ->
        val bands = current.bandLevelsDb
        if (bandIndex !in bands.indices) return@updatePersonal current
        val clamped = level.coerceIn(-EqualizerDsp.MAX_BAND_DB, EqualizerDsp.MAX_BAND_DB)
        current.copy(bandLevelsDb = bands.toMutableList().also { it[bandIndex] = clamped })
    }

    fun setBands(bands: List<Int>) = updatePersonal { it.copy(bandLevelsDb = bands.toBands()) }

    /** 0..1000; 0 switches the effect off. */
    fun setBassBoost(strength: Int) = updatePersonal {
        val clamped = strength.coerceIn(0, 1000)
        it.copy(bassBoostEnabled = clamped > 0, bassBoostStrength = clamped)
    }

    /** 0..1000; 0 switches the effect off. */
    fun setVirtualizer(strength: Int) = updatePersonal {
        val clamped = strength.coerceIn(0, 1000)
        it.copy(virtualizerEnabled = clamped > 0, virtualizerStrength = clamped)
    }

    /** Loudness gain in millibels, 0..1000 (0..10 dB); 0 switches the effect off. */
    fun setLoudness(gainMb: Int) = updatePersonal {
        val clamped = gainMb.coerceIn(0, 1000)
        it.copy(loudnessEnabled = clamped > 0, loudnessGainMb = clamped)
    }

    fun setParametricEq(eq: ParametricEq) = updatePersonal { it.copy(parametricEq = eq.sanitized()) }

    fun setHeadphoneCorrection(correction: HeadphoneCorrection) =
        updatePersonal { it.copy(headphoneCorrection = correction.sanitized()) }

    fun setCrossfeed(enabled: Boolean, level: CrossfeedLevel) =
        updatePersonal { it.copy(crossfeedEnabled = enabled, crossfeedLevel = level) }

    fun setNightMode(enabled: Boolean, preset: NightModePreset) =
        updatePersonal { it.copy(nightModeEnabled = enabled, nightModePreset = preset) }

    /**
     * Sets the preset assigned to the playlist that is playing, or clears it with a null
     * [playlistId] or [preset]. Staying in the same playlist with the same preset keeps a
     * suspension; entering a playlist (again) or a different preset starts unsuspended.
     */
    fun setPlaylistPreset(playlistId: String?, preset: EqualizerPreset?) {
        synchronized(lock) {
            val current = _playlistPreset.value
            val next = when {
                playlistId == null || preset == null -> null
                current != null && current.playlistId == playlistId && current.preset.name == preset.name ->
                    current.copy(preset = preset)
                else -> PlaylistPresetOverride(playlistId, preset)
            }
            if (next == current) return
            _playlistPreset.value = next
            publish()
        }
    }

    /**
     * While [comparing], playback hears the music with every effect at neutral. The effects stay
     * switched on, so playback keeps its processing path and switching back is seamless.
     */
    fun setComparingOriginal(comparing: Boolean) {
        synchronized(lock) {
            if (comparingOriginal == comparing) return
            comparingOriginal = comparing
            publish()
        }
    }

    /** An effects screen came to the front; [endEditing] when it leaves. Screens may overlap briefly. */
    fun beginEditing() = countEditors(1)

    fun endEditing() = countEditors(-1)

    private fun countEditors(change: Int) {
        synchronized(lock) {
            openEditors += change
            _isBeingEdited.value = openEditors > 0
        }
    }

    /** Switches between the playlist preset and the user's own settings without forgetting either. */
    fun setPlaylistPresetSuspended(suspended: Boolean) {
        synchronized(lock) {
            val current = _playlistPreset.value ?: return
            if (current.suspended == suspended) return
            _playlistPreset.value = current.copy(suspended = suspended)
            publish()
        }
    }

    private inline fun updatePersonal(transform: (AudioEffectsSettings) -> AudioEffectsSettings) {
        synchronized(lock) {
            _personalSettings.value = transform(_personalSettings.value)
            publish()
        }
    }

    private fun publish() {
        val personal = _personalSettings.value
        val override = _playlistPreset.value?.takeUnless { it.suspended }
        val effective = if (override == null) {
            personal
        } else {
            personal.copy(equalizerEnabled = true, bandLevelsDb = override.preset.bandLevels.toBands())
        }
        _settings.value = if (comparingOriginal) effective.copy(comparingOriginal = true) else effective
    }

    /** Presets saved by older versions can have fewer bands; missing ones are flat. */
    private fun List<Int>.toBands(): List<Int> = List(EqualizerDsp.BAND_COUNT) { getOrElse(it) { 0 } }
}
