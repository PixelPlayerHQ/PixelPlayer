package com.pixel.player.data.equalizer

import androidx.compose.runtime.Immutable
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.di.AppScope
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/** The presets the user can pick from: [saved] ones, and the ids [pinned] to the equalizer screen. */
@Immutable
data class EqualizerPresets(
    val saved: ImmutableList<EqualizerPreset> = persistentListOf(),
    val pinned: ImmutableList<String> = EqualizerPreset.ALL_PRESETS.map { it.name }.toImmutableList(),
)

/**
 * Edits the graphic equalizer and the simple effects: applies every change to playback at once
 * and stores it when the gesture ends. Preferences are only read to restore; after that the
 * state here and in [EqualizerManager] is the truth, so a store write can never overwrite an
 * edit. Writes run in the app scope and store the latest state, so leaving a screen loses nothing.
 *
 * Main thread only, apart from [restore] and [reload].
 */
@Singleton
class GraphicEqController @Inject constructor(
    private val manager: EqualizerManager,
    private val preferences: EqualizerPreferencesRepository,
    @param:AppScope private val scope: CoroutineScope,
) {
    private val persistLock = Mutex()

    private val _editor = MutableStateFlow<EqualizerEditor?>(null)
    /** Null until [restore] has run; edits before that are ignored. */
    val editor: StateFlow<EqualizerEditor?> = _editor.asStateFlow()

    /** Loaded for as long as the app runs, so a screen opens on the active preset's own name. */
    val presets: StateFlow<EqualizerPresets> =
        combine(preferences.customPresetsFlow, preferences.pinnedPresetsFlow) { saved, pinned ->
            EqualizerPresets(saved.toImmutableList(), pinned.toImmutableList())
        }.stateIn(scope, SharingStarted.Eagerly, EqualizerPresets())

    suspend fun restore() {
        manager.restoreFromPreferences()
        if (_editor.value == null) _editor.compareAndSet(null, storedEditor())
    }

    /** Plays what is stored, after something else (a restored backup) replaced the store. */
    suspend fun reload() {
        manager.reloadFromPreferences()
        _editor.value = storedEditor()
    }

    private suspend fun storedEditor(): EqualizerEditor {
        val draft = preferences.equalizerCustomBandsFlow.first()
        val preset = EqualizerPreset.resolve(
            name = preferences.equalizerPresetFlow.first(),
            customBands = draft,
            customPresets = preferences.customPresetsFlow.first(),
        )
        return EqualizerEditor(
            curve = EqualizerCurve(preset.name, manager.personalSettings.value.bandLevelsDb),
            customDraft = draft,
        )
    }

    fun setEnabled(enabled: Boolean) {
        // Changing the equalizer means hearing the change, so a playlist preset steps aside.
        manager.setPlaylistPresetSuspended(true)
        manager.setEnabled(enabled)
        persist { preferences.setEqualizerEnabled(manager.personalSettings.value.equalizerEnabled) }
    }

    /** Live while dragging; [endGesture] stores it and makes the whole gesture one undo step. */
    fun setBand(band: Int, db: Int) {
        val current = _editor.value ?: return
        val next = current.withBand(band, db)
        if (next === current) return
        _editor.value = next
        manager.setPlaylistPresetSuspended(true)
        manager.setBandLevel(band, next.curve.bands[band])
    }

    fun endGesture() {
        val current = _editor.value ?: return
        if (current.gestureStart == null) return
        _editor.value = current.withGestureEnded()
        persistCurve()
    }

    /** Plays [preset]; picking Custom plays the user's own curve. */
    fun select(preset: EqualizerPreset) {
        val next = (_editor.value ?: return).withPreset(preset.name, preset.bandLevels)
        play(next)
        // A curve that shapes the sound should be audible as soon as it is picked;
        // leaving the equalizer off made it look broken.
        val enabled = manager.personalSettings.value.equalizerEnabled
        if (EqualizerPreset.shouldEnableEqualizerForBands(next.curve.bands, enabled)) setEnabled(true)
    }

    fun undo() {
        val current = _editor.value ?: return
        play(current.undone())
    }

    fun saveAs(label: String) {
        endGesture()
        val current = _editor.value ?: return
        val preset = EqualizerPreset.saved(label, current.curve.bands)
        scope.launch {
            val saved = persistLock.withLock {
                storing("Preset not saved") { preferences.savePinAndActivateCustomPreset(preset, current.customDraft) }
            }
            if (saved) _editor.value?.let { play(it.withPreset(preset.name, preset.bandLevels)) }
        }
    }

    /** Stores the curve being edited into the saved preset [presetId] and plays that preset. */
    fun updateSaved(presetId: String) {
        val current = _editor.value ?: return
        val bands = current.curve.bands
        persist { preferences.updateCustomPresetBands(presetId, bands) }
        play(current.withPresetUpdated(presetId, bands))
    }

    fun renameSaved(presetId: String, label: String) =
        persist { storing("Preset not renamed") { preferences.renameCustomPreset(presetId, label) } }

    fun deleteSaved(presetId: String) {
        persist { preferences.deleteCustomPreset(presetId) }
        _editor.value?.let { play(it.withoutPreset(presetId), suspendPlaylistPreset = false) }
    }

    fun setPinnedPresets(presetIds: List<String>) = persist { preferences.setPinnedPresets(presetIds) }

    fun setPresetPinned(presetId: String, isPinned: Boolean) =
        persist { preferences.setPresetPinned(presetId, isPinned) }

    /** 0 switches bass boost off. Live while dragging; [storeBassBoost] stores what it ended on. */
    fun setBassBoost(strength: Int) = manager.setBassBoost(strength)

    fun storeBassBoost() = persist { preferences.setBassBoost(it.bassBoostEnabled, it.bassBoostStrength) }

    /** 0 switches the virtualizer off. Live while dragging; [storeVirtualizer] stores what it ended on. */
    fun setVirtualizer(strength: Int) = manager.setVirtualizer(strength)

    fun storeVirtualizer() = persist { preferences.setVirtualizer(it.virtualizerEnabled, it.virtualizerStrength) }

    /** Gain in millibels; 0 switches loudness off. Live while dragging; [storeLoudness] stores what it ended on. */
    fun setLoudness(gainMb: Int) = manager.setLoudness(gainMb)

    fun storeLoudness() = persist { preferences.setLoudness(it.loudnessEnabled, it.loudnessGainMb) }

    private fun play(next: EqualizerEditor, suspendPlaylistPreset: Boolean = true) {
        _editor.value = next
        if (suspendPlaylistPreset) manager.setPlaylistPresetSuspended(true)
        manager.setBands(next.curve.bands)
        persistCurve()
    }

    private fun persistCurve() = persist {
        _editor.value?.let { preferences.storeCurve(it.curve.presetId, it.customDraft) }
    }

    private fun persist(write: suspend (AudioEffectsSettings) -> Unit) {
        scope.launch { persistLock.withLock { write(manager.personalSettings.value) } }
    }

    private inline fun storing(failure: String, write: () -> Unit): Boolean = try {
        write()
        true
    } catch (e: IllegalArgumentException) {
        Timber.w(e, failure)
        false
    } catch (e: IOException) {
        Timber.w(e, failure)
        false
    }
}
