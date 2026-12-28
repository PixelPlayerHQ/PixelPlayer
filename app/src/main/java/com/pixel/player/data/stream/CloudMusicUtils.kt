package com.pixel.player.data.stream

import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.worker.primaryAlbumArtistName
import com.pixel.player.utils.isSameArtistName
import com.pixel.player.utils.splitArtistsByDelimiters

/**
 * Shared data class for bulk sync operations across cloud music repositories.
 *
 * @property libraryError Why the library's songs could not be read, when only the playlists were synced.
 * @property playlistsError Why the playlists could not be read, when only the library was synced.
 */
data class BulkSyncResult(
    val playlistCount: Int,
    val syncedSongCount: Int,
    val failedPlaylistCount: Int,
    val libraryError: Throwable? = null,
    val playlistsError: Throwable? = null
)

/**
 * Shared utility functions for cloud music repositories.
 */
object CloudMusicUtils {

    private const val CJK_COMMA = "、"

    /**
     * Split a raw artist string like "A, B & C" or "1tbsp feat. Beaks" into individual names,
     * preserving protected band names (e.g. AC/DC, Tyler, The Creator, Earth, Wind & Fire).
     */
    fun parseArtistNames(
        rawArtist: String,
        artistDelimiters: List<String> = UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS,
        wordDelimiters: List<String> = UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS
    ): List<String> {
        if (rawArtist.isBlank()) return listOf("Unknown Artist")
        val effectiveDelimiters = if (CJK_COMMA in artistDelimiters) {
            artistDelimiters
        } else {
            artistDelimiters + CJK_COMMA
        }
        val parsed = rawArtist.splitArtistsByDelimiters(effectiveDelimiters, wordDelimiters)
            .filter { it.isNotBlank() }
        return if (parsed.isEmpty()) listOf("Unknown Artist") else parsed
    }
    /**
     * Primary artist a cloud album groups under in the Artists tab: splits [rawAlbumArtist]
     * using the same delimiter and band-protection rules as local sync, falling back to
     * [primaryArtistName] when missing or unknown.
     */
    fun resolveAlbumArtistGroupName(
        rawAlbumArtist: String?,
        trackArtists: List<String>,
        primaryArtistName: String,
        artistDelimiters: List<String> = UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS,
        wordDelimiters: List<String> = UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS
    ): String {
        val effectiveDelimiters = if (CJK_COMMA in artistDelimiters) {
            artistDelimiters
        } else {
            artistDelimiters + CJK_COMMA
        }
        return primaryAlbumArtistName(rawAlbumArtist, effectiveDelimiters, wordDelimiters)
            ?.let { name ->
                trackArtists.firstOrNull { isSameArtistName(it, name) } ?: name
            }
            ?: primaryArtistName
    }

    /**
     * Servers report a track without a disc tag as disc 0. Album screens treat a missing disc as
     * disc 1, so 0 is stored as null to keep those tracks in the first disc group.
     */
    fun normalizeDiscNumber(rawDiscNumber: Int): Int? = rawDiscNumber.takeIf { it > 0 }
}
