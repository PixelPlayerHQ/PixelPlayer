package com.pixel.player.data.equalizer

import androidx.compose.runtime.Immutable

/**
 * Equalizer presets attached to playlists, read from one preferences revision together with the
 * saved presets they can point at. Presets are referenced by their stable id
 * ([EqualizerPreset.name]), so editing or renaming a saved preset is picked up without touching
 * the assignment.
 *
 * @param presetNames playlist id to preset id.
 */
@Immutable
data class PlaylistEqAssignments(
    val presetNames: Map<String, String> = emptyMap(),
    val customPresets: List<EqualizerPreset> = emptyList(),
) {
    /** Preset to hear while [playlistId] plays; null when none is assigned or it no longer exists. */
    fun presetFor(playlistId: String?): EqualizerPreset? {
        val name = playlistId?.let(presetNames::get) ?: return null
        // Saved presets shadow built-ins of the same name.
        return customPresets.find { it.name == name }
            ?: EqualizerPreset.ALL_PRESETS.find { it.name == name }
    }
}

/**
 * A playlist preset that replaces the user's own equalizer curve while [playlistId] plays.
 *
 * @param suspended the user switched back to their own settings for this playlist session.
 */
@Immutable
data class PlaylistPresetOverride(
    val playlistId: String,
    val preset: EqualizerPreset,
    val suspended: Boolean = false,
) {
    /** Same playlist with the same preset, whose bands may have been edited meanwhile. */
    internal fun isSameSessionAs(other: PlaylistPresetOverride): Boolean =
        playlistId == other.playlistId && preset.name == other.preset.name
}
