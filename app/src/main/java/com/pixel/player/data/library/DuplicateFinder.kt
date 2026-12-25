package com.pixel.player.data.library

import com.pixel.player.data.model.Song
import java.text.Normalizer

/**
 * Duplicate-track detection.
 *
 * Two tracks are considered duplicates when their normalized title and artist match
 * AND their durations fall within [DEFAULT_DURATION_TOLERANCE_MS] of each other — so a
 * studio cut and a much longer live version of the same song are kept apart, while the
 * same track imported twice (or in two formats) is grouped.
 *
 * Without a known artist the title alone says little: every untagged CD has a "Track 01". Such
 * tracks also have to come from the same album, or have exactly the same duration and file size.
 */
object DuplicateFinder {

    const val DEFAULT_DURATION_TOLERANCE_MS = 3_000L

    data class DuplicateGroup(
        val title: String,
        val artist: String,
        val songs: List<Song>,
    )

    private val whitespace = Regex("\\s+")
    private val unknownNames = setOf("", "<unknown>", "unknown", "unknown artist", "unknown album")

    private fun normalize(value: String): String {
        // The same accented letter can be stored composed or decomposed.
        val composed = if (value.all { it.code < 0x80 }) value else Normalizer.normalize(value, Normalizer.Form.NFC)
        return composed.trim().lowercase().replace(whitespace, " ")
    }

    /** [fileSize] is only asked about tracks by unknown artists; 0 means unknown. */
    fun findDuplicates(
        songs: List<Song>,
        durationToleranceMs: Long = DEFAULT_DURATION_TOLERANCE_MS,
        fileSize: (Song) -> Long,
    ): List<DuplicateGroup> {
        val result = mutableListOf<DuplicateGroup>()

        songs
            .groupBy { normalize(it.title) to normalize(it.artist) }
            .forEach { (names, sameNamed) ->
                if (sameNamed.size < 2) return@forEach
                if (names.second in unknownNames) {
                    result.addUntaggedDuplicates(sameNamed, durationToleranceMs, fileSize)
                } else {
                    result.addClusters(sameNamed, durationToleranceMs)
                }
            }

        return result.sortedWith(
            compareByDescending<DuplicateGroup> { it.songs.size }
                .thenBy { it.title.lowercase() }
        )
    }

    private fun MutableList<DuplicateGroup>.addUntaggedDuplicates(
        sameTitled: List<Song>,
        durationToleranceMs: Long,
        fileSize: (Song) -> Long,
    ) {
        val copies = sameTitled.groupBy { it.duration }.values
            .filter { it.size > 1 }
            .flatMap { sameLength -> sameLength.groupBy(fileSize).filterKeys { it > 0L }.values }
        val sameAlbum = sameTitled.groupBy { normalize(it.album) }
            .filterKeys { it !in unknownNames }.values
            .flatMap { clusters(it, durationToleranceMs) }

        // A track can be a copy of one and share the album of another; all of them are one group.
        val groupBySongId = HashMap<String, MutableList<Song>>()
        (sameAlbum + copies).forEach { related ->
            val merged = LinkedHashMap<String, Song>()
            related.forEach { song ->
                groupBySongId[song.id].orEmpty().forEach { merged[it.id] = it }
                merged[song.id] = song
            }
            val group = merged.values.toMutableList()
            group.forEach { groupBySongId[it.id] = group }
        }
        val added = HashSet<String>()
        sameTitled.forEach { song ->
            val group = groupBySongId[song.id] ?: return@forEach
            if (added.add(song.id)) {
                group.mapTo(added) { it.id }
                addClusterIfDuplicate(group.sortedBy { it.duration })
            }
        }
    }

    private fun MutableList<DuplicateGroup>.addClusters(songs: List<Song>, durationToleranceMs: Long) {
        clusters(songs, durationToleranceMs).forEach { addClusterIfDuplicate(it) }
    }

    /** The runs of [songs] whose durations are within the tolerance of their shortest one. */
    private fun clusters(songs: List<Song>, durationToleranceMs: Long): List<List<Song>> {
        val clusters = mutableListOf<MutableList<Song>>()
        for (song in songs.sortedBy { it.duration }) {
            val cluster = clusters.lastOrNull()
            if (cluster != null && song.duration - cluster.first().duration <= durationToleranceMs) {
                cluster.add(song)
            } else {
                clusters.add(mutableListOf(song))
            }
        }
        return clusters
    }

    private fun MutableList<DuplicateGroup>.addClusterIfDuplicate(cluster: List<Song>) {
        if (cluster.size > 1) {
            val head = cluster.first()
            add(DuplicateGroup(title = head.title, artist = head.artist, songs = cluster.toList()))
        }
    }
}
