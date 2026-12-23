package com.pixel.player.data.equalizer

import androidx.compose.runtime.Immutable
import kotlinx.serialization.Serializable
import java.util.UUID

/**
 * Represents an equalizer preset with predefined band values.
 * Band order: 60Hz, 230Hz, 910Hz, 4kHz, 14kHz
 * Values are in millibels (-1500 to +1500 typically, but normalized to -15 to +15 for UI)
 *
 * [name] is the preset's stable id: what the active preset, pinned presets and playlist
 * assignments refer to. Built-ins use fixed ids, saved presets [SAVED_ID_PREFIX] ids that never
 * change on rename. [displayName] is the name the user gave a saved preset; the interface shows
 * built-ins under their translated names.
 */
@Serializable
@Immutable
data class EqualizerPreset(
    val name: String,
    val displayName: String,
    val bandLevels: List<Int>,
    val isCustom: Boolean = false
) {
    companion object {
        val BAND_FREQUENCIES = listOf("31Hz", "62Hz", "125Hz", "250Hz", "500Hz", "1kHz", "2kHz", "4kHz", "8kHz", "16kHz")
        
        val FLAT = EqualizerPreset(
            name = "flat",
            displayName = "Flat",
            bandLevels = listOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        )
        
        val ROCK = EqualizerPreset(
            name = "rock",
            displayName = "Rock",
            bandLevels = listOf(5, 4, 3, 1, -1, -1, 1, 3, 4, 5)
        )
        
        val POP = EqualizerPreset(
            name = "pop",
            displayName = "Pop",
            bandLevels = listOf(-1, 2, 4, 5, 5, 4, 2, 1, 2, 2)
        )
        
        val HIP_HOP = EqualizerPreset(
            name = "hip_hop",
            displayName = "Hip Hop",
            bandLevels = listOf(6, 8, 4, 1, -1, -1, 1, 1, 3, 4)
        )
        
        val JAZZ = EqualizerPreset(
            name = "jazz",
            displayName = "Jazz",
            bandLevels = listOf(3, 2, 1, 2, -1, -1, 0, 2, 3, 4)
        )
        
        val CLASSICAL = EqualizerPreset(
            name = "classical",
            displayName = "Classical",
            bandLevels = listOf(4, 3, 2, 1, -1, -1, 0, 2, 4, 4)
        )
        
        val ELECTRONIC = EqualizerPreset(
            name = "electronic",
            displayName = "Electronic",
            bandLevels = listOf(5, 6, 2, 0, -1, 1, 0, 2, 6, 7)
        )
        
        val BASS_BOOST = EqualizerPreset(
            name = "bass_boost",
            displayName = "Bass Boost",
            bandLevels = listOf(7, 9, 6, 3, 0, 0, 0, 0, 0, 0)
        )
        
        val TREBLE_BOOST = EqualizerPreset(
            name = "treble_boost",
            displayName = "Treble Boost",
            bandLevels = listOf(0, 0, 0, 0, 0, 1, 3, 6, 8, 9)
        )
        
        val VOCAL = EqualizerPreset(
            name = "vocal",
            displayName = "Vocal",
            bandLevels = listOf(-3, -2, -1, 2, 5, 6, 5, 3, 1, 0)
        )
        
        fun custom(bandLevels: List<Int>) = EqualizerPreset(
            name = "custom",
            displayName = "Custom",
            bandLevels = bandLevels,
            isCustom = true
        )

        const val SAVED_ID_PREFIX = "saved:"

        /** A new saved preset with a fresh stable id. */
        fun saved(label: String, bandLevels: List<Int>) = EqualizerPreset(
            name = SAVED_ID_PREFIX + UUID.randomUUID(),
            displayName = label.trim(),
            bandLevels = bandLevels,
            isCustom = true
        )

        /**
         * Stable id for a preset saved by versions that used the label as id. Derived from the
         * label, so old backups restored more than once map to the same id.
         */
        fun legacySavedId(name: String): String =
            SAVED_ID_PREFIX + UUID.nameUUIDFromBytes(name.toByteArray(Charsets.UTF_8))

        /** Whether a saved preset other than [exceptId] already uses [label], ignoring case and padding. */
        fun isLabelTaken(savedPresets: List<EqualizerPreset>, label: String, exceptId: String? = null): Boolean {
            val trimmed = label.trim()
            return savedPresets.any { it.name != exceptId && it.displayName.trim().equals(trimmed, ignoreCase = true) }
        }
        
        val ALL_PRESETS = listOf(
            FLAT, ROCK, POP, HIP_HOP, JAZZ, CLASSICAL, ELECTRONIC, BASS_BOOST, TREBLE_BOOST, VOCAL
        )
        
        fun fromName(name: String): EqualizerPreset {
            return ALL_PRESETS.find { it.name == name } ?: FLAT
        }

        /**
         * Picking a preset that actually shapes the sound is a request to hear it, so it
         * switches the equalizer on when it was off. Without this the bands move on screen
         * while the audio stays untouched, which reads as "the equalizer does not work".
         * A flat curve changes nothing audible either way, so it leaves the power state alone.
         * [bandLevels] are the bands that will play (the Custom draft when Custom is picked).
         */
        fun shouldEnableEqualizerForBands(bandLevels: List<Int>, isEnabled: Boolean): Boolean =
            !isEnabled && bandLevels.any { it != 0 }

        /** Resolves a persisted preset name, including user-saved presets, to its bands. */
        fun resolve(
            name: String,
            customBands: List<Int>,
            customPresets: List<EqualizerPreset>
        ): EqualizerPreset = if (name == "custom") {
            custom(customBands)
        } else {
            customPresets.find { it.name == name } ?: fromName(name)
        }
    }
}
