package com.pixel.player.presentation.components

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.pixel.player.R
import com.pixel.player.data.equalizer.EqualizerPreset

/** Translated name of a built-in preset, or null for one the user saved and named. */
@StringRes
internal fun builtInPresetLabelRes(presetId: String): Int? = when (presetId) {
    "flat" -> R.string.eq_preset_flat
    "rock" -> R.string.radio_genre_rock
    "pop" -> R.string.radio_genre_pop
    "hip_hop" -> R.string.radio_genre_hip_hop
    "jazz" -> R.string.radio_genre_jazz
    "classical" -> R.string.radio_genre_classical
    "electronic" -> R.string.radio_genre_electronic
    "bass_boost" -> R.string.presentation_batch_d_eq_bass_boost
    "treble_boost" -> R.string.eq_preset_treble_boost
    "vocal" -> R.string.eq_preset_vocal
    "custom" -> R.string.eq_preset_custom
    else -> null
}

/** The preset's name in the app language; saved presets keep the name the user gave them. */
@Composable
internal fun EqualizerPreset.label(): String =
    builtInPresetLabelRes(name)?.let { stringResource(it) } ?: displayName
