package com.pixel.player.data.worker

import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.extractArtistsFromTitle
import com.pixel.player.utils.isSameArtistName
import com.pixel.player.utils.splitArtistsByDelimiters
import kotlinx.coroutines.flow.first

/**
 * The artists credited by an artist name and a title, split by the user's settings the way the
 * library sync splits them. The first one is the primary artist; the list is never empty.
 */
internal suspend fun UserPreferencesRepository.creditedArtists(artist: String, title: String): List<ArtistRef> =
    collectArtistNames(
        rawArtistName = artist,
        title = title,
        artistDelimiters = artistDelimitersFlow.first(),
        wordDelimiters = artistWordDelimitersFlow.first(),
        extractFromTitle = extractArtistsFromTitleFlow.first()
    )
        .map(String::trim)
        .filter(String::isNotEmpty)
        .ifEmpty { listOf("Unknown Artist") }
        .mapIndexed { index, name -> ArtistRef(id = ArtistIds.forName(name), name = name, isPrimary = index == 0) }

internal fun collectArtistNames(
    rawArtistName: String,
    title: String,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList(),
    extractFromTitle: Boolean = true
): List<String> {
    return collectArtistNames(
        rawArtistNames = listOf(rawArtistName),
        title = title,
        artistDelimiters = artistDelimiters,
        wordDelimiters = wordDelimiters,
        extractFromTitle = extractFromTitle
    )
}

/**
 * The artist a song's album groups under in the Artists tab: the album artist tag's first
 * credited artist, split with the same delimiters as track artists, so "A feat. B" or "A x B"
 * joins A instead of becoming an artist of its own. Null when the tag is missing or unknown.
 */
internal fun primaryAlbumArtistName(
    albumArtist: String?,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList()
): String? {
    val tag = albumArtist?.trim()
        ?.takeIf { it.isNotEmpty() && !it.equals("<unknown>", ignoreCase = true) }
        ?: return null
    return tag.splitArtistsByDelimiters(artistDelimiters, wordDelimiters)
        .firstOrNull()
        ?.trim()
        ?.takeIf { it.isNotEmpty() }
        ?: tag
}

/**
 * Splits every ARTIST field, then keeps one spelling of each artist.
 * The physical tag order is retained, so the first value remains the primary artist.
 */
internal fun collectArtistNames(
    rawArtistNames: List<String>,
    title: String,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList(),
    extractFromTitle: Boolean = true
): List<String> {
    val splitFromArtist = mutableListOf<String>()
    rawArtistNames.forEach { rawArtistName ->
        rawArtistName
            .splitArtistsByDelimiters(artistDelimiters, wordDelimiters)
            .forEach { artistName ->
                if (splitFromArtist.none { isSameArtistName(it, artistName) }) {
                    splitFromArtist += artistName
                }
            }
    }
    if (!extractFromTitle) {
        return splitFromArtist
    }

    val (_, titleArtists) = title.extractArtistsFromTitle(artistDelimiters, wordDelimiters)
    if (titleArtists.isEmpty()) {
        return splitFromArtist
    }

    val combined = splitFromArtist.toMutableList()
    titleArtists.forEach { titleArtist ->
        if (combined.none { isSameArtistName(it, titleArtist) }) {
            combined.add(titleArtist)
        }
    }
    return combined
}

internal fun choosePreferredArtistName(
    localArtistName: String,
    mediaStoreArtistName: String,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList()
): String {
    val localTrimmed = localArtistName.trim()
    val mediaTrimmed = mediaStoreArtistName.trim()

    if (localTrimmed.isBlank()) return mediaStoreArtistName
    if (mediaTrimmed.isBlank()) return localArtistName

    val localArtists = localTrimmed.splitArtistsByDelimiters(artistDelimiters, wordDelimiters)
    val mediaArtists = mediaTrimmed.splitArtistsByDelimiters(artistDelimiters, wordDelimiters)

    return when {
        mediaArtists.size > localArtists.size -> mediaStoreArtistName
        localArtists.size > mediaArtists.size -> localArtistName
        mediaTrimmed.length > localTrimmed.length -> mediaStoreArtistName
        localTrimmed.length > mediaTrimmed.length -> localArtistName
        else -> mediaStoreArtistName
    }
}
