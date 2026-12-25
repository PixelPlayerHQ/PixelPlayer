package com.pixel.player.data.equalizer

import androidx.compose.runtime.Immutable

/**
 * What the graphic equalizer plays: the active preset's id and its curve.
 *
 * @param editingPresetId the saved preset an unsaved curve was started from, until it is updated
 * or saved anew.
 */
@Immutable
data class EqualizerCurve(
    val presetId: String,
    val bands: List<Int>,
    val editingPresetId: String? = null,
)

/** What one undo brings back: the curve that played, and the user's own unsaved curve then. */
@Immutable
data class EqualizerUndoStep(val curve: EqualizerCurve, val customDraft: List<Int>)

/**
 * Editing rules of the graphic equalizer, free of playback and storage. Every operation returns
 * the next state, or this very instance when nothing changes.
 *
 * @param customDraft the user's own unsaved curve. Picking a preset plays that preset without
 * overwriting it.
 * @param gestureStart the state before the running gesture, which becomes one undo step.
 */
@Immutable
data class EqualizerEditor(
    val curve: EqualizerCurve,
    val customDraft: List<Int>,
    val undoSteps: List<EqualizerUndoStep> = emptyList(),
    val gestureStart: EqualizerUndoStep? = null,
) {
    val canUndo: Boolean get() = undoSteps.isNotEmpty()

    private val current: EqualizerUndoStep get() = EqualizerUndoStep(curve, customDraft)

    /** Sets one band as part of the running gesture; any edit turns the curve into Custom. */
    fun withBand(band: Int, db: Int): EqualizerEditor {
        val level = db.coerceIn(-EqualizerDsp.MAX_BAND_DB, EqualizerDsp.MAX_BAND_DB)
        if (band !in curve.bands.indices || curve.bands[band] == level) return this
        val bands = curve.bands.toMutableList().also { it[band] = level }
        val editing = curve.editingPresetId
            ?: curve.presetId.takeIf { it.startsWith(EqualizerPreset.SAVED_ID_PREFIX) }
        return copy(
            curve = EqualizerCurve(EqualizerPreset.CUSTOM_ID, bands, editing),
            customDraft = bands,
            gestureStart = gestureStart ?: current,
        )
    }

    fun withGestureEnded(): EqualizerEditor {
        val start = gestureStart ?: return this
        return copy(gestureStart = null, undoSteps = undoSteps.adding(start, next = curve))
    }

    fun withPreset(presetId: String, presetBands: List<Int>): EqualizerEditor {
        val ended = withGestureEnded()
        val bands = if (presetId == EqualizerPreset.CUSTOM_ID) customDraft else presetBands.toTenBands()
        val next = EqualizerCurve(presetId, bands)
        if (next == ended.curve) return ended
        return ended.copy(curve = next, undoSteps = ended.undoSteps.adding(ended.current, next))
    }

    fun undone(): EqualizerEditor {
        val ended = withGestureEnded()
        val previous = ended.undoSteps.lastOrNull() ?: return ended
        return ended.copy(
            curve = previous.curve,
            customDraft = previous.customDraft,
            undoSteps = ended.undoSteps.dropLast(1),
        )
    }

    /** [presetId] was given new bands: undo must not pass its old curve off as the stored preset. */
    fun withPresetUpdated(presetId: String, bands: List<Int>): EqualizerEditor {
        val ended = withGestureEnded()
        return ended.copy(
            undoSteps = ended.undoSteps.map { step ->
                if (step.curve.presetId == presetId) {
                    // A Custom curve is always the draft as well.
                    EqualizerUndoStep(
                        curve = EqualizerCurve(EqualizerPreset.CUSTOM_ID, step.curve.bands, editingPresetId = presetId),
                        customDraft = step.curve.bands,
                    )
                } else {
                    step
                }
            },
        ).withPreset(presetId, bands)
    }

    /** [presetId] is gone: undo never brings it back, and playing it falls back to Flat. */
    fun withoutPreset(presetId: String): EqualizerEditor {
        val ended = withGestureEnded()
        fun EqualizerCurve.detached() = if (editingPresetId == presetId) copy(editingPresetId = null) else this
        return ended.copy(
            curve = if (ended.curve.presetId == presetId) {
                EqualizerCurve(EqualizerPreset.FLAT.name, EqualizerPreset.FLAT.bandLevels)
            } else {
                ended.curve.detached()
            },
            undoSteps = ended.undoSteps
                .filter { it.curve.presetId != presetId }
                .map { it.copy(curve = it.curve.detached()) },
        )
    }

    private fun List<EqualizerUndoStep>.adding(step: EqualizerUndoStep, next: EqualizerCurve): List<EqualizerUndoStep> =
        if (step.curve == next || step == lastOrNull()) this else (this + step).takeLast(UNDO_LIMIT)

    private companion object {
        const val UNDO_LIMIT = 30
    }
}

/** Curves saved by older versions can have fewer bands; missing ones are flat. */
internal fun List<Int>.toTenBands(): List<Int> =
    if (size == EqualizerDsp.BAND_COUNT) this else List(EqualizerDsp.BAND_COUNT) { getOrElse(it) { 0 } }
