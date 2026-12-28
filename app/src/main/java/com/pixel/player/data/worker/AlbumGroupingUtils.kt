package com.pixel.player.data.worker

import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.LocalAlbumGroupingSource
import com.pixel.player.data.database.SongEntity
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.utils.artistNameKey
import com.pixel.player.utils.isSameArtistName
import com.pixel.player.utils.normalizeMetadataText
import com.pixel.player.utils.normalizeMetadataTextOrEmpty
import com.pixel.player.utils.splitArtistsByDelimiters
import com.pixel.player.utils.stableHash60

internal data class AlbumGroupingKey(
    val normalizedTitle: String,
    val identity: String
)

/** Finds the album of each scanned local song. [storedAlbumIds] are the ids of all stored albums. */
internal class LocalAlbumIndex(
    private val groupByTitle: Boolean,
    storedAlbumIds: Collection<Long> = emptyList(),
) {
    private val albumIds = mutableMapOf<AlbumGroupingKey, Long>()

    /**
     * Ids that belong to an album. Without title grouping a stored album counts only once a song
     * with its title is scanned: until then the scan may be giving that very album a new title.
     */
    private val usedIds: HashSet<Long> = if (groupByTitle) storedAlbumIds.toHashSet() else HashSet()

    /**
     * Lets songs join [existingAlbums] under their stored ids. All stored albums with the same
     * title, and the [existingSources] of their tracks, have to be added in one call.
     */
    fun addStored(existingAlbums: List<AlbumEntity>, existingSources: List<LocalAlbumGroupingSource>) {
        existingAlbums.mapTo(usedIds) { it.id }
        if (!groupByTitle && existingSources.isNotEmpty()) {
            // The keys of an album's stored tracks are exact, so they win over the keys built from
            // the album below. Those only know its display artist, which can differ from the album
            // artist tag, and can't match tracks without that tag, which are grouped by directory.
            val existingTitles = existingAlbums.associate { it.id to normalizedAlbumTitle(it.title) }
            existingSources.sortedBy { it.albumId }.forEach { source ->
                // A track the user moved to another album title stays under its old album until it
                // is rescanned, and must not pull its new title into that album.
                if (normalizedAlbumTitle(source.albumName) == existingTitles[source.albumId]) {
                    albumIds.putIfAbsent(source.groupingKey(), source.albumId)
                }
            }
        }
        existingAlbums.sortedBy { it.id }.forEach { album ->
            val keys = if (groupByTitle) listOfNotNull(buildTitleOnlyAlbumKey(album.title))
            else buildAlbumGroupingKeys(album)
            keys.forEach { key ->
                albumIds.putIfAbsent(key, album.id)
            }
        }
        if (groupByTitle) {
            existingSources.groupBy { it.albumId }.toSortedMap().forEach { (albumId, sources) ->
                val key = sources.mapNotNull { source ->
                    if (buildTitleOnlyAlbumKey(source.albumName) != null) return@mapNotNull null
                    source.groupingKey()
                }.distinct().singleOrNull()
                if (key != null) albumIds.putIfAbsent(key, albumId)
            }
        }
    }

    /**
     * [mediaStoreAlbum] is the title [SongEntity.albumId] stands for. For a file whose tags
     * MediaStore can't read, that is its folder, shared by every such album in the folder. So an
     * album with another title, or whose MediaStore id belongs to an album with another key, gets
     * an id derived from its own key.
     */
    fun idFor(song: SongEntity, mediaStoreAlbum: String): Long {
        val key = buildAlbumGroupingKey(song, groupByTitle)
        return albumIds.getOrPut(key) {
            val isMediaStoreAlbum = normalizedAlbumTitle(mediaStoreAlbum) == normalizedAlbumTitle(song.albumName)
            if (isMediaStoreAlbum && usedIds.add(song.albumId)) {
                song.albumId
            } else {
                "${key.normalizedTitle}\u0000${key.identity}".stableHash60()
            }
        }
    }
}

internal fun normalizedAlbumTitle(title: String): String =
    title.normalizeMetadataTextOrEmpty().ifBlank { "Unknown Album" }.lowercase()

/** The key [buildAlbumGroupingKey] gives the stored local track this row describes. */
private fun LocalAlbumGroupingSource.groupingKey(): AlbumGroupingKey = buildAlbumGroupingKey(
    albumName = albumName,
    albumArtist = albumArtist,
    albumArtUriString = null,
    parentDirectoryPath = parentDirectoryPath,
    fallbackAlbumId = albumId,
    preferStableLocalIdentity = true
)

internal fun resolveAlbumArtist(
    rawAlbumArtist: String?,
    metadataAlbumArtist: String?
): String? {
    return sequenceOf(metadataAlbumArtist, rawAlbumArtist)
        .mapNotNull { candidate ->
            candidate.normalizeMetadataText()
                ?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
        }
        .firstOrNull()
}

internal fun buildAlbumGroupingKey(song: SongEntity, groupByTitle: Boolean = false): AlbumGroupingKey {
    val localMedia = LocalArtworkUri.isLikelyLocalMedia(song.contentUriString)
    if (groupByTitle && localMedia) {
        buildTitleOnlyAlbumKey(song.albumName)?.let { return it }
    }
    return buildAlbumGroupingKey(
        albumName = song.albumName,
        albumArtist = song.albumArtist,
        albumArtUriString = song.albumArtUriString,
        parentDirectoryPath = song.parentDirectoryPath,
        fallbackAlbumId = song.albumId,
        preferStableLocalIdentity = localMedia
    )
}

internal fun buildAlbumGroupingKeys(album: AlbumEntity): List<AlbumGroupingKey> {
    val albumKeys = mutableListOf<AlbumGroupingKey>()

    albumKeys += buildAlbumGroupingKey(
        albumName = album.title,
        albumArtist = album.artistName,
        albumArtUriString = album.albumArtUriString,
        parentDirectoryPath = null,
        fallbackAlbumId = album.id
    )

    albumKeys += AlbumGroupingKey(
        normalizedTitle = normalizedAlbumTitle(album.title),
        identity = "media:${album.id}"
    )

    if (!album.albumArtUriString.isNullOrBlank()) {
        albumKeys += AlbumGroupingKey(
            normalizedTitle = normalizedAlbumTitle(album.title),
            identity = "art:${album.albumArtUriString.trim()}"
        )
    }

    return albumKeys.distinct()
}

internal fun buildTitleOnlyAlbumKey(albumName: String): AlbumGroupingKey? {
    val title = albumName.normalizeMetadataTextOrEmpty().lowercase()
    return when (title) {
        "", "<unknown>", "unknown", "unknown album" -> null
        else -> AlbumGroupingKey(title, "title")
    }
}

internal fun chooseAlbumDisplayArtist(
    songs: List<SongEntity>,
    preferAlbumArtist: Boolean
): String {
    if (songs.isEmpty()) return "Unknown Artist"

    val albumArtist = mostCommonValue(
        songs.mapNotNull { song -> resolveAlbumArtist(song.albumArtist, null) }
    )
    val normalizedTrackArtists = songs.map { song ->
        song.artistName.normalizeMetadataTextOrEmpty().takeUnless(::isUnknownArtistPlaceholder)
    }
    val trackArtist = mostCommonValue(normalizedTrackArtists.filterNotNull())
    val firstNormalizedTrackArtist = normalizedTrackArtists.firstOrNull()

    return when {
        // A single's full collaboration credit is more useful than a primary-only album tag.
        // This also applies to releases with the same credit on every track.
        trackArtist != null &&
            firstNormalizedTrackArtist != null &&
            normalizedTrackArtists.all { it != null && isSameArtistName(it, firstNormalizedTrackArtist) } ->
            trackArtist
        preferAlbumArtist && albumArtist != null -> albumArtist
        // Without album tags, avoid crediting a compilation to an arbitrary track artist.
        trackArtist != null &&
            normalizedTrackArtists.count { it != null && isSameArtistName(it, trackArtist) } * 2 <= songs.size ->
            VARIOUS_ARTISTS
        trackArtist != null -> trackArtist
        albumArtist != null -> albumArtist
        else -> "Unknown Artist"
    }
}

private fun isUnknownArtistPlaceholder(value: String): Boolean =
    value.isBlank() ||
        value.equals("<unknown>", ignoreCase = true) ||
        value.equals("Unknown Artist", ignoreCase = true)

/**
 * An incremental update must choose album metadata from the whole release, not only from its
 * changed tracks. Changed tracks come first and replace their [stored] rows. Tracks that weren't
 * stored yet come last, so adding one doesn't change the album's title, year, date or cover.
 *
 * A scan that reads an album in several batches passes the changed tracks of its earlier batches
 * as [rescannedIds]; they come before this batch, so the batch size doesn't affect the result.
 */
internal fun mergeAlbumTracks(
    updated: List<SongEntity>,
    stored: List<SongEntity>,
    rescannedIds: Set<Long> = emptySet()
): List<SongEntity> {
    if (stored.isEmpty()) return updated
    val storedIds = stored.mapTo(HashSet(stored.size)) { it.id }
    val (changed, added) = updated.partition { it.id in storedIds }
    val changedIds = changed.mapTo(HashSet(changed.size)) { it.id }
    val (rescanned, untouched) = stored
        .filterNot { it.id in changedIds }
        .sortedBy(SongEntity::id)
        .partition { it.id in rescannedIds }
    return rescanned + changed + untouched + added
}

internal fun resolveAlbumDisplayArtistId(
    displayArtist: String,
    songs: List<SongEntity>,
    knownArtistIds: Set<Long>,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList()
): Long {
    ArtistIds.forName(displayArtist).takeIf { it in knownArtistIds }?.let { return it }
    // A compilation credit must not fall back to one of its track artists.
    if (displayArtist.equals(VARIOUS_ARTISTS, ignoreCase = true)) return 0L

    val primaryArtistName = displayArtist
        .splitArtistsByDelimiters(artistDelimiters, wordDelimiters)
        .firstOrNull()
        ?.trim()
    if (!primaryArtistName.isNullOrEmpty()) {
        ArtistIds.forName(primaryArtistName).takeIf { it in knownArtistIds }?.let { return it }
    }

    return songs.firstOrNull()?.artistId ?: 0L
}

private const val VARIOUS_ARTISTS = "Various Artists"

private fun mostCommonValue(values: List<String>): String? {
    return values
        .map { it.trim() }
        .filter { it.isNotEmpty() }
        .groupingBy { it }
        .eachCount()
        .maxWithOrNull(compareBy<Map.Entry<String, Int>> { it.value }.thenByDescending { it.key.length })
        ?.key
}

private fun buildAlbumGroupingKey(
    albumName: String,
    albumArtist: String?,
    albumArtUriString: String?,
    parentDirectoryPath: String?,
    fallbackAlbumId: Long,
    preferStableLocalIdentity: Boolean = false
): AlbumGroupingKey {
    val normalizedTitle = normalizedAlbumTitle(albumName)
    val stableLocalIdentity = when {
        !parentDirectoryPath.isNullOrBlank() -> {
            "dir:${parentDirectoryPath.trim().lowercase()}"
        }
        else -> {
            "media:$fallbackAlbumId"
        }
    }
    val identity = when {
        !albumArtist.isNullOrBlank() -> {
            "artist:${artistNameKey(albumArtist)}"
        }
        preferStableLocalIdentity -> {
            stableLocalIdentity
        }
        !albumArtUriString.isNullOrBlank() -> {
            "art:${albumArtUriString.trim()}"
        }
        !parentDirectoryPath.isNullOrBlank() -> {
            "dir:${parentDirectoryPath.trim().lowercase()}"
        }
        else -> {
            "media:$fallbackAlbumId"
        }
    }

    return AlbumGroupingKey(
        normalizedTitle = normalizedTitle,
        identity = identity
    )
}
