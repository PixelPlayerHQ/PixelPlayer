package com.lostf1sh.pixelplayeross.data.playlist.nlp

import com.lostf1sh.pixelplayeross.data.DailyMixManager.SongEngagementStats
import com.lostf1sh.pixelplayeross.data.model.Song
import kotlin.math.abs
import kotlin.random.Random

/**
 * Songs that carry on from a few seed songs, for Keep playing and Start radio: the offline
 * counterpart of a server's similar-songs endpoint.
 *
 * A candidate counts as similar when [OfflineMixRanker.similarity] (artist, album, genre or genre
 * family, era, tagged tempo) to its closest seed reaches [MIN_SIMILARITY]. Similar songs fill the
 * list before anything else; songs closer to the seeds' genre energy come first within each
 * group. [OfflineMixRanker] then orders them by seed similarity and the user's taste, and spaces
 * out artists and albums. Unrelated songs only fill what similar ones cannot, so the music keeps
 * playing in a small library.
 */
object RadioMixRanker {
    /** Below this, a song shares no more than a distant era with the seeds. */
    private const val MIN_SIMILARITY = 0.10

    /** Relevance of a similar song: one [OfflineMixRanker] relevance band above unrelated fill. */
    private const val SIMILAR_RELEVANCE = 10.0

    /** Relevance points for matching the seeds' genre energy exactly; stays inside one band. */
    private const val ENERGY_RELEVANCE = 6.0

    /**
     * Up to [count] song ids from [index], best first, that pass [isEligible] and are not seeds.
     * Empty when none of [seedIds] is in [index].
     */
    fun rank(
        index: LibraryIndex,
        seedIds: Collection<String>,
        isEligible: (Song) -> Boolean,
        engagements: Map<String, SongEngagementStats>,
        count: Int,
        random: Random,
        bpm: Map<String, Float> = emptyMap(),
        nowMs: Long = System.currentTimeMillis(),
    ): List<String> {
        if (count <= 0 || seedIds.isEmpty()) return emptyList()
        val seedSet = seedIds.toHashSet()
        val seeds = index.songs.filter { it.song.id in seedSet }
        if (seeds.isEmpty()) return emptyList()
        val seedEnergy = seeds.mapNotNull { it.genreEnergy }.takeIf { it.isNotEmpty() }?.average()

        val candidates = ArrayList<OfflineMixRanker.Candidate>()
        for (song in index.songs) {
            if (song.song.id in seedSet || !isEligible(song.song)) continue
            var similarity = 0.0
            for (seed in seeds) {
                similarity = maxOf(similarity, OfflineMixRanker.similarity(song, seed, bpm, emptyMap()))
            }
            val energy = song.genreEnergy
            val energyMatch = if (seedEnergy != null && energy != null) 1.0 - abs(seedEnergy - energy) else 0.0
            val relevance = (if (similarity >= MIN_SIMILARITY) SIMILAR_RELEVANCE else 0.0) +
                ENERGY_RELEVANCE * energyMatch.coerceIn(0.0, 1.0)
            candidates += OfflineMixRanker.Candidate(song, relevance)
        }
        return OfflineMixRanker.rank(
            candidates = candidates,
            index = index,
            engagements = engagements,
            count = count,
            random = random,
            bpm = bpm,
            context = MixContext(seedIds = seedSet, nowMs = nowMs),
        )
    }
}
