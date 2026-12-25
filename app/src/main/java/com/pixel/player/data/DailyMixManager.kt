package com.pixel.player.data

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.playlist.nlp.IndexedSong
import com.pixel.player.data.playlist.nlp.RecordingSet
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import timber.log.Timber
import java.io.File
import java.util.Calendar
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class DailyMixManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val engagementDao: EngagementDao,
    private val gsonProvider: dagger.Lazy<Gson>
) {
    constructor(
        context: Context,
        engagementDao: EngagementDao
    ) : this(
        context = context,
        engagementDao = engagementDao,
        gsonProvider = dagger.Lazy { Gson() }
    )

    private val gson: Gson
        get() = gsonProvider.get()
    private val legacyScoresFile = File(context.filesDir, "song_scores.json")
    private val fileLock = Any()
    private val statsType = object : TypeToken<MutableMap<String, SongEngagementStats>>() {}.type

    private val migrationMutex = Mutex()

    @Volatile
    private var legacyMigrationComplete = false

    // `alternate` holds the short keys R8-renamed release builds wrote; see PlaybackEvent.
    data class SongEngagementStats(
        @SerializedName("playCount", alternate = ["a"]) val playCount: Int = 0,
        @SerializedName("totalPlayDurationMs", alternate = ["b"]) val totalPlayDurationMs: Long = 0L,
        @SerializedName("lastPlayedTimestamp", alternate = ["c"]) val lastPlayedTimestamp: Long = 0L
    )

    private suspend fun ensureLegacyDataMigrated() {
        if (legacyMigrationComplete) return
        migrationMutex.withLock {
            if (!legacyMigrationComplete) {
                migrateLegacyDataIfNeeded()
            }
        }
    }

    /**
     * Migrates engagements from legacy JSON file to Room database.
     * Runs once, lazily, inside the first caller that needs engagement data.
     * Suspend fun running on the caller's coroutine, so no runBlocking needed.
     * The synchronized block only guards the file read (no suspension points inside).
     */
    private suspend fun migrateLegacyDataIfNeeded() {
        if (legacyMigrationComplete || !legacyScoresFile.exists()) {
            legacyMigrationComplete = true
            return
        }

        val entitiesToInsert: List<SongEngagementEntity>? = synchronized(fileLock) {
            if (legacyMigrationComplete) return@synchronized null

            try {
                val legacyData = readLegacyEngagementsLocked()
                if (legacyData.isNotEmpty()) {
                    legacyData.map { (songId, stats) ->
                        SongEngagementEntity(
                            songId = songId,
                            playCount = stats.playCount.coerceAtLeast(0),
                            totalPlayDurationMs = stats.totalPlayDurationMs.coerceAtLeast(0L),
                            lastPlayedTimestamp = stats.lastPlayedTimestamp.coerceAtLeast(0L)
                        )
                    }
                } else null
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to read legacy engagement data")
                null
            }
        }

        if (entitiesToInsert != null) {
            try {
                engagementDao.upsertEngagements(entitiesToInsert)
                Timber.tag(TAG).i("Migrated ${entitiesToInsert.size} engagement records from JSON to Room")

                val backupFile = File(context.filesDir, "song_scores.json.bak")
                legacyScoresFile.renameTo(backupFile)
            } catch (e: Exception) {
                Timber.tag(TAG).e(e, "Failed to insert legacy engagement data into Room")
            }
        }

        legacyMigrationComplete = true
    }

    /**
     * Reads engagements from Room database.
     * Awaits migration completion before querying, ensuring data consistency
     * without blocking any thread at startup.
     */
    private suspend fun readEngagements(): Map<String, SongEngagementStats> {
        ensureLegacyDataMigrated()
        return engagementDao.getAllEngagements().associate { entity ->
            entity.songId to SongEngagementStats(
                playCount = entity.playCount,
                totalPlayDurationMs = entity.totalPlayDurationMs,
                lastPlayedTimestamp = entity.lastPlayedTimestamp
            )
        }
    }

    /**
     * Legacy method to read from JSON file during migration.
     */
    private fun readLegacyEngagementsLocked(): MutableMap<String, SongEngagementStats> {
        if (!legacyScoresFile.exists()) {
            return mutableMapOf()
        }

        val raw = runCatching { legacyScoresFile.readText() }
            .onFailure { Timber.tag(TAG).e(it, "Failed to read legacy song scores file") }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return mutableMapOf()

        return runCatching {
            val element = gson.fromJson(raw, JsonElement::class.java)
            parseEngagementElement(element)
        }.getOrElse { throwable ->
            Timber.tag(TAG).e(throwable, "Failed to parse legacy song scores file")
            mutableMapOf()
        }
    }

    private fun parseEngagementElement(element: JsonElement?): MutableMap<String, SongEngagementStats> {
        if (element == null || element.isJsonNull) {
            return mutableMapOf()
        }

        if (element.isJsonObject) {
            return parseEngagementObject(element.asJsonObject)
        }

        return runCatching {
            val parsed: MutableMap<String, SongEngagementStats> = gson.fromJson(element, statsType)
            parsed.mapValuesTo(mutableMapOf()) { (_, stats) -> sanitizeStats(stats) }
        }.getOrElse {
            Timber.tag(TAG).w("Unsupported song engagement format, ignoring it")
            mutableMapOf()
        }
    }

    private fun parseEngagementObject(obj: JsonObject): MutableMap<String, SongEngagementStats> {
        val result = mutableMapOf<String, SongEngagementStats>()
        for ((key, value) in obj.entrySet()) {
            val stats = parseStatsValue(key, value)
            if (stats != null) {
                result[key] = stats
            } else {
                Timber.tag(TAG).w("Skipping song engagement entry for \"$key\" because it could not be parsed: $value")
            }
        }
        return result
    }

    private fun parseStatsValue(key: String, value: JsonElement): SongEngagementStats? {
        if (value.isJsonObject) {
            val parsedStats = runCatching {
                gson.fromJson(value, SongEngagementStats::class.java)
            }.getOrNull()

            if (parsedStats != null) {
                return sanitizeStats(parsedStats)
            }

            val extracted = extractScore(value)
            if (extracted != null) {
                return SongEngagementStats(playCount = extracted)
            }
        } else {
            val extracted = extractScore(value)
            if (extracted != null) {
                return SongEngagementStats(playCount = extracted)
            }
        }

        Timber.tag(TAG).w("Encountered unsupported engagement value for \"$key\": $value")
        return null
    }

    private fun extractScore(value: JsonElement): Int? {
        if (value.isJsonPrimitive) {
            val primitive = value.asJsonPrimitive
            return when {
                primitive.isNumber -> primitive.asNumber.toInt()
                primitive.isString -> primitive.asString.toIntOrNull()
                else -> null
            }
        }

        if (value.isJsonObject) {
            val obj = value.asJsonObject
            for (key in SCORE_KEY_CANDIDATES) {
                val candidate = obj.get(key)
                if (candidate != null && candidate.isJsonPrimitive) {
                    val primitive = candidate.asJsonPrimitive
                    val parsed = when {
                        primitive.isNumber -> primitive.asNumber.toInt()
                        primitive.isString -> primitive.asString.toIntOrNull()
                        else -> null
                    }
                    if (parsed != null) {
                        return parsed
                    }
                }
            }
        }

        return null
    }

    private fun sanitizeStats(stats: SongEngagementStats): SongEngagementStats {
        return stats.copy(
            playCount = stats.playCount.coerceAtLeast(0),
            totalPlayDurationMs = stats.totalPlayDurationMs.coerceAtLeast(0L),
            lastPlayedTimestamp = stats.lastPlayedTimestamp.coerceAtLeast(0L)
        )
    }

    /**
     * Records a song play using Room's atomic upsert operation.
     * More efficient than JSON read-modify-write.
     */
    suspend fun recordPlay(
        songId: String,
        songDurationMs: Long = 0L,
        timestamp: Long = System.currentTimeMillis()
    ) {
        engagementDao.recordPlay(
            songId = songId,
            durationMs = songDurationMs.coerceAtLeast(0L),
            timestamp = timestamp.coerceAtLeast(0L)
        )
    }

    suspend fun incrementScore(songId: String) {
        recordPlay(songId)
    }

    suspend fun getScore(songId: String): Int {
        return engagementDao.getPlayCount(songId) ?: 0
    }

    suspend fun getEngagementStats(songId: String): SongEngagementStats? {
        return engagementDao.getEngagement(songId)?.let { entity ->
            SongEngagementStats(
                playCount = entity.playCount,
                totalPlayDurationMs = entity.totalPlayDurationMs,
                lastPlayedTimestamp = entity.lastPlayedTimestamp
            )
        }
    }

    suspend fun getAllEngagementStats(): Map<String, SongEngagementStats> {
        return readEngagements()
    }

    /**
     * [allSongs], best first. Songs of the mix the user wants replaced ([replacedIds]) come last;
     * null ranks for the day's own mix.
     */
    private suspend fun computeRankedSongs(
        allSongs: List<Song>,
        favoriteSongIds: Set<String>,
        replacedIds: Set<String>?,
        random: java.util.Random
    ): List<RankedSong> {
        val engagements = readEngagements()
        val songById = allSongs.associateBy { it.id }
        val now = System.currentTimeMillis()

        val artistAffinity = mutableMapOf<Long, Double>()
        val genreAffinity = mutableMapOf<String, Double>()
        // Plays of songs that are gone (deleted, excluded) must not set the scale for the rest.
        var maxPlayCount = 1
        var maxDuration = 1L

        engagements.forEach { (songId, stats) ->
            val song = songById[songId] ?: return@forEach
            maxPlayCount = maxOf(maxPlayCount, stats.playCount)
            maxDuration = maxOf(maxDuration, stats.totalPlayDurationMs)
            val weight = stats.playCount.toDouble() + (stats.totalPlayDurationMs / 60000.0)
            if (weight <= 0) return@forEach
            artistAffinity.merge(song.artistId, weight, Double::plus)
            normalizeGenreKey(song.genre)?.let { genreAffinity.merge(it, weight, Double::plus) }
        }

        val favoriteArtistWeights = mutableMapOf<Long, Int>()
        favoriteSongIds.forEach { id ->
            val song = songById[id] ?: return@forEach
            favoriteArtistWeights.merge(song.artistId, 1, Int::plus)
        }

        val replacedRecordings = RecordingSet()
        replacedIds?.forEach { id -> songById[id]?.let { replacedRecordings.add(it) } }

        val maxArtistAffinity = artistAffinity.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val maxGenreAffinity = genreAffinity.values.maxOrNull()?.takeIf { it > 0 } ?: 1.0
        val maxFavoriteArtist = favoriteArtistWeights.values.maxOrNull()?.takeIf { it > 0 } ?: 1

        return allSongs.map { song ->
            val stats = engagements[song.id]
            val playCountScore = (stats?.playCount?.toDouble() ?: 0.0) / maxPlayCount
            val durationScore = (stats?.totalPlayDurationMs?.toDouble() ?: 0.0) / maxDuration
            val affinityScore = (playCountScore * 0.7 + durationScore * 0.3).coerceIn(0.0, 1.0)

            val genreKey = normalizeGenreKey(song.genre)
            val artistPreference = artistAffinity[song.artistId]?.div(maxArtistAffinity) ?: 0.0
            val genrePreference = genreKey?.let { (genreAffinity[it] ?: 0.0) / maxGenreAffinity } ?: 0.0
            val favoriteArtistPreference = favoriteArtistWeights[song.artistId]?.toDouble()?.div(maxFavoriteArtist) ?: 0.0
            val preferenceScore = if (genreKey == null) {
                (artistPreference * 0.6) + (favoriteArtistPreference * 0.4)
            } else {
                (artistPreference * 0.45) +
                    (genrePreference * 0.35) +
                    (favoriteArtistPreference * 0.20)
            }

            val recencyScore = computeRecencyScore(stats?.lastPlayedTimestamp, now)
            val noveltyScore = computeNoveltyScore(song.dateAdded, now)
            val favoriteScore = if (favoriteSongIds.contains(song.id)) 1.0 else 0.0
            val baselineScore = if (stats == null) 0.1 else 0.0
            // Large enough to rotate songs with similar scores day to day; the seed is per day.
            val noise = random.nextDouble() * DAILY_VARIETY_NOISE
            val isReplaced = replacedIds != null && (song.id in replacedIds || song in replacedRecordings)
            val replacedPenalty = if (isReplaced) REPLACED_PENALTY else 0.0

            val finalScore = (preferenceScore * 0.45) +
                (affinityScore * 0.25) +
                (recencyScore * 0.15) +
                (favoriteScore * 0.1) +
                (noveltyScore * 0.05) +
                baselineScore +
                noise -
                replacedPenalty

            val discoveryScore = ((1.0 - affinityScore).coerceIn(0.0, 1.0) * 0.6) +
                (noveltyScore * 0.25) +
                (preferenceScore * 0.15) +
                (if (replacedIds == null) 0.0 else noise) -
                replacedPenalty

            RankedSong(song = song, finalScore = finalScore, discoveryScore = discoveryScore)
        }
            .sortedWith(compareByDescending<RankedSong> { it.finalScore }.thenBy { it.song.id })
    }

    /**
     * The Daily Mix of the day [calendar] falls on: the same songs for the same day and library.
     * When the user asks for another one, pass the songs of the mix it replaces as [replacedIds]:
     * it is then drawn afresh, and uses them again only when the library has too few others.
     */
    suspend fun generateDailyMix(
        allSongs: List<Song>,
        favoriteSongIds: Set<String> = emptySet(),
        limit: Int = 30,
        calendar: Calendar = Calendar.getInstance(),
        replacedIds: Set<String>? = null
    ): List<Song> {
        if (allSongs.isEmpty()) {
            return emptyList()
        }

        val random = mixRandom(daySeed(calendar), replacedIds)
        val picker = MixPicker(favoriteSongIds, allSongs)
        picker.pick(computeRankedSongs(allSongs, favoriteSongIds, replacedIds, random), limit)
        return picker.songs
    }

    /** Your Mix of today; [replacedIds] works as in [generateDailyMix]. */
    suspend fun generateYourMix(
        allSongs: List<Song>,
        favoriteSongIds: Set<String> = emptySet(),
        limit: Int = 60,
        replacedIds: Set<String>? = null
    ): List<Song> {
        if (allSongs.isEmpty()) {
            return emptyList()
        }

        val random = mixRandom(daySeed(Calendar.getInstance()) + 17, replacedIds)
        val rankedSongs = computeRankedSongs(allSongs, favoriteSongIds, replacedIds, random)

        val favoriteSectionSize = (limit * 0.3).toInt().coerceAtLeast(5).coerceAtMost(limit)
        val coreSectionSize = (limit * 0.45).toInt().coerceAtLeast(10).coerceAtMost(limit)
        val discoverySectionSize = (limit - favoriteSectionSize - coreSectionSize).coerceAtLeast(0)

        val picker = MixPicker(favoriteSongIds, allSongs)
        picker.pick(rankedSongs.filter { it.song.id in favoriteSongIds }, favoriteSectionSize)
        picker.pick(rankedSongs, coreSectionSize)
        picker.pick(
            rankedSongs.sortedWith(compareByDescending<RankedSong> { it.discoveryScore }.thenBy { it.song.id }),
            discoverySectionSize
        )
        // Fewer favorites than their section holds leave room for more of the rest.
        picker.pick(rankedSongs, limit - picker.songs.size)
        return picker.songs.take(limit)
    }

    private fun daySeed(calendar: Calendar): Long =
        calendar.get(Calendar.YEAR) * 1000L + calendar.get(Calendar.DAY_OF_YEAR)

    /** The day's own mixes keep one draw all day; a mix the user asks for gets a new one. */
    private fun mixRandom(daySeed: Long, replacedIds: Set<String>?): java.util.Random =
        if (replacedIds == null) java.util.Random(daySeed) else java.util.Random()

    /**
     * Collects the songs of one mix. Its sections share one picker, so the artist and genre
     * limits and the single copy per recording hold for the mix as a whole.
     */
    private inner class MixPicker(private val favoriteSongIds: Set<String>, library: List<Song>) {
        private val picked = ArrayList<Song>()
        private val recordings = RecordingSet()

        /** Candidates that are in the mix, or are copies of a song in it. */
        private val settledIds = HashSet<String>()

        /** The songs of [library] with a file on the phone, which stand in for a server's copies. */
        private val phoneSongs by lazy(LazyThreadSafetyMode.NONE) {
            RecordingSet().apply {
                library.forEach { if (!CloudOfflineRepository.isCloudSong(it)) add(it) }
            }
        }

        /** Main artist names as compared, by name; a server and the phone give one artist different ids. */
        private val artistKeys = HashMap<String, String>()
        private val artistCounts = HashMap<String, Int>()

        /** Counts by genre; null stands for songs without a usable genre tag. */
        private val genreCounts = HashMap<String?, Int>()

        val songs: List<Song> get() = picked

        /**
         * Adds up to [count] songs of [ranked], best first. When the limits leave the section
         * short, they give way step by step: first the genre limit, which songs without genre
         * tags all run into, then one more song per artist at a time, until the section is full
         * or [ranked] has no other recording left.
         */
        fun pick(ranked: List<RankedSong>, count: Int) {
            val target = picked.size + count
            pickRound(ranked, target, genreLimitFor = count, extraPerArtist = 0)
            var extraPerArtist = 0
            while (picked.size < target && pickRound(ranked, target, genreLimitFor = null, extraPerArtist)) {
                extraPerArtist++
            }
        }

        /**
         * One pass over [ranked] until [target] songs are picked. [genreLimitFor] is the section
         * size the genre limit is for, null for no limit. Returns whether an artist's limit kept
         * a song out.
         */
        private fun pickRound(
            ranked: List<RankedSong>,
            target: Int,
            genreLimitFor: Int?,
            extraPerArtist: Int
        ): Boolean {
            var artistLimitReached = false
            for ((candidate) in ranked) {
                if (picked.size >= target) break
                if (candidate.id in settledIds) continue
                val isFavorite = candidate.id in favoriteSongIds

                val artistKey = artistKeys.getOrPut(candidate.primaryArtist.name) {
                    IndexedSong.metadataKey(candidate.primaryArtist.name)
                }
                val artistCount = artistCounts[artistKey] ?: 0
                if (artistCount >= (if (isFavorite) 3 else 2) + extraPerArtist) {
                    artistLimitReached = true
                    continue
                }

                val genreKey = normalizeGenreKey(candidate.genre)
                val genreCount = genreCounts[genreKey] ?: 0
                if (genreLimitFor != null) {
                    val maxPerGenre = if (genreKey == null) {
                        maxUnknownGenreCount(genreLimitFor, isFavorite)
                    } else {
                        maxKnownGenreCount(genreLimitFor, isFavorite)
                    }
                    if (genreCount >= maxPerGenre) continue
                }

                settledIds += candidate.id
                // The phone's copy is the one compared: two server songs whose lengths are too far
                // apart to be copies of each other can both be copies of the same file.
                val song = if (CloudOfflineRepository.isCloudSong(candidate)) {
                    phoneSongs.copyOf(candidate) ?: candidate
                } else {
                    candidate
                }
                if (!recordings.add(song)) continue
                picked += song
                artistCounts[artistKey] = artistCount + 1
                genreCounts[genreKey] = genreCount + 1
            }
            return artistLimitReached
        }
    }

    private fun normalizeGenreKey(rawGenre: String?): String? {
        val normalized = rawGenre
            ?.trim()
            ?.lowercase()
            ?.takeIf { it.isNotBlank() }
            ?: return null

        return if (normalized.contains("unknown")) {
            null
        } else {
            normalized
        }
    }

    private fun maxKnownGenreCount(limit: Int, isFavorite: Boolean): Int {
        val baseCap = when {
            limit <= 12 -> 2
            limit <= 30 -> 3
            else -> 4
        }
        return baseCap + if (isFavorite) 1 else 0
    }

    private fun maxUnknownGenreCount(limit: Int, isFavorite: Boolean): Int {
        val baseCap = when {
            limit <= 12 -> 1
            limit <= 30 -> 2
            else -> 3
        }
        return baseCap + if (isFavorite) 1 else 0
    }

    private fun computeRecencyScore(lastPlayedTimestamp: Long?, now: Long): Double {
        if (lastPlayedTimestamp == null || lastPlayedTimestamp <= 0L) return 0.6
        val daysSinceLastPlay = ((now - lastPlayedTimestamp).coerceAtLeast(0L) / TimeUnit.DAYS.toMillis(1)).toDouble()
        return when {
            daysSinceLastPlay < 1 -> 0.2
            daysSinceLastPlay < 3 -> 0.5
            daysSinceLastPlay < 7 -> 0.7
            daysSinceLastPlay < 14 -> 0.85
            else -> 1.0
        }
    }

    private fun computeNoveltyScore(dateAdded: Long, now: Long): Double {
        if (dateAdded <= 0L) return 0.0
        val dateAddedMillis = if (dateAdded < 10_000_000_000L) {
            TimeUnit.SECONDS.toMillis(dateAdded)
        } else {
            dateAdded
        }
        val daysSinceAdded = ((now - dateAddedMillis).coerceAtLeast(0L) / TimeUnit.DAYS.toMillis(1)).toDouble()
        return (1.0 - (daysSinceAdded / 60.0)).coerceIn(0.0, 1.0)
    }

    private data class RankedSong(
        val song: Song,
        val finalScore: Double,
        val discoveryScore: Double
    )

    companion object {
        private const val TAG = "DailyMixManager"
        private val SCORE_KEY_CANDIDATES = listOf("score", "count", "value")
        private const val DAILY_VARIETY_NOISE = 0.25

        /** More than any score, so replaced songs return only when others cannot fill the new mix. */
        private const val REPLACED_PENALTY = 2.0
    }
}
