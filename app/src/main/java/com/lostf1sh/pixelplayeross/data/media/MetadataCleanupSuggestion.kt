package com.lostf1sh.pixelplayeross.data.media

import com.lostf1sh.pixelplayeross.data.playlist.nlp.LocalMetadataHeuristics

/**
 * Offline cleanup of a song's title, artist and album: collapsed whitespace and title case for
 * values typed in all capitals or all lowercase. A null field is already clean and keeps its value.
 */
data class MetadataCleanupSuggestion(
    val title: String?,
    val artist: String?,
    val album: String?,
) {
    companion object {
        /** The cleanup for these values, or null when every field is already clean. */
        fun of(title: String, artist: String, album: String): MetadataCleanupSuggestion? {
            val suggestion = MetadataCleanupSuggestion(
                title = cleaned(title),
                artist = cleaned(artist),
                album = cleaned(album),
            )
            return suggestion.takeIf { it.title != null || it.artist != null || it.album != null }
        }

        private fun cleaned(value: String): String? =
            LocalMetadataHeuristics.cleanField(value).takeIf { it.isNotBlank() && it != value }
    }
}
