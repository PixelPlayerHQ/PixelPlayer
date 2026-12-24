package com.pixel.player.data.stats

import android.content.Context
import android.util.AtomicFile
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.pixel.player.R
import com.pixel.player.data.database.PlaybackEventDao
import com.pixel.player.data.database.PlaybackEventEntity
import com.pixel.player.data.model.Song
import com.pixel.player.utils.GenreParser
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.time.DayOfWeek
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import timber.log.Timber

@Singleton
class PlaybackStatsRepository private constructor(
    private val context: Context,
    private val gsonProvider: dagger.Lazy<Gson>,
    private val playbackEventDao: PlaybackEventDao?,
    @Suppress("UNUSED_PARAMETER") marker: Unit
) {
    @Inject
    constructor(
        @ApplicationContext context: Context,
        gsonProvider: dagger.Lazy<Gson>,
        playbackEventDao: PlaybackEventDao
    ) : this(
        context = context,
        gsonProvider = gsonProvider,
        playbackEventDao = playbackEventDao,
        marker = Unit
    )

    constructor(context: Context) : this(
        context = context,
        gsonProvider = dagger.Lazy { Gson() },
        playbackEventDao = null,
        marker = Unit
    )

    private val gson: Gson
        get() = gsonProvider.get()
    private val historyFile = File(context.filesDir, "playback_history.json")
    private val atomicHistoryFile = AtomicFile(historyFile)
    private val fileLock = Any()

    /**
     * Held while a Room write or load and the matching [cachedEvents] change happen, so a play
     * recorded during the first load is neither missing from the cache nor in it twice.
     */
    private val roomHistoryMutex = Mutex()
    @Volatile
    private var roomMigrationChecked = false
    private var cachedEvents: MutableList<PlaybackEvent>? = null
    private val eventsType = object : TypeToken<MutableList<PlaybackEvent>>() {}.type
    private val _refreshVersion = MutableStateFlow(0L)
    val refreshFlow: StateFlow<Long> = _refreshVersion.asStateFlow()
    private val _historyReplaced =
        MutableSharedFlow<Unit>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)

    /** Emits after recorded plays were replaced or moved, but not for each new play as [refreshFlow] does. */
    val historyReplaced: Flow<Unit> = _historyReplaced

    private val sessionGapThresholdMs = TimeUnit.MINUTES.toMillis(30)

    /**
     * One row of the history file. The names pin the JSON keys against R8; each `alternate` is the
     * short key R8 gave the field in earlier release builds, and must stay so their history loads.
     */
    data class PlaybackEvent(
        @SerializedName("songId", alternate = ["a"]) val songId: String,
        @SerializedName("timestamp", alternate = ["b"]) val timestamp: Long,
        @SerializedName("durationMs", alternate = ["c"]) val durationMs: Long,
        @SerializedName("startTimestamp", alternate = ["d"]) val startTimestamp: Long? = null,
        @SerializedName("endTimestamp", alternate = ["e"]) val endTimestamp: Long? = null
    )

    data class PlaybackHistoryEntry(
        val songId: String,
        val timestamp: Long
    )

    data class SongPlaybackSummary(
        val songId: String,
        val title: String,
        val artist: String,
        val albumArtUri: String?,
        val totalDurationMs: Long,
        val playCount: Int
    )

    data class ArtistPlaybackSummary(
        val artist: String,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueSongs: Int
    )

    data class GenrePlaybackSummary(
        val genre: String,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueArtists: Int
    )

    data class AlbumPlaybackSummary(
        val album: String,
        val albumArtUri: String?,
        val totalDurationMs: Long,
        val playCount: Int,
        val uniqueSongs: Int
    )

    data class TimelineEntry(
        val label: String,
        val totalDurationMs: Long,
        val playCount: Int
    )

    data class PlaybackSegment(
        val songId: String,
        val startMillis: Long,
        val endMillis: Long
    ) {
        val durationMs: Long
            get() = (endMillis - startMillis).coerceAtLeast(0L)
    }

    data class PlaybackSpan(
        val startMillis: Long,
        val endMillis: Long
    ) {
        val durationMs: Long
            get() = (endMillis - startMillis).coerceAtLeast(0L)
    }

    data class DayListeningDistribution(
        val bucketSizeMinutes: Int,
        val buckets: List<DailyListeningBucket>,
        val maxBucketDurationMs: Long,
        val days: List<DailyListeningDay>
    )

    data class DailyListeningBucket(
        val startMinute: Int,
        val endMinuteExclusive: Int,
        val totalDurationMs: Long
    )

    data class DailyListeningDay(
        val date: LocalDate,
        val buckets: List<DailyListeningBucket>,
        val totalDurationMs: Long
    )

    data class PlaybackStatsSummary(
        val range: StatsTimeRange,
        val startTimestamp: Long?,
        val endTimestamp: Long,
        val totalDurationMs: Long,
        val totalPlayCount: Int,
        val uniqueSongs: Int,
        val averageDailyDurationMs: Long,
        val songs: List<SongPlaybackSummary> = emptyList(),
        val topSongs: List<SongPlaybackSummary> = emptyList(),
        val topGenres: List<GenrePlaybackSummary> = emptyList(),
        val timeline: List<TimelineEntry>,
        val topArtists: List<ArtistPlaybackSummary>,
        val topAlbums: List<AlbumPlaybackSummary>,
        val activeDays: Int,
        val longestStreakDays: Int,
        val totalSessions: Int,
        val averageSessionDurationMs: Long,
        val longestSessionDurationMs: Long,
        val averageSessionsPerDay: Double,
        val dayListeningDistribution: DayListeningDistribution?,
        val peakTimeline: TimelineEntry?,
        val peakDayLabel: String?,
        val peakDayDurationMs: Long
    ) {
        /** True when anything was listened to in [range]; an all-zero summary means no history yet. */
        fun hasListeningActivity(): Boolean =
            totalDurationMs > 0L ||
                totalPlayCount > 0 ||
                uniqueSongs > 0 ||
                activeDays > 0 ||
                totalSessions > 0
    }

    suspend fun recordPlayback(
        songId: String,
        durationMs: Long,
        timestamp: Long = System.currentTimeMillis()
    ) = withContext(Dispatchers.IO) {
        if (songId.isBlank()) return@withContext
        val coercedTimestamp = timestamp.coerceAtLeast(0L)
        val coercedDuration = durationMs.coerceAtLeast(0L)
        val start = (coercedTimestamp - coercedDuration).coerceAtLeast(0L)
        val sanitizedEvent = PlaybackEvent(
            songId = songId,
            timestamp = coercedTimestamp,
            durationMs = coercedDuration,
            startTimestamp = start,
            endTimestamp = coercedTimestamp
        )
        val dao = playbackEventDao
        if (dao != null) {
            val cutoff = sanitizedEvent.endMillis() - MAX_HISTORY_AGE_MS
            val inserted = roomHistoryMutex.withLock {
                migrateLegacyHistoryLocked(dao)
                val written = runCatching {
                    dao.insert(sanitizedEvent.toEntity())
                    if (cutoff > 0L) {
                        dao.deleteOlderThan(cutoff)
                    }
                    true
                }.onFailure { throwable ->
                    Timber.e(throwable, "Failed to insert playback event into Room")
                }.getOrDefault(false)
                synchronized(fileLock) {
                    if (written) {
                        cachedEvents?.let { cache ->
                            if (cutoff > 0L) cache.removeAll { it.endMillis() < cutoff }
                            cache.add(sanitizedEvent)
                        }
                    } else {
                        // The row may have been written before the failure; read it back next time.
                        cachedEvents = null
                    }
                }
                written
            }
            if (inserted) {
                notifyStatsChanged()
            }
            return@withContext
        }

        val writeSucceeded = updateEventsAtomically { events ->
            val cutoff = sanitizedEvent.endMillis() - MAX_HISTORY_AGE_MS
            if (cutoff > 0) {
                events.removeAll { it.endMillis() < cutoff }
            }
            events += sanitizedEvent
            events
        }
        if (writeSucceeded) {
            notifyStatsChanged()
        }
    }

    /** Ids of the songs with at least one recorded play: the only songs a summary can show. */
    suspend fun loadPlayedSongIds(): Set<String> = withContext(Dispatchers.IO) {
        val dao = playbackEventDao
        if (dao != null) {
            ensureMigratedToRoomIfNeeded(dao)
            synchronized(fileLock) {
                cachedEvents?.mapTo(HashSet()) { it.songId }
            }?.let { return@withContext it }
            return@withContext dao.getDistinctSongIds().toHashSet()
        }
        readEvents().mapTo(HashSet()) { it.songId }
    }

    /** Ids of the songs with at least one recorded play overlapping calendar [year]. */
    suspend fun loadRecapSongIds(
        period: RecapPeriod,
        nowMillis: Long = System.currentTimeMillis()
    ): Set<String> = withContext(Dispatchers.IO) {
        recapSongIdsFromEvents(
            period = period,
            nowMillis = nowMillis,
            allEvents = readEvents(),
            zoneId = ZoneId.systemDefault()
        )
    }

    internal fun recapSongIdsFromEvents(
        period: RecapPeriod,
        nowMillis: Long,
        allEvents: List<PlaybackEvent>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): Set<String> {
        val bounds = recapBounds(period, zoneId, nowMillis) ?: return emptySet()
        return clipEvents(allEvents, lowerBound = bounds.startMillis, upperBound = bounds.endMillis)
            .mapTo(HashSet()) { it.songId }
    }

    suspend fun loadSummary(
        range: StatsTimeRange,
        songs: List<Song>,
        nowMillis: Long = System.currentTimeMillis()
    ): PlaybackStatsSummary = withContext(Dispatchers.IO) {
        val zoneId = ZoneId.systemDefault()
        val allEvents = readEvents()
        buildSummaryFromEvents(
            range = range,
            songs = songs,
            nowMillis = nowMillis,
            allEvents = allEvents,
            zoneId = zoneId
        )
    }

    internal fun buildSummaryFromEvents(
        range: StatsTimeRange,
        songs: List<Song>,
        nowMillis: Long,
        allEvents: List<PlaybackEvent>,
        zoneId: ZoneId = ZoneId.systemDefault(),
        rankingLimit: Int = TOP_RANKING_LIMIT
    ): PlaybackStatsSummary {
        val (startBound, endBound) = range.resolveBounds(allEvents, nowMillis, zoneId)
        val filteredEvents = clipEvents(allEvents, lowerBound = startBound, upperBound = endBound)

        val songMap = songs.associateBy { it.id }
        val normalizedEvents = filteredEvents

        val segmentsBySong = normalizedEvents
            .groupBy { it.songId }
            .mapValues { (_, eventsForSong) -> mergeSongEvents(eventsForSong) }

        val overallSpans = mergeSpans(segmentsBySong.values.flatten().map { PlaybackSpan(it.startMillis, it.endMillis) })

        val effectiveStart = startBound
            ?: overallSpans.minOfOrNull { it.startMillis }
            ?: normalizedEvents.minOfOrNull { it.startMillis() }
            ?: allEvents.minOfOrNull { it.startMillis() }
        val effectiveEnd = overallSpans.maxOfOrNull { it.endMillis } ?: endBound

        val totalDuration = overallSpans.sumOf { it.durationMs }
        val totalPlays = segmentsBySong.values.sumOf { it.size }
        val uniqueSongs = segmentsBySong.keys.size

        val allSongs = segmentsBySong
            .mapNotNull { (songId, segmentsForSong) ->
                val song = songMap[songId] ?: return@mapNotNull null
                val title = song.title.takeIf { it.isNotBlank() }
                    ?: song.path.substringAfterLast('/').ifBlank { return@mapNotNull null }
                val artist = song.displayArtist.takeIf { it.isNotBlank() } ?: UNKNOWN_ARTIST
                SongPlaybackSummary(
                    songId = songId,
                    title = title,
                    artist = artist,
                    albumArtUri = song.albumArtUriString,
                    totalDurationMs = segmentsForSong.sumOf { it.durationMs },
                    playCount = segmentsForSong.size
                )
            }
            .sortedWith(
                compareByDescending<SongPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(MAX_SONG_STATS_COUNT)
        val topSongs = allSongs.take(rankingLimit)

        // A song tagged "House; Electronic" counts towards both genres.
        val topGenres = segmentsBySong.entries
            .flatMap { entry ->
                GenreParser.split(songMap[entry.key]?.genre)
                    .ifEmpty { listOf(UNKNOWN_GENRE) }
                    .map { genre -> genre to entry }
            }
            .groupBy { (genre, _) -> GenreParser.key(genre) }
            .map { (_, genreEntries) ->
                // Named after the first spelling seen; "rock" and "Rock" are one genre.
                val genre = genreEntries.first().first
                val groupedSongs = genreEntries.map { (_, entry) -> entry }
                val flattened = groupedSongs.flatMap { it.value }
                val uniqueArtists = groupedSongs
                    .flatMap { (songId, _) ->
                        statsArtistNames(songMap[songId])
                    }
                    .distinctBy { it.normalizedArtistKey() }
                    .size
                GenrePlaybackSummary(
                    genre = genre,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueArtists = uniqueArtists
                )
            }
            // Deleted or untagged songs must not fill the rankings with
            // "Unknown Genre"; their plays still count in the totals.
            .filterNot { isMissingTag(it.genre, UNKNOWN_GENRE) }
            .sortedWith(
                compareByDescending<GenrePlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(rankingLimit)

        var daySpan = 1L
        val averageDailyDuration = if (effectiveStart != null) {
            val startInstant = Instant.ofEpochMilli(effectiveStart)
            val endInstant = Instant.ofEpochMilli(effectiveEnd)
            val startDate = startInstant.atZone(zoneId).toLocalDate()
            val endDate = endInstant.atZone(zoneId).toLocalDate()
            daySpan = max(1L, java.time.temporal.ChronoUnit.DAYS.between(startDate, endDate) + 1)
            if (daySpan > 0) totalDuration / daySpan else totalDuration
        } else {
            totalDuration
        }

        val daySlices = overallSpans.flatMap { sliceSpanByDay(it, zoneId) }
        val eventsByDay = daySlices.groupBy { it.date }
        val activeDays = eventsByDay.size
        val sortedDays = eventsByDay.keys.sorted()
        var longestStreak = 0
        var currentStreak = 0
        var lastDay: java.time.LocalDate? = null
        sortedDays.forEach { day ->
            if (lastDay == null || day == lastDay.plusDays(1)) {
                currentStreak += 1
            } else {
                currentStreak = 1
            }
            if (currentStreak > longestStreak) {
                longestStreak = currentStreak
            }
            lastDay = day
        }

        val sessions = computeListeningSessions(overallSpans)
        val totalSessions = sessions.size
        val totalSessionDuration = sessions.sumOf { it.totalDuration }
        val averageSessionDuration = if (totalSessions > 0) totalSessionDuration / totalSessions else 0L
        val longestSessionDuration = sessions.maxOfOrNull { it.totalDuration } ?: 0L
        val averageSessionsPerDay = if (daySpan > 0) totalSessions.toDouble() / daySpan else 0.0

        val timelineBuckets = createTimelineBuckets(
            range = range,
            zoneId = zoneId,
            now = Instant.ofEpochMilli(endBound),
            spans = overallSpans,
            fallbackStart = effectiveStart ?: endBound
        )
        val timelineEntries = accumulateTimelineEntries(timelineBuckets, overallSpans)

        val topArtists = segmentsBySong.entries
            .flatMap { (songId, segmentsForSong) ->
                statsArtistNames(songMap[songId]).map { artist ->
                    ArtistSongPlayback(
                        artist = artist,
                        songId = songId,
                        segments = segmentsForSong
                    )
                }
            }
            .groupBy { it.artist }
            .map { (artist, artistSongs) ->
                val flattened = artistSongs.flatMap { it.segments }
                val uniqueSongCount = artistSongs
                    .map { it.songId }
                    .toSet()
                    .size
                ArtistPlaybackSummary(
                    artist = artist,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueSongs = uniqueSongCount
                )
            }
            .filterNot { isMissingTag(it.artist, UNKNOWN_ARTIST) }
            .sortedWith(
                compareByDescending<ArtistPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(rankingLimit)

        val topAlbums = segmentsBySong.entries
            .groupBy { (songId, _) ->
                val song = songMap[songId]
                song?.album?.takeIf { it.isNotBlank() } ?: UNKNOWN_ALBUM
            }
            .map { (album, groupedSongs) ->
                val flattened = groupedSongs.flatMap { it.value }
                val uniqueSongCount = groupedSongs.size
                val firstSong = groupedSongs
                    .asSequence()
                    .mapNotNull { songMap[it.key] }
                    .firstOrNull()
                AlbumPlaybackSummary(
                    album = album,
                    albumArtUri = firstSong?.albumArtUriString,
                    totalDurationMs = flattened.sumOf { it.durationMs },
                    playCount = flattened.size,
                    uniqueSongs = uniqueSongCount
                )
            }
            .filterNot { isMissingTag(it.album, UNKNOWN_ALBUM) }
            .sortedWith(
                compareByDescending<AlbumPlaybackSummary> { it.totalDurationMs }
                    .thenByDescending { it.playCount }
            )
            .take(rankingLimit)

        val peakTimeline = timelineEntries
            .filter { it.totalDurationMs > 0L }
            .maxByOrNull { it.totalDurationMs }

        val durationsByDayOfWeek = daySlices.groupBy { slice ->
            slice.date.dayOfWeek
        }
        val peakDay = durationsByDayOfWeek.maxByOrNull { entry ->
            entry.value.sumOf { it.durationMs }
        }
        val peakDayLabel = peakDay?.key?.getDisplayName(TextStyle.FULL, Locale.getDefault())
        val peakDayDuration = peakDay?.value?.sumOf { it.durationMs } ?: 0L
        val dayListeningDistribution = if (range == StatsTimeRange.DAY || range == StatsTimeRange.WEEK) {
            computeDayListeningDistribution(
                spans = overallSpans,
                zoneId = zoneId,
                range = range,
                startBound = startBound,
                endBound = endBound
            )
        } else null

        return PlaybackStatsSummary(
            range = range,
            startTimestamp = startBound,
            endTimestamp = endBound,
            totalDurationMs = totalDuration,
            totalPlayCount = totalPlays,
            uniqueSongs = uniqueSongs,
            averageDailyDurationMs = averageDailyDuration,
            songs = allSongs,
            topSongs = topSongs,
            timeline = timelineEntries,
            topGenres = topGenres,
            topArtists = topArtists,
            topAlbums = topAlbums,
            activeDays = activeDays,
            longestStreakDays = longestStreak,
            totalSessions = totalSessions,
            averageSessionDurationMs = averageSessionDuration,
            longestSessionDurationMs = longestSessionDuration,
            averageSessionsPerDay = averageSessionsPerDay,
            dayListeningDistribution = dayListeningDistribution,
            peakTimeline = peakTimeline,
            peakDayLabel = peakDayLabel,
            peakDayDurationMs = peakDayDuration
        )
    }

    /**
     * The recap of [period] as of [nowMillis], or null when that period has not started. Its
     * summary is aggregated exactly like the Stats year or month view, so both screens agree.
     */
    suspend fun loadRecap(
        period: RecapPeriod,
        songs: List<Song>,
        nowMillis: Long = System.currentTimeMillis()
    ): ListeningRecap? {
        val allEvents = withContext(Dispatchers.IO) { readEvents() }
        return withContext(Dispatchers.Default) {
            buildRecapFromEvents(
                period = period,
                songs = songs,
                nowMillis = nowMillis,
                allEvents = allEvents,
                zoneId = ZoneId.systemDefault()
            )
        }
    }

    /** Listened time per recap period of [cadence] across the whole history, oldest first. */
    suspend fun loadRecapTotals(cadence: RecapCadence): List<RecapPeriodTotal> {
        val allEvents = withContext(Dispatchers.IO) { readEvents() }
        return withContext(Dispatchers.Default) {
            recapTotals(allEvents, cadence, ZoneId.systemDefault())
        }
    }

    internal fun buildRecapFromEvents(
        period: RecapPeriod,
        songs: List<Song>,
        nowMillis: Long,
        allEvents: List<PlaybackEvent>,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): ListeningRecap? {
        val bounds = recapBounds(period, zoneId, nowMillis) ?: return null
        // With "now" at the recap's end, the year or month range is exactly this calendar
        // period; a year comes with its twelve month buckets.
        val summary = buildSummaryFromEvents(
            range = when (period) {
                is RecapPeriod.Year -> StatsTimeRange.YEAR
                is RecapPeriod.Month -> StatsTimeRange.MONTH
            },
            songs = songs,
            nowMillis = bounds.endMillis,
            allEvents = allEvents,
            zoneId = zoneId,
            rankingLimit = RECAP_RANKING_LIMIT
        )

        val songMap = songs.associateBy { it.id }
        val segmentsBySong = clipEvents(allEvents, lowerBound = bounds.startMillis, upperBound = bounds.endMillis)
            .groupBy { it.songId }
            .mapValues { (_, eventsForSong) -> mergeSongEvents(eventsForSong) }
        val spans = mergeSpans(segmentsBySong.values.flatten().map { PlaybackSpan(it.startMillis, it.endMillis) })

        val uniqueArtists = segmentsBySong.keys
            .flatMap { songId -> statsArtistNames(songMap[songId]) }
            .filter { it != UNKNOWN_ARTIST }
            .distinctBy { it.normalizedArtistKey() }
            .size
        val uniqueAlbums = segmentsBySong.keys
            .mapNotNull { songMap[it] }
            .filter { it.album.isNotBlank() }
            .distinctBy { it.albumId }
            .size

        val daySlices = spans.flatMap { sliceSpanByDay(it, zoneId) }
        // Ties go to the earliest date.
        val biggestDay = daySlices
            .groupBy { it.date }
            .mapValues { (_, slices) -> slices.sumOf { it.durationMs } }
            .maxWithOrNull(compareBy<Map.Entry<LocalDate, Long>> { it.value }.thenByDescending { it.key })
        val favoriteDayOfWeek = daySlices
            .groupBy { it.date.dayOfWeek }
            .mapValues { (_, slices) -> slices.sumOf { it.durationMs } }
            .maxByOrNull { it.value }
            ?.key
        val hourly = hourlyDurations(spans, zoneId)

        // Segments are sorted per song, so each song's first one is its earliest play.
        val firstSong = segmentsBySong
            .mapNotNull { (songId, segments) ->
                val song = songMap[songId] ?: return@mapNotNull null
                segments.first().startMillis to song
            }
            .minByOrNull { it.first }
            ?.second
            ?.let { song ->
                RecapSong(
                    songId = song.id,
                    title = song.title.ifBlank { song.path.substringAfterLast('/') },
                    artist = song.displayArtist,
                    albumArtUri = song.albumArtUriString
                )
            }

        // Per-song time, so overlapping plays (crossfades) weigh the same as in the top lists.
        val listenedMsBySong = segmentsBySong.mapValues { (_, segments) -> segments.sumOf { it.durationMs } }
        val listenedMsByReleaseYear = listenedMsBySong.entries
            .groupBy({ (songId, _) -> songMap[songId]?.year ?: 0 }, { it.value })
            .mapValues { (_, durations) -> durations.sum() }
        val decade = dominantDecade(listenedMsByReleaseYear, listenedMsBySong.values.sum())

        return ListeningRecap(
            period = period,
            isComplete = bounds.isComplete,
            summary = summary,
            daysInRange = bounds.daysInRange,
            uniqueArtists = uniqueArtists,
            uniqueAlbums = uniqueAlbums,
            monthlyDurationsMs = if (period is RecapPeriod.Year) summary.timeline.map { it.totalDurationMs } else emptyList(),
            hourlyDurationsMs = hourly.toList(),
            personality = classifyPersonality(hourly),
            favoriteDayOfWeek = favoriteDayOfWeek,
            biggestDay = biggestDay?.key,
            biggestDayDurationMs = biggestDay?.value ?: 0L,
            firstSong = firstSong,
            topDecade = decade?.decade,
            topDecadeShare = decade?.share ?: 0f
        )
    }

    /**
     * Listened time per local calendar year or month (by [cadence]), oldest first. Overlapping
     * events count once, and a play running past midnight into a new period is split between
     * both.
     */
    internal fun recapTotals(
        allEvents: List<PlaybackEvent>,
        cadence: RecapCadence,
        zoneId: ZoneId = ZoneId.systemDefault()
    ): List<RecapPeriodTotal> {
        val spans = mergeSpans(
            allEvents
                .map { PlaybackSpan(it.startMillis(), it.endMillis()) }
                .filter { it.durationMs > 0L }
        )
        val totals = LinkedHashMap<RecapPeriod, Long>()
        spans.forEach { span ->
            var cursor = span.startMillis
            while (cursor < span.endMillis) {
                val period = RecapPeriod.containing(Instant.ofEpochMilli(cursor).atZone(zoneId).toLocalDate(), cadence)
                val nextStart = period.nextFirstDay.atStartOfDay(zoneId).toInstant().toEpochMilli()
                val sliceEnd = min(span.endMillis, nextStart)
                totals[period] = (totals[period] ?: 0L) + (sliceEnd - cursor)
                cursor = sliceEnd
            }
        }
        // Merged spans are sorted, so periods were met in order.
        return totals.map { (period, listenedMs) -> RecapPeriodTotal(period = period, listenedMs = listenedMs) }
    }

    suspend fun exportEventsForBackup(): List<PlaybackEvent> = withContext(Dispatchers.IO) {
        readEvents().map { event -> sanitizeEvent(event) }
    }

    suspend fun loadPlaybackHistory(limit: Int = DEFAULT_PLAYBACK_HISTORY_LIMIT): List<PlaybackHistoryEntry> = withContext(Dispatchers.IO) {
        if (limit <= 0) return@withContext emptyList()
        val safeLimit = limit.coerceAtMost(MAX_PLAYBACK_HISTORY_LIMIT)
        val dao = playbackEventDao
        if (dao != null) {
            ensureMigratedToRoomIfNeeded(dao)
            return@withContext dao.getRecentHistory(safeLimit).map { row ->
                PlaybackHistoryEntry(
                    songId = row.songId,
                    timestamp = row.timestamp.coerceAtLeast(0L)
                )
            }
        }
        readEvents()
            .asSequence()
            .sortedByDescending { event -> event.timestamp }
            .take(safeLimit)
            .map { event ->
                PlaybackHistoryEntry(
                    songId = event.songId,
                    timestamp = event.timestamp.coerceAtLeast(0L)
                )
            }
            .toList()
    }

    /**
     * Replaces the whole history with [events]. Throws when they can't be stored: a restore must be
     * rolled back then, not reported as done.
     */
    suspend fun importEventsFromBackup(events: List<PlaybackEvent>) = withContext(Dispatchers.IO) {
        val imported = mergeEvents(emptyList(), events)
        val dao = playbackEventDao
        if (dao != null) {
            roomHistoryMutex.withLock {
                dao.replaceAll(imported.map { it.toEntity() })
                synchronized(fileLock) { cachedEvents = imported }
                // A legacy file that was not moved yet must not add the replaced history back.
                if (historyFile.exists()) atomicHistoryFile.delete()
            }
        } else {
            check(updateEventsAtomically { imported }) { "Could not store the playback history" }
        }
        notifyHistoryReplaced()
    }

    /**
     * Moves the plays of songs that got a new id. None of the new ids may be one of the old ones:
     * those plays would be moved twice.
     */
    suspend fun moveSongs(newIdsByOldId: Map<String, String>) = withContext(Dispatchers.IO) {
        if (newIdsByOldId.isEmpty()) return@withContext
        val dao = playbackEventDao
        if (dao != null) {
            roomHistoryMutex.withLock {
                migrateLegacyHistoryLocked(dao)
                dao.moveSongs(newIdsByOldId)
            }
        } else {
            val moved = updateEventsAtomically { events ->
                events.mapTo(ArrayList(events.size)) { event ->
                    newIdsByOldId[event.songId]?.let { event.copy(songId = it) } ?: event
                }
            }
            check(moved) { "Could not store the playback history" }
        }
        reloadHistory()
    }

    /** For after stored plays were changed by something else. */
    suspend fun reloadHistory() {
        roomHistoryMutex.withLock {
            synchronized(fileLock) { cachedEvents = null }
        }
        notifyHistoryReplaced()
    }

    private fun notifyHistoryReplaced() {
        _historyReplaced.tryEmit(Unit)
        notifyStatsChanged()
    }

    private fun mergeEvents(base: List<PlaybackEvent>, added: List<PlaybackEvent>): MutableList<PlaybackEvent> =
        (base + added)
            .map { event -> sanitizeEvent(event) }
            .distinctBy { event ->
                "${event.songId}:${event.startMillis()}:${event.endMillis()}:${event.durationMs}"
            }
            .sortedBy { event -> event.timestamp }
            .toMutableList()

    fun requestRefresh() {
        notifyStatsChanged()
    }

    private suspend fun ensureMigratedToRoomIfNeeded(dao: PlaybackEventDao) {
        if (roomMigrationChecked) return
        roomHistoryMutex.withLock { migrateLegacyHistoryLocked(dao) }
    }

    /**
     * Moves playback_history.json into Room; the caller holds [roomHistoryMutex]. The file is
     * deleted only once its plays are stored, so its presence is what marks the move as unfinished.
     * Plays recorded in the meantime, or rows of a move that stopped before the delete, are merged.
     */
    private suspend fun migrateLegacyHistoryLocked(dao: PlaybackEventDao) {
        if (roomMigrationChecked) return
        try {
            if (historyFile.exists()) {
                val raw = synchronized(fileLock) {
                    atomicHistoryFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
                }
                val legacyEvents = parseLegacyHistoryOrNull(raw)
                if (legacyEvents == null) {
                    // Keep the unreadable file, but do not parse it again on every play.
                    roomMigrationChecked = true
                    return
                }
                if (legacyEvents.isNotEmpty()) {
                    val merged = mergeEvents(legacyEvents, dao.getAllOrdered().map { it.toEvent() })
                    dao.replaceAll(merged.map { it.toEntity() })
                    synchronized(fileLock) { cachedEvents = merged }
                }
                atomicHistoryFile.delete()
            }
            roomMigrationChecked = true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.e(e, "Failed migrating legacy playback_history.json to Room; will retry")
        }
    }

    private fun parseLegacyHistoryOrNull(raw: String): List<PlaybackEvent>? {
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val element = gson.fromJson(raw, JsonElement::class.java)
            check(element.isJsonArray) { "Playback history is not a JSON array" }
            parseElement(element)
        }.onFailure { Timber.e(it, "Unreadable playback_history.json left in place") }.getOrNull()
    }

    private suspend fun readEvents(): List<PlaybackEvent> {
        synchronized(fileLock) { cachedEvents?.toList() }?.let { return it }
        val dao = playbackEventDao
        if (dao != null) {
            return roomHistoryMutex.withLock {
                migrateLegacyHistoryLocked(dao)
                synchronized(fileLock) { cachedEvents?.toList() }
                    ?: dao.getAllOrdered().map { it.toEvent() }.also { loaded ->
                        synchronized(fileLock) { cachedEvents = loaded.toMutableList() }
                    }
            }
        }
        val raw = synchronized(fileLock) { readRawHistoryLocked() }
        val parsed = parseEvents(raw)
        return synchronized(fileLock) {
            if (cachedEvents == null) cachedEvents = parsed
            cachedEvents!!.toList()
        }
    }

    private fun PlaybackEvent.toEntity(): PlaybackEventEntity {
        val sanitized = sanitizeEvent(this)
        return PlaybackEventEntity(
            songId = sanitized.songId,
            timestamp = sanitized.timestamp,
            durationMs = sanitized.durationMs,
            startTimestamp = sanitized.startMillis(),
            endTimestamp = sanitized.endMillis()
        )
    }

    private fun PlaybackEventEntity.toEvent(): PlaybackEvent = PlaybackEvent(
        songId = songId,
        timestamp = timestamp,
        durationMs = durationMs,
        startTimestamp = startTimestamp,
        endTimestamp = endTimestamp
    )

    private fun readRawHistoryLocked(): String? {
        return runCatching {
            atomicHistoryFile.openRead().bufferedReader(Charsets.UTF_8).use { it.readText() }
        }
            .onFailure { throwable ->
                if (throwable !is FileNotFoundException) {
                    Timber.e(throwable, "Failed reading playback history")
                }
            }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
    }

    private fun parseEvents(raw: String?): MutableList<PlaybackEvent> {
        if (raw.isNullOrBlank()) {
            return mutableListOf()
        }

        return runCatching {
            val element = gson.fromJson(raw, JsonElement::class.java)
            parseElement(element)
        }.getOrElse { throwable ->
            Timber.e(throwable, "Failed parsing playback history")
            mutableListOf()
        }
    }

    private fun parseElement(element: JsonElement?): MutableList<PlaybackEvent> {
        if (element == null || element.isJsonNull) return mutableListOf()
        if (element.isJsonArray) {
            val parsed: MutableList<PlaybackEvent> = gson.fromJson(element, eventsType)
            return parsed.mapTo(mutableListOf()) { sanitizeEvent(it) }
        }
        return mutableListOf()
    }

    private fun sanitizeEvent(event: PlaybackEvent): PlaybackEvent {
        val safeDuration = event.durationMs.coerceAtLeast(0L)
        val safeEnd = (event.endTimestamp ?: event.timestamp).coerceAtLeast(0L)
        val safeStart = when {
            event.startTimestamp != null -> event.startTimestamp.coerceIn(0L, safeEnd)
            safeDuration > 0L -> (safeEnd - safeDuration).coerceAtLeast(0L)
            else -> safeEnd
        }
        val normalizedDuration = (safeEnd - safeStart).coerceAtLeast(0L)
        val finalDuration = when {
            event.startTimestamp == null && safeDuration in 1 until normalizedDuration -> safeDuration
            else -> normalizedDuration
        }
        val finalStart = (safeEnd - finalDuration).coerceAtLeast(0L)
        return event.copy(
            songId = event.songId,
            timestamp = safeEnd,
            durationMs = finalDuration,
            startTimestamp = finalStart,
            endTimestamp = safeEnd
        )
    }

    /** [events] clipped to [lowerBound]..[upperBound]; events with nothing left inside are dropped. */
    private fun clipEvents(
        events: List<PlaybackEvent>,
        lowerBound: Long?,
        upperBound: Long
    ): List<PlaybackEvent> {
        val lower = lowerBound ?: Long.MIN_VALUE
        return events.mapNotNull { event ->
            val start = event.startMillis()
            val end = event.endMillis()
            if (end < lower || start > upperBound) {
                return@mapNotNull null
            }

            val clippedStart = max(start, lower)
            val clippedEnd = min(end, upperBound)
            val clippedDuration = (clippedEnd - clippedStart).coerceAtLeast(0L)
            if (clippedDuration <= 0L) {
                return@mapNotNull null
            }

            event.copy(
                timestamp = clippedEnd,
                durationMs = clippedDuration,
                startTimestamp = clippedStart,
                endTimestamp = clippedEnd
            )
        }
    }

    private fun mergeSongEvents(events: List<PlaybackEvent>): List<PlaybackSegment> {
        if (events.isEmpty()) return emptyList()
        val sorted = events.sortedBy { it.startMillis() }
        val songId = sorted.first().songId
        val segments = mutableListOf<PlaybackSegment>()
        var currentStart = sorted.first().startMillis()
        var currentEnd = sorted.first().endMillis()
        for (index in 1 until sorted.size) {
            val event = sorted[index]
            val start = event.startMillis()
            val end = event.endMillis()
            if (start <= currentEnd + SEGMENT_JOIN_TOLERANCE_MS) {
                currentEnd = max(currentEnd, end)
            } else {
                segments += PlaybackSegment(songId, currentStart, currentEnd)
                currentStart = start
                currentEnd = end
            }
        }
        segments += PlaybackSegment(songId, currentStart, currentEnd)
        return segments
    }

    private fun mergeSpans(spans: List<PlaybackSpan>): List<PlaybackSpan> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.startMillis }
        val merged = mutableListOf<PlaybackSpan>()
        var currentStart = sorted.first().startMillis
        var currentEnd = sorted.first().endMillis
        for (index in 1 until sorted.size) {
            val span = sorted[index]
            val start = span.startMillis
            val end = span.endMillis
            if (start <= currentEnd + SEGMENT_JOIN_TOLERANCE_MS) {
                currentEnd = max(currentEnd, end)
            } else {
                merged += PlaybackSpan(currentStart, currentEnd)
                currentStart = start
                currentEnd = end
            }
        }
        merged += PlaybackSpan(currentStart, currentEnd)
        return merged
    }

    private data class DaySlice(
        val date: LocalDate,
        val durationMs: Long
    )

    private data class ArtistSongPlayback(
        val artist: String,
        val songId: String,
        val segments: List<PlaybackSegment>
    )

    private fun statsArtistNames(song: Song?): List<String> {
        if (song == null) return listOf(UNKNOWN_ARTIST)

        val separatedArtists = song.artists
            .sortedByDescending { it.isPrimary }
            .map { it.name.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { it.normalizedArtistKey() }
        if (separatedArtists.isNotEmpty()) {
            return separatedArtists
        }

        val fallbackArtist = song.displayArtist.trim()
        return listOf(fallbackArtist.ifBlank { UNKNOWN_ARTIST })
    }

    private fun String.normalizedArtistKey(): String = trim().lowercase(Locale.ROOT)

    private fun sliceSpanByDay(span: PlaybackSpan, zoneId: ZoneId): List<DaySlice> {
        if (span.durationMs <= 0L) return emptyList()
        val slices = mutableListOf<DaySlice>()
        var cursor = span.startMillis
        val end = span.endMillis
        while (cursor < end) {
            val zoned = Instant.ofEpochMilli(cursor).atZone(zoneId)
            val dayStart = zoned.toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
            val nextDayStart = zoned.toLocalDate().plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli()
            val sliceEnd = min(end, nextDayStart)
            val sliceDuration = (sliceEnd - cursor).coerceAtLeast(0L)
            if (sliceDuration > 0L) {
                slices += DaySlice(zoned.toLocalDate(), sliceDuration)
            }
            cursor = sliceEnd
        }
        return slices
    }

    private fun computeDayListeningDistribution(
        spans: List<PlaybackSpan>,
        zoneId: ZoneId,
        range: StatsTimeRange,
        startBound: Long?,
        endBound: Long,
        bucketSizeMinutes: Int = 5
    ): DayListeningDistribution? {
        if (spans.isEmpty()) return null
        val bucketDurationMs = TimeUnit.MINUTES.toMillis(bucketSizeMinutes.toLong())
        val minutesPerDay = TimeUnit.DAYS.toMinutes(1)
        val bucketCount = (minutesPerDay / bucketSizeMinutes).toInt().coerceAtLeast(1)
        val totals = LongArray(bucketCount)
        val totalsByDay = mutableMapOf<LocalDate, LongArray>()
        spans.forEach { span ->
            var cursor = span.startMillis
            val end = span.endMillis
            while (cursor < end) {
                val zoned = Instant.ofEpochMilli(cursor).atZone(zoneId)
                val day = zoned.toLocalDate()
                val dayStart = day.atStartOfDay(zoneId).toInstant().toEpochMilli()
                var bucketIndex = ((cursor - dayStart) / bucketDurationMs).toInt()
                if (bucketIndex >= bucketCount) {
                    bucketIndex = bucketCount - 1
                } else if (bucketIndex < 0) {
                    bucketIndex = 0
                }
                val bucketStart = dayStart + bucketIndex * bucketDurationMs
                val bucketEnd = min(end, bucketStart + bucketDurationMs)
                val contribution = (bucketEnd - cursor).coerceAtLeast(0L)
                if (contribution > 0L) {
                    totals[bucketIndex] += contribution
                    val dayTotals = totalsByDay.getOrPut(day) { LongArray(bucketCount) }
                    dayTotals[bucketIndex] += contribution
                }
                cursor = if (bucketEnd > cursor) bucketEnd else end
            }
        }
        val buckets = buildList {
            for (index in 0 until bucketCount) {
                val durationMs = totals[index]
                if (durationMs > 0L) {
                    add(
                        DailyListeningBucket(
                            startMinute = index * bucketSizeMinutes,
                            endMinuteExclusive = (index + 1) * bucketSizeMinutes,
                            totalDurationMs = durationMs
                        )
                    )
                }
            }
        }
        if (buckets.isEmpty()) return null
        val maxBucketDuration = buckets.maxOf { it.totalDurationMs }.coerceAtLeast(0L)

        val daySequence: List<LocalDate> = when (range) {
            StatsTimeRange.DAY -> {
                val anchor = startBound?.let { Instant.ofEpochMilli(it) }
                    ?: spans.minOfOrNull { Instant.ofEpochMilli(it.startMillis) }
                    ?: Instant.ofEpochMilli(endBound)
                listOf(anchor.atZone(zoneId).toLocalDate())
            }
            StatsTimeRange.WEEK -> {
                val anchor = startBound?.let { Instant.ofEpochMilli(it) }
                    ?: spans.minOfOrNull { Instant.ofEpochMilli(it.startMillis) }
                    ?: Instant.ofEpochMilli(endBound)
                val startDate = anchor.atZone(zoneId).toLocalDate()
                (0 until 7).map { offset -> startDate.plusDays(offset.toLong()) }
            }
            else -> totalsByDay.keys.sorted()
        }

        val days = daySequence.map { date ->
            val bucketTotals = totalsByDay[date]
            val dayBuckets = buildList {
                if (bucketTotals != null) {
                    for (index in 0 until bucketCount) {
                        val duration = bucketTotals[index]
                        if (duration > 0L) {
                            add(
                                DailyListeningBucket(
                                    startMinute = index * bucketSizeMinutes,
                                    endMinuteExclusive = (index + 1) * bucketSizeMinutes,
                                    totalDurationMs = duration
                                )
                            )
                        }
                    }
                }
            }
            val totalDuration = bucketTotals?.sumOf { it } ?: 0L
            DailyListeningDay(
                date = date,
                buckets = dayBuckets,
                totalDurationMs = totalDuration
            )
        }

        return DayListeningDistribution(
            bucketSizeMinutes = bucketSizeMinutes,
            buckets = buckets,
            maxBucketDurationMs = maxBucketDuration,
            days = days
        )
    }

    private data class ListeningSessionAggregate(
        var start: Long,
        var end: Long,
        var totalDuration: Long,
        var playCount: Int
    )

    private fun computeListeningSessions(spans: List<PlaybackSpan>): List<ListeningSessionAggregate> {
        if (spans.isEmpty()) return emptyList()
        val sorted = spans.sortedBy { it.startMillis }
        val sessions = mutableListOf<ListeningSessionAggregate>()

        var current = ListeningSessionAggregate(
            start = sorted.first().startMillis,
            end = sorted.first().endMillis,
            totalDuration = sorted.first().durationMs,
            playCount = 1
        )

        for (index in 1 until sorted.size) {
            val span = sorted[index]
            val spanStart = span.startMillis
            val spanEnd = span.endMillis
            val gap = spanStart - current.end
            if (gap <= sessionGapThresholdMs) {
                current.end = max(current.end, spanEnd)
                current.totalDuration += span.durationMs
                current.playCount += 1
            } else {
                sessions += current
                current = ListeningSessionAggregate(
                    start = spanStart,
                    end = spanEnd,
                    totalDuration = span.durationMs,
                    playCount = 1
                )
            }
        }

        sessions += current
        return sessions
    }

    private fun updateEventsAtomically(
        transform: (MutableList<PlaybackEvent>) -> MutableList<PlaybackEvent>
    ): Boolean {
        repeat(MAX_FILE_UPDATE_RETRIES) {
            val rawSnapshot = synchronized(fileLock) { readRawHistoryLocked() }
            val updatedEvents = transform(parseEvents(rawSnapshot))
            val payload = serializeEvents(updatedEvents)

            val writeSucceeded = synchronized(fileLock) {
                val latestRaw = readRawHistoryLocked()
                if (latestRaw != rawSnapshot) {
                    return@synchronized false
                }
                val result = writePayloadLocked(payload)
                if (result) cachedEvents = null
                result
            }
            if (writeSucceeded) {
                return true
            }
        }

        val fallbackRawSnapshot = synchronized(fileLock) { readRawHistoryLocked() }
        val payload = serializeEvents(transform(parseEvents(fallbackRawSnapshot)))
        return synchronized(fileLock) {
            val result = writePayloadLocked(payload)
            if (result) cachedEvents = null
            result
        }
    }

    private fun serializeEvents(events: List<PlaybackEvent>): ByteArray {
        val sanitized = events.map { sanitizeEvent(it) }
        return gson.toJson(sanitized).toByteArray(Charsets.UTF_8)
    }

    private fun writePayloadLocked(payload: ByteArray): Boolean {
        var outputStream: FileOutputStream? = null
        return runCatching {
            val parent = historyFile.parentFile
            if (parent != null && !parent.exists() && !parent.mkdirs()) {
                Timber.w("Unable to ensure playback history directory: ${parent.absolutePath}")
            }
            outputStream = atomicHistoryFile.startWrite()
            outputStream?.write(payload)
            outputStream?.fd?.sync()
            outputStream?.let { atomicHistoryFile.finishWrite(it) }
            outputStream = null
            true
        }.onFailure { throwable ->
            outputStream?.let { stream -> atomicHistoryFile.failWrite(stream) }
            Timber.e(throwable, "Failed to persist playback history")
        }.getOrDefault(false)
    }

    private fun accumulateTimelineEntries(
        buckets: List<TimelineBucket>,
        spans: List<PlaybackSpan>
    ): List<TimelineEntry> {
        if (buckets.isEmpty()) return emptyList()
        val durationByBucket = LongArray(buckets.size)
        val playCountByBucket = DoubleArray(buckets.size)
        spans.forEach { span ->
            val spanStart = span.startMillis
            val spanEnd = span.endMillis
            val spanDuration = span.durationMs
            if (spanDuration <= 0L) return@forEach
            buckets.forEachIndexed { index, bucket ->
                val bucketEndExclusive = if (bucket.inclusiveEnd) bucket.endMillis + 1 else bucket.endMillis
                val overlapStart = max(spanStart, bucket.startMillis)
                val overlapEnd = min(spanEnd, bucketEndExclusive)
                val overlap = (overlapEnd - overlapStart).coerceAtLeast(0L)
                if (overlap > 0) {
                    durationByBucket[index] += overlap
                    playCountByBucket[index] += overlap.toDouble() / spanDuration.toDouble()
                }
            }
        }
        return buckets.mapIndexed { index, bucket ->
            TimelineEntry(
                label = bucket.label,
                totalDurationMs = durationByBucket[index],
                playCount = playCountByBucket[index].roundToInt()
            )
        }
    }

    private fun createTimelineBuckets(
        range: StatsTimeRange,
        zoneId: ZoneId,
        now: Instant,
        spans: List<PlaybackSpan>,
        fallbackStart: Long
    ): List<TimelineBucket> {
        return when (range) {
            StatsTimeRange.DAY -> createDayBuckets(zoneId, now)
            StatsTimeRange.WEEK -> createWeekBuckets(zoneId, now)
            StatsTimeRange.MONTH -> createMonthBuckets(zoneId, now)
            StatsTimeRange.YEAR -> createYearBuckets(zoneId, now)
            StatsTimeRange.ALL -> createAllTimeBuckets(zoneId, spans, fallbackStart, now)
        }
    }

    private fun createDayBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val dayStart = now.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant()
        // Kept as English "7am"-style labels on purpose: StatsScreen.convertHourLabel parses
        // them and re-formats the hour for the current locale and 12/24-hour setting.
        return (0 until 6).map { index ->
            val bucketStart = dayStart.plus(Duration.ofHours((index * 4).toLong()))
            val bucketEnd = bucketStart.plus(Duration.ofHours(4))
            val label = DAY_BUCKET_HOUR_FORMATTER.format(bucketStart.atZone(zoneId)).lowercase(Locale.US)
            TimelineBucket(
                label = label,
                startMillis = bucketStart.toEpochMilli(),
                endMillis = bucketEnd.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createWeekBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val startOfWeek = now.atZone(zoneId)
            .toLocalDate()
            .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        return (0 until 7).map { index ->
            val day = startOfWeek.plusDays(index.toLong())
            val start = day.atStartOfDay(zoneId).toInstant()
            val end = day.plusDays(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                // Standalone forms: these are chart axis labels, not words inside a date.
                label = day.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createMonthBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val yearMonth = YearMonth.from(now.atZone(zoneId))
        val daysInMonth = yearMonth.lengthOfMonth()
        val bucketCount = 4
        return buildList {
            repeat(bucketCount) { index ->
                val startDay = index * 7 + 1
                if (startDay > daysInMonth) {
                    return@repeat
                }
                val endDay = if (index == bucketCount - 1) {
                    daysInMonth
                } else {
                    minOf(startDay + 6, daysInMonth)
                }
                val start = yearMonth.atDay(startDay).atStartOfDay(zoneId).toInstant()
                val end = yearMonth.atDay(endDay).plusDays(1).atStartOfDay(zoneId).toInstant()
                add(
                    TimelineBucket(
                        label = context.getString(R.string.presentation_batch_g_stats_week_label, index + 1),
                        startMillis = start.toEpochMilli(),
                        endMillis = end.toEpochMilli(),
                        inclusiveEnd = false
                    )
                )
            }
        }
    }

    private fun createYearBuckets(zoneId: ZoneId, now: Instant): List<TimelineBucket> {
        val year = Year.from(now.atZone(zoneId))
        return (1..12).map { monthIndex ->
            val start = year.atMonth(monthIndex).atDay(1).atStartOfDay(zoneId).toInstant()
            val end = year.atMonth(monthIndex).atEndOfMonth().plusDays(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                // Standalone, not the in-date form: Russian would otherwise show "мая" ("of May").
                label = year.atMonth(monthIndex).month.getDisplayName(TextStyle.SHORT_STANDALONE, Locale.getDefault()),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun createAllTimeBuckets(
        zoneId: ZoneId,
        spans: List<PlaybackSpan>,
        fallbackStart: Long,
        now: Instant
    ): List<TimelineBucket> {
        val allSpans = if (spans.isEmpty()) listOf(PlaybackSpan(fallbackStart, fallbackStart)) else spans
        val minTimestamp = allSpans.minOfOrNull { it.startMillis } ?: fallbackStart
        val maxTimestamp = allSpans.maxOfOrNull { it.endMillis } ?: now.toEpochMilli()
        val startYear = Instant.ofEpochMilli(minTimestamp).atZone(zoneId).year
        val endYear = Instant.ofEpochMilli(maxTimestamp).atZone(zoneId).year
        if (startYear > endYear) return emptyList()
        return (startYear..endYear).map { yearValue ->
            val year = Year.of(yearValue)
            val start = year.atDay(1).atStartOfDay(zoneId).toInstant()
            val end = year.plusYears(1).atDay(1).atStartOfDay(zoneId).toInstant()
            TimelineBucket(
                label = yearValue.toString(),
                startMillis = start.toEpochMilli(),
                endMillis = end.toEpochMilli(),
                inclusiveEnd = false
            )
        }
    }

    private fun StatsTimeRange.resolveBounds(
        events: List<PlaybackEvent>,
        nowMillis: Long,
        zoneId: ZoneId
    ): Pair<Long?, Long> {
        val nowInstant = Instant.ofEpochMilli(nowMillis)
        return when (this) {
            StatsTimeRange.DAY -> {
                val start = nowInstant.atZone(zoneId).toLocalDate().atStartOfDay(zoneId).toInstant().toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.WEEK -> {
                val start = nowInstant.atZone(zoneId)
                    .toLocalDate()
                    .with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.MONTH -> {
                val start = YearMonth.from(nowInstant.atZone(zoneId))
                    .atDay(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.YEAR -> {
                val start = nowInstant.atZone(zoneId)
                    .toLocalDate()
                    .withDayOfYear(1)
                    .atStartOfDay(zoneId)
                    .toInstant()
                    .toEpochMilli()
                start to nowMillis
            }
            StatsTimeRange.ALL -> {
                val start = events.minOfOrNull { it.startMillis() }
                start to nowMillis
            }
        }
    }

    private data class TimelineBucket(
        val label: String,
        val startMillis: Long,
        val endMillis: Long,
        val inclusiveEnd: Boolean
    )

    private fun PlaybackEvent.startMillis(): Long {
        val end = (endTimestamp ?: timestamp).coerceAtLeast(0L)
        val inferredStart = (startTimestamp ?: (end - durationMs)).coerceAtLeast(0L)
        return min(inferredStart, end)
    }

    private fun PlaybackEvent.endMillis(): Long {
        val end = (endTimestamp ?: timestamp).coerceAtLeast(0L)
        val start = startMillis()
        return max(end, start)
    }

    private fun notifyStatsChanged() {
        _refreshVersion.update { current ->
            if (current == Long.MAX_VALUE) {
                1L
            } else {
                current + 1L
            }
        }
    }

    companion object {
        private const val DEFAULT_PLAYBACK_HISTORY_LIMIT = 500
        private const val MAX_PLAYBACK_HISTORY_LIMIT = 5_000
        private const val MAX_FILE_UPDATE_RETRIES = 3

        /**
         * Buckets the summaries use for songs without an artist, album or genre, and for plays of
         * songs no longer in the library. They are grouping keys, not display text.
         */
        internal const val UNKNOWN_ARTIST = "Unknown Artist"
        internal const val UNKNOWN_ALBUM = "Unknown Album"
        internal const val UNKNOWN_GENRE = "Unknown Genre"

        /** Spellings MediaStore and SyncWorker keep for missing tags, lowercased. */
        private val MISSING_TAG_PLACEHOLDERS = setOf("unknown", "<unknown>")

        /**
         * True for [value] being the [bucket] this repository groups untagged or deleted songs
         * under, or a placeholder MediaStore reports for a missing tag ("<unknown>"/"unknown").
         * Such names are kept out of rankings and never get artist pictures looked up.
         */
        internal fun isMissingTag(value: String, bucket: String): Boolean {
            val normalized = value.trim().lowercase(Locale.ROOT)
            return normalized.isEmpty() ||
                normalized in MISSING_TAG_PLACEHOLDERS ||
                normalized == bucket.lowercase(Locale.ROOT)
        }

        /** Entries in each top list of a summary. */
        private const val TOP_RANKING_LIMIT = 5

        /**
         * Entries in each top list of a recap: enough that its top five stay full once the
         * entries it hides are left out. Genres hide the most: the unknown bucket and every
         * cloud source placeholder.
         */
        private val RECAP_RANKING_LIMIT = TOP_RANKING_LIMIT + 1 + GenreParser.SOURCE_PLACEHOLDERS.size

        private val MAX_HISTORY_AGE_MS = TimeUnit.DAYS.toMillis(730)
        private const val SEGMENT_JOIN_TOLERANCE_MS = 0L
        private const val MAX_SONG_STATS_COUNT = 100
        private val DAY_BUCKET_HOUR_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("ha", Locale.US)
    }
}

enum class StatsTimeRange {
    DAY,
    WEEK,
    MONTH,
    YEAR,
    ALL
}
