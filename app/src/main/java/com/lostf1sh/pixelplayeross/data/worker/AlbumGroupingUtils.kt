package com.lostf1sh.pixelplayeross.data.worker

import com.lostf1sh.pixelplayeross.data.database.AlbumEntity
import com.lostf1sh.pixelplayeross.data.database.LocalAlbumGroupingSource
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.utils.LocalArtworkUri
import com.lostf1sh.pixelplayeross.utils.normalizeMetadataText
import com.lostf1sh.pixelplayeross.utils.normalizeMetadataTextOrEmpty
import com.lostf1sh.pixelplayeross.utils.splitArtistsByDelimiters

internal data class AlbumGroupingKey(
    val normalizedTitle: String,
    val identity: String
)

internal class LocalAlbumIndex(
    existingAlbums: List<AlbumEntity>,
    private val groupByTitle: Boolean,
    existingSources: List<LocalAlbumGroupingSource> = emptyList(),
) {
    private val albumIds = mutableMapOf<AlbumGroupingKey, Long>()
    private val usedIds = if (groupByTitle) existingAlbums.mapTo(hashSetOf()) { it.id } else null
    private var nextAvailableId = Long.MAX_VALUE

    init {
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

    fun idFor(song: SongEntity): Long =
        albumIds.getOrPut(buildAlbumGroupingKey(song, groupByTitle)) {
            if (usedIds == null || usedIds.add(song.albumId)) {
                song.albumId
            } else {
                while (!usedIds.add(nextAvailableId)) nextAvailableId--
                nextAvailableId--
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
            normalizedTrackArtists.all { it != null && it.equals(firstNormalizedTrackArtist, ignoreCase = true) } ->
            trackArtist
        preferAlbumArtist && albumArtist != null -> albumArtist
        // Without album tags, avoid crediting a compilation to an arbitrary track artist.
        trackArtist != null &&
            normalizedTrackArtists.count { it != null && it.equals(trackArtist, ignoreCase = true) } * 2 <= songs.size ->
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
 */
internal fun mergeAlbumTracks(updated: List<SongEntity>, stored: List<SongEntity>): List<SongEntity> {
    if (stored.isEmpty()) return updated
    val storedIds = stored.mapTo(HashSet(stored.size)) { it.id }
    val (changed, added) = updated.partition { it.id in storedIds }
    val changedIds = changed.mapTo(HashSet(changed.size)) { it.id }
    return changed + stored.filterNot { it.id in changedIds }.sortedBy(SongEntity::id) + added
}

internal fun resolveAlbumDisplayArtistId(
    displayArtist: String,
    songs: List<SongEntity>,
    artistNameToId: Map<String, Long>,
    artistDelimiters: List<String>,
    wordDelimiters: List<String> = emptyList()
): Long {
    artistNameToId[displayArtist.trim()]?.let { return it }
    // A compilation credit must not fall back to one of its track artists.
    if (displayArtist.equals(VARIOUS_ARTISTS, ignoreCase = true)) return 0L

    val primaryArtistName = displayArtist
        .splitArtistsByDelimiters(artistDelimiters, wordDelimiters)
        .firstOrNull()
        ?.trim()
    if (!primaryArtistName.isNullOrEmpty()) {
        artistNameToId[primaryArtistName]?.let { return it }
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
            "artist:${albumArtist.normalizeMetadataTextOrEmpty().lowercase()}"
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
