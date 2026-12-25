package com.pixel.player.data.network.lyrics

import com.google.gson.annotations.SerializedName

/**
 * Represents the response from the LRCLIB API.
 * Contains the song's lyrics in both plain and synced formats.
 */
data class LrcLibResponse(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,
    @SerializedName("artistName") val artistName: String,
    @SerializedName("albumName") val albumName: String,
    @SerializedName("duration") val duration: Double,
    @SerializedName("plainLyrics") val plainLyrics: String?,
    @SerializedName("syncedLyrics") val syncedLyrics: String?,
    @SerializedName("lyricsfile") val lyricsfile: String? = null,
) {
    // Gson creates the object without running initializers, so this cannot be a lazy delegate.
    @Transient
    private var convertedLyricsfile: String? = null

    /** [lyricsfile] as enhanced LRC, empty when it has no timed lines: untimed records have one too. */
    private val timedLyricsfile: String
        get() = convertedLyricsfile
            ?: LyricsfileParser.toEnhancedLrc(lyricsfile).orEmpty().also { convertedLyricsfile = it }

    val hasSyncedContent: Boolean
        get() = !syncedLyrics.isNullOrBlank() || timedLyricsfile.isNotEmpty()

    internal fun preferredLyricsContent(): String? =
        timedLyricsfile.takeIf { it.isNotEmpty() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
            ?: plainLyrics?.takeIf { it.isNotBlank() }
}
