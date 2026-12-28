package com.pixel.player.data.repository

import android.content.Context
import android.net.ConnectivityManager
import androidx.annotation.StringRes
import androidx.core.net.toUri
import com.kyant.taglib.TagLib
import com.pixel.player.R
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsLookupEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.rejects
import com.pixel.player.data.media.AudioMetadataReader
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.EmbeddedLyricsIssue
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SyncedLine
import com.pixel.player.data.network.lyrics.LrcLibApiService
import com.pixel.player.data.network.lyrics.LrcLibResponse
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.utils.EmbeddedLyricsInspector
import com.pixel.player.utils.LyricsImportSecurity
import com.pixel.player.utils.LyricsImportValidationResult
import com.pixel.player.utils.LyricsUtils
import com.pixel.player.utils.MultiLangRomanizer
import com.pixel.player.utils.NetworkRetryUtils
import com.pixel.player.utils.ValidatedLyricsImport
import com.pixel.player.utils.splitUntaggedTitle
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import retrofit2.HttpException
import timber.log.Timber
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.text.Normalizer
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlin.math.abs

private fun Lyrics.isValid(): Boolean = !synced.isNullOrEmpty() || !plain.isNullOrEmpty()

private const val REPLACEMENT_CHARACTER = '\uFFFD'

/**
 * Whether any text these lyrics show was damaged into U+FFFD: a line, its timed words, its
 * translation or its backing vocals, which [Lyrics.plain] leaves out when the main line is sung.
 */
internal fun Lyrics.containsReplacementCharacter(): Boolean =
    plain.orEmpty().any { REPLACEMENT_CHARACTER in it } ||
        synced.orEmpty().any { it.containsReplacementCharacter() }

private fun SyncedLine.containsReplacementCharacter(): Boolean =
    REPLACEMENT_CHARACTER in line ||
        translation.orEmpty().contains(REPLACEMENT_CHARACTER) ||
        words.orEmpty().any { REPLACEMENT_CHARACTER in it.word } ||
        background?.let { backing ->
            REPLACEMENT_CHARACTER in backing.text ||
                backing.words.orEmpty().any { REPLACEMENT_CHARACTER in it.word }
        } == true

/** Where automatic lookup finds lyrics. */
private enum class LyricsSource { ONLINE, EMBEDDED, LOCAL_FILE }

private val LyricsSourcePreference.lookupOrder: List<LyricsSource>
    get() = when (this) {
        LyricsSourcePreference.API_FIRST ->
            listOf(LyricsSource.ONLINE, LyricsSource.EMBEDDED, LyricsSource.LOCAL_FILE)
        LyricsSourcePreference.EMBEDDED_FIRST ->
            listOf(LyricsSource.EMBEDDED, LyricsSource.LOCAL_FILE, LyricsSource.ONLINE)
        LyricsSourcePreference.LOCAL_FIRST ->
            listOf(LyricsSource.LOCAL_FILE, LyricsSource.EMBEDDED, LyricsSource.ONLINE)
    }

/** Whether a sync offset that corrects [other] fits these lyrics too: the text may differ, not the times. */
internal fun Lyrics.isTimedLike(other: Lyrics?): Boolean {
    val times = synced?.map(SyncedLine::time)
    return !times.isNullOrEmpty() && times == other?.synced?.map(SyncedLine::time)
}

private data class RemoteSearchStrategy(
    val name: String,
    val query: String? = null,
    val trackName: String? = null,
    val artistName: String? = null
)

/** What LRCLIB answered during one search. Trying another name repeats the requests for the title alone. */
private typealias RemoteAnswers = ConcurrentHashMap<RemoteSearchStrategy, List<LrcLibResponse>>

private class RemoteSearch<T : Any>(
    val match: T?,
    /** Set when LRCLIB did not answer every request, so finding no [match] proves nothing. */
    val failure: Throwable? = null
) {
    /** LRCLIB answered everything and has no match. */
    val foundNothing: Boolean get() = match == null && failure == null
}

private enum class RemoteLyricsMatchMode {
    AUTOMATIC,
    CANDIDATE
}

private data class RemoteLyricsMatch(
    val response: LrcLibResponse,
    val score: Int
)

@Singleton
class LyricsRepositoryImpl @Inject constructor(
    @ApplicationContext private val context: Context,
    private val lrcLibApiServiceProvider: dagger.Lazy<LrcLibApiService>,
    private val lyricsDao: LyricsDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val cloudSongLyrics: CloudSongLyricsSource
) : LyricsRepository {

    private val lrcLibApiService: LrcLibApiService
        get() = lrcLibApiServiceProvider.get()

    companion object {
        private const val TAG = "LyricsRepository"

        private const val MAX_SQL_VARIABLES = 900
        private const val HTTP_NOT_FOUND = 404

        private const val LRCLIB_MIN_DELAY = 100L
        private const val MAX_CALLS_PER_MINUTE = 30
        private const val NETWORK_RETRY_ATTEMPTS = 3
        private const val NETWORK_RETRY_INITIAL_DELAY_MS = 500L

        /** How many of a song's composers are tried. A pop song can credit a dozen. */
        private const val MAX_COMPOSERS = 3

        /** Longest wait for LRCLIB, retries included. */
        private const val ONLINE_LOOKUP_TIMEOUT_MS = 20_000L

        /** The same while the song may still have lyrics in a source further down. */
        private const val ONLINE_FIRST_TIMEOUT_MS = 8_000L

        /** Longest wait for a media server while the song has saved lyrics from another source. */
        private const val SERVER_LYRICS_TIMEOUT_MS = 3_000L

        /** How long a search without a result keeps automatic lookups of the same song offline. */
        private const val MISS_LIFETIME_MS = 7 * 24 * 60 * 60 * 1000L

        private val BRACKETED_QUALIFIER_REGEX = Regex("""[\(\[\{\uFF08\uFF3B\uFF5B\u3010\u300E\u300C\u3014\u3008\u300A]([^)\]\}\uFF09\uFF3D\uFF5D\u3011\u300F\u300D\u3015\u3009\u300B]*)[\)\]\}\uFF09\uFF3D\uFF5D\u3011\u300F\u300D\u3015\u3009\u300B]""")
        private val BRACKETS_REGEX = Regex("""[\p{Ps}\p{Pe}]""")
        private val FEATURE_QUALIFIER_REGEX = Regex("""\b(feat(?:uring)?|ft)\.?\b""", RegexOption.IGNORE_CASE)
        private val TITLE_SEPARATOR_REGEX = Regex("""\s*[-\u2013\u2014:\uFF0D\u00B7\u30FB]\s*""")
        private val TRACK_NUMBER_REGEX = Regex("""^\s*\d{1,3}\s*[\._-]\s+""")
        private val LEADING_NUMBER_REGEX = Regex("^[\\d\\s.\\-\\uFF0D]+")
        private val TITLE_CUT_REGEX = Regex("""[-\(\[\{\uFF08\uFF3B\uFF5B\u3010\u300E\u300C\u3014\u3008\u300A]""")

        // Includes the fullwidth hyphen, the middle dot and the katakana middle dot of CJK titles.
        private val TITLE_SEPARATORS = charArrayOf('-', ',', '(', ')', ':', '\uFF0D', '\u00B7', '\u30FB')

        private val MASH_UP_REGEX = Regex("""\bmash\s+up\b""")
        private val COMBINING_MARKS_REGEX = Regex("""\p{Mn}+""")
        private val APOSTROPHES_REGEX = Regex("""[\u2019'`]""")
        private val NON_WORD_REGEX = Regex("""[^\p{L}\p{N}]+""")
        private val NON_ALPHANUMERIC_REGEX = Regex("[^a-zA-Z0-9]")
        private val FILE_NAME_RESERVED_REGEX = Regex("""[\\/:*?"<>|]""")

        /**
         * Title qualifiers that only name a release of the same recording, written the way
         * [normalizeForMatch] leaves them. "Live", "Radio Edit" or "Taylor's Version" are other
         * recordings with their own timing and must never be listed here.
         */
        private val RELEASE_QUALIFIER_REGEX = Regex(
            """\b(?:(?:(?:19|20)\d{2} )?(?:digital(?:ly)? |mono |stereo )?remaster(?:ed)?(?: version| edition)?(?: (?:19|20)\d{2})?""" +
                """|deluxe(?: edition| version)?|bonus track(?: version)?""" +
                """|(?:album|single|original|lp|explicit) version""" +
                """|(?:official )?(?:music|lyrics?) video|official (?:video|audio))\b"""
        )
        private val TIMING_VARIANT_KEYWORDS = setOf(
            "remix",
            "mix",
            "mashup",
            "bootleg",
            "edit",
            "extended",
            "radio",
            "club",
            "vip",
            "dub",
            "live",
            "acoustic",
            "unplugged",
            "sped",
            "slowed",
            "nightcore",
            "instrumental",
            "karaoke",
            "cover",
            "demo",
            "version",
            "rework",
            "flip",
            "refix"
        )
        private val TITLE_DROP_QUALIFIERS = setOf(
            "explicit",
            "clean",
            "mono",
            "stereo"
        )
        private val UNKNOWN_ARTISTS = setOf(
            "",
            "<unknown>",
            "unknown",
            "unknown artist",
            "various artists",
            "various"
        )
        private val ARTIST_CONNECTOR_TOKENS = setOf(
            "feat",
            "featuring",
            "ft",
            "and",
            "with",
            "x",
            "vs",
            "the"
        )
    }

    private val store =
        LyricsStore(lyricsDao, OpenedFileLyrics { File(context.filesDir, "opened_file_lyrics") })

    private val lastApiCalls = ConcurrentHashMap<String, Long>()
    private val apiCallCounts = ConcurrentHashMap<String, RateLimitWindow>()

    /**
     * The tag fields of the song's audio file, or null when no reader could open it. A seam for
     * tests; production reads the file through [readEmbeddedLyricFields].
     */
    internal var lyricFieldsReader: (Song) -> Map<String, Array<String>>? = { readEmbeddedLyricFields(it) }

    /** The lyrics tag fields of a streamed song's downloaded copy; a seam for tests like [lyricFieldsReader]. */
    internal var offlineCopyFieldsReader: (File) -> Map<String, Array<String>>? = AudioMetadataReader::readLyricsFields

    /** The composer tag of an audio file, or null when it can't be opened; a seam for tests like [lyricFieldsReader]. */
    internal var composersReader: (File) -> List<String>? = AudioMetadataReader::readComposers

    /** Whether the device is on any network, so a request is worth trying; a seam for tests. */
    internal var hasNetwork: () -> Boolean = {
        context.getSystemService(ConnectivityManager::class.java)?.activeNetwork != null
    }

    private suspend fun isExternalLyricsEnabled(): Boolean =
        userPreferencesRepository.externalLyricsEnabledFlow.first()

    /**
     * Sends the requests of [strategies] in parallel. The first answer [accept] finds a match in
     * ends the search and cancels the rest; an answer it finds nothing in is just one of them.
     */
    private suspend fun <T : Any> searchLrcLib(
        strategies: List<RemoteSearchStrategy>,
        known: RemoteAnswers,
        accept: (List<LrcLibResponse>) -> T?
    ): RemoteSearch<T> = coroutineScope {
        val answers = Channel<Result<List<LrcLibResponse>>>(capacity = strategies.size)
        val jobs = strategies.map { strategy ->
            launch {
                val answer = known[strategy]?.let { Result.success(it) }
                    ?: askLrcLib(strategy).onSuccess { known[strategy] = it }
                answers.trySend(answer)
            }
        }

        var failure: Throwable? = null
        repeat(strategies.size) {
            val responses = answers.receive().getOrElse { error ->
                failure = error
                emptyList()
            }
            val match = accept(responses)
            if (match != null) {
                jobs.forEach { it.cancel() }
                return@coroutineScope RemoteSearch(match)
            }
        }
        RemoteSearch(match = null, failure = failure)
    }

    private suspend fun askLrcLib(strategy: RemoteSearchStrategy): Result<List<LrcLibResponse>> = try {
        val responses = withNetworkRetry(operationName = "lrclib_strategy:${strategy.name}") {
            lrcLibApiService.searchLyrics(strategy.query, strategy.trackName, strategy.artistName)
        }
        Result.success(responses?.distinctBy { it.id }.orEmpty())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.tag(TAG).d("Strategy ${strategy.name} failed: ${e.message}")
        // Any other status, such as a block by the network in between, says nothing about the song.
        if (e is HttpException && e.code() == HTTP_NOT_FOUND) Result.success(emptyList()) else Result.failure(e)
    }

    private suspend fun <T> withNetworkRetry(operationName: String, block: suspend () -> T): T =
        NetworkRetryUtils.withNetworkRetry(
            operationName = operationName,
            maxAttempts = NETWORK_RETRY_ATTEMPTS,
            initialDelayMs = NETWORK_RETRY_INITIAL_DELAY_MS,
            onRetry = { attempt, attempts, throwable ->
                Timber.tag(TAG).d(
                    "Retrying $operationName after failure ($attempt/$attempts): ${throwable.message}"
                )
            },
            block = block
        )

    /**
     * Calculate delay needed before next API call (matching Rhythm)
     */
    private data class RateLimitWindow(
        val windowStartMillis: Long,
        val count: Int
    )

    private fun calculateApiDelay(apiName: String, currentTime: Long): Long {
        val lastCall = lastApiCalls[apiName] ?: 0L
        val minDelay = when (apiName.lowercase()) {
            "lrclib" -> LRCLIB_MIN_DELAY
            else -> 250L
        }

        val timeSinceLastCall = currentTime - lastCall
        if (timeSinceLastCall < minDelay) {
            return minDelay - timeSinceLastCall
        }

        // Check if we're making too many calls in the current fixed 60s window
        val window = apiCallCounts[apiName]
        val callsInLastMinute = if (window != null && (currentTime - window.windowStartMillis) < 60000L) {
            window.count
        } else {
            0
        }
        if (callsInLastMinute >= MAX_CALLS_PER_MINUTE) {
            // Exponential backoff
            return minDelay * 2
        }

        return 0L
    }

    /**
     * Update last API call timestamp (matching Rhythm)
     */
    private fun updateLastApiCall(apiName: String, timestamp: Long) {
        lastApiCalls[apiName] = timestamp

        val currentWindow = apiCallCounts[apiName]
        val updatedWindow = if (currentWindow == null || (timestamp - currentWindow.windowStartMillis) >= 60000L) {
            RateLimitWindow(
                windowStartMillis = timestamp,
                count = 1
            )
        } else {
            currentWindow.copy(count = currentWindow.count + 1)
        }
        apiCallCounts[apiName] = updatedWindow
    }

    override suspend fun resolveLyrics(
        song: Song,
        sourcePreference: LyricsSourcePreference,
        embeddedFallback: EmbeddedLyricsFallbackPolicy
    ): LyricsResolution = withContext(Dispatchers.IO) {
        val lookup = LyricsLookup(song, store.lyrics(song.id), store.lookup(song.id), mayAskServer = true)
        lookup.userChoice()?.let { return@withContext LyricsResolution.Found(it) }

        val order = sourcePreference.lookupOrder
        for (source in order) {
            lookup.find(source)?.let { return@withContext LyricsResolution.Found(it) }
            if (source != LyricsSource.ONLINE || lookup.hasUserChoice || !canSearchAutomatically(song, lookup.memory)) {
                continue
            }
            val unreadableTag = lookup.unreadableTag
            if (unreadableTag != null) {
                when (embeddedFallback) {
                    EmbeddedLyricsFallbackPolicy.ASK ->
                        return@withContext LyricsResolution.EmbeddedUnusable(embeddedLyricsIssue(song, unreadableTag))
                    EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED -> continue
                    EmbeddedLyricsFallbackPolicy.GO_ONLINE -> Unit
                }
            }
            val timeoutMs = if (source == order.last()) ONLINE_LOOKUP_TIMEOUT_MS else ONLINE_FIRST_TIMEOUT_MS
            lookup.clean(searchAutomatically(song, lookup.memory, timeoutMs))
                ?.let { return@withContext LyricsResolution.Found(it) }
        }

        lookup.damaged?.let { LyricsResolution.Found(it) } ?: LyricsResolution.NotFound
    }

    override suspend fun findOfflineLyrics(
        song: Song,
        sourcePreference: LyricsSourcePreference
    ): OfflineLyrics = withContext(Dispatchers.IO) {
        val lookup = LyricsLookup(song, store.lyrics(song.id), store.lookup(song.id), mayAskServer = false)
        lookup.userChoice()?.let { return@withContext OfflineLyrics.Found(it, OfflineLyrics.Origin.SAVED) }

        for (source in sourcePreference.lookupOrder) {
            val lyrics = lookup.find(source)
            if (lyrics != null) {
                val origin = when (source) {
                    LyricsSource.ONLINE -> OfflineLyrics.Origin.SAVED
                    LyricsSource.EMBEDDED -> OfflineLyrics.Origin.EMBEDDED
                    LyricsSource.LOCAL_FILE -> OfflineLyrics.Origin.LOCAL_FILE
                }
                return@withContext OfflineLyrics.Found(lyrics, origin)
            }
            // What ranks below an online search is no reason to skip it.
            if (source == LyricsSource.ONLINE) break
        }
        OfflineLyrics.Missing(lookup.unreadableTag?.kind)
    }

    override suspend fun currentLyrics(song: Song): Lyrics? = withContext(Dispatchers.IO) {
        val lookup = LyricsLookup(song, store.lyrics(song.id), store.lookup(song.id), mayAskServer = false)
        lookup.userChoice()
            ?: userPreferencesRepository.lyricsSourcePreferenceFlow.first().lookupOrder
                .firstNotNullOfOrNull { lookup.find(it) }
            ?: lookup.damaged
    }

    /** One walk through a song's sources. Nothing in here goes to LRCLIB. */
    private inner class LyricsLookup(
        private val song: Song,
        private val saved: LyricsEntity?,
        val memory: LyricsLookupEntity?,
        private val mayAskServer: Boolean
    ) {
        private val chosen: Lyrics? =
            saved?.takeIf { LyricsOrigin.isUserChoice(it.source) }?.let { parseSavedLyrics(it) }

        val hasUserChoice: Boolean get() = chosen != null

        /** The song's lyrics tag, once the embedded source had its turn and could not read it. */
        var unreadableTag: EmbeddedLyricsInspector.Result.Unusable? = null
            private set

        /** The first lyrics found with letters lost to U+FFFD: shown when no source has clean ones. */
        var damaged: Lyrics? = null
            private set

        fun userChoice(): Lyrics? = clean(chosen)

        /** [lyrics] if they can be shown as they are. Damaged ones are put aside in [damaged]. */
        fun clean(lyrics: Lyrics?): Lyrics? {
            if (lyrics == null || !lyrics.isValid()) return null
            if (!lyrics.containsReplacementCharacter()) return lyrics
            if (damaged == null) damaged = lyrics
            return null
        }

        suspend fun find(source: LyricsSource): Lyrics? {
            val lyrics = try {
                when (source) {
                    LyricsSource.ONLINE -> savedFrom(LyricsOrigin.REMOTE)
                    LyricsSource.EMBEDDED -> findEmbedded()
                    LyricsSource.LOCAL_FILE -> readLocalLyricsFile(song) ?: savedFrom(LyricsOrigin.LOCAL_FILE)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Could not read lyrics from $source")
                null
            }
            return clean(lyrics)
        }

        private fun savedFrom(origin: String): Lyrics? =
            saved?.takeIf { it.source == origin }?.let { parseSavedLyrics(it) }

        private suspend fun findEmbedded(): Lyrics? {
            when (val tag = inspectEmbeddedLyrics(song)) {
                // Picked lyrics are also written into the file, where a reset can't remove them.
                is EmbeddedLyricsInspector.Result.Usable -> if (!memory.rejects(tag.rawText)) return tag.lyrics
                is EmbeddedLyricsInspector.Result.Unusable -> {
                    logUnreadableEmbeddedLyrics(tag)
                    unreadableTag = tag
                    // The song may have been streamed, with its server's lyrics, before its download.
                    return savedFrom(LyricsOrigin.SERVER)
                }
                EmbeddedLyricsInspector.Result.Absent -> Unit
            }
            return if (CloudOfflineRepository.isCloudSong(song)) serverLyrics() else null
        }

        /**
         * A streamed song's lyrics from its media server, standing in for the tags the app cannot
         * read from a stream. They never raise the unreadable-tag question: the server parsed them.
         */
        private suspend fun serverLyrics(): Lyrics? {
            savedFrom(LyricsOrigin.SERVER)?.let { return it }
            if (!mayAskServer || !hasNetwork()) return null
            val lyrics = if (saved == null) {
                cloudSongLyrics.serverLyrics(song)
            } else {
                withTimeoutOrNull(SERVER_LYRICS_TIMEOUT_MS) { cloudSongLyrics.serverLyrics(song) }
            }
            if (lyrics == null) return null
            val content = lyricsToRawContent(lyrics) ?: return null
            return keepAutomatic(song, lyrics, content, LyricsOrigin.SERVER)
        }
    }

    /**
     * Saves [lyrics] an automatic source found. The user may have acted while the lookup was
     * running: returns the lyrics they chose meanwhile, or null when they reset these.
     */
    private suspend fun keepAutomatic(song: Song, lyrics: Lyrics, content: String, origin: String): Lyrics? {
        val kept = store.saveAutomatic(song.id, content, !lyrics.synced.isNullOrEmpty(), origin) ?: return null
        return if (kept.source == origin) lyrics else parseSavedLyrics(kept) ?: lyrics
    }

    private suspend fun canSearchAutomatically(song: Song, memory: LyricsLookupEntity?): Boolean =
        // Matches are checked against the song's length, so without one none can be accepted.
        song.duration > 0L && isExternalLyricsEnabled() && !memory.hasMissFor(song) && hasNetwork()

    private fun LyricsLookupEntity?.hasMissFor(song: Song): Boolean =
        this != null && missedQuery == missKey(song) &&
            System.currentTimeMillis() - missedAt in 0L until MISS_LIFETIME_MS

    private fun missKey(song: Song): String = "${song.title}\n${song.displayArtist}\n${song.duration}"

    /** Looks [song] up on LRCLIB and saves the match. A complete search without one is remembered. */
    private suspend fun searchAutomatically(song: Song, memory: LyricsLookupEntity?, timeoutMs: Long): Lyrics? = try {
        val search = withTimeoutOrNull(timeoutMs) {
            val answers = RemoteAnswers()
            suspend fun searchAs(named: Song): RemoteSearch<LyricsSearchResult> {
                awaitRateLimit()
                return searchInRounds(automaticSearchRounds(named), answers) { responses ->
                    rankRemoteLyricsMatches(named, responses, RemoteLyricsMatchMode.AUTOMATIC)
                        .firstNotNullOfOrNull { it.response.toSearchResult()?.takeUnless { found -> memory.rejects(found.rawLyrics) } }
                }
            }

            var latest = searchAs(song)
            if (latest.foundNothing) {
                for (named in composerReadingsOf(song)) {
                    latest = searchAs(named)
                    if (!latest.foundNothing) break
                }
            }
            latest
        }
        val match = search?.match
        when {
            match != null -> keepAutomatic(song, match.lyrics, match.rawLyrics, LyricsOrigin.REMOTE)
            else -> {
                if (search != null && search.failure == null) store.rememberMiss(song.id, missKey(song))
                null
            }
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.tag(TAG).e(e, "LRCLIB lyrics lookup failed: ${e.message}")
        null
    }

    private suspend fun awaitRateLimit() {
        val delayNeeded = calculateApiDelay("lrclib", System.currentTimeMillis())
        if (delayNeeded > 0) delay(delayNeeded)
        updateLastApiCall("lrclib", System.currentTimeMillis())
    }

    /** Runs [rounds] until one has a match, or one fails: LRCLIB in trouble needs no further requests. */
    private suspend fun <T : Any> searchInRounds(
        rounds: List<List<RemoteSearchStrategy>>,
        known: RemoteAnswers,
        accept: (List<LrcLibResponse>) -> T?
    ): RemoteSearch<T> {
        for (round in rounds) {
            val search = searchLrcLib(round, known, accept)
            if (!search.foundNothing) return search
        }
        return RemoteSearch(match = null)
    }

    override suspend fun composersOf(song: Song): List<String> = withContext(Dispatchers.IO) {
        val tagValues = try {
            if (CloudOfflineRepository.isCloudSong(song)) {
                cloudSongLyrics.offlineCopy(song)?.let(composersReader)
            } else {
                composersReader(File(song.path)) ?: readTagFieldsByUri(song)?.let(AudioMetadataReader::composersIn)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Could not read the composer")
            null
        }
        if (tagValues.isNullOrEmpty()) return@withContext emptyList()

        val alreadySearched = (song.artists.map { it.name } + song.artist + song.displayArtist)
            .mapTo(mutableSetOf<String>()) { normalizeForMatch(it) }
        splitComposers(tagValues)
            .filter { !isUnknownArtist(it) && alreadySearched.add(normalizeForMatch(it)) }
            .take(MAX_COMPOSERS)
    }

    /** [song] as it is listed under each of its composers instead of its artist. */
    private suspend fun composerReadingsOf(song: Song): List<Song> =
        composersOf(song).map { song.copy(artist = it, artists = emptyList()) }

    /**
     * The names [song] may be known by. A file without an artist tag is often titled
     * "Artist - Song", and sometimes "Song - Artist": those are read both ways, likelier one first.
     * What follows the dash can also be a version, as in "Song - Live".
     */
    private fun readingsOf(song: Song): List<Song> {
        if (!isUnknownArtist(song.artist)) return listOf(song)
        // The title's guests are listed next to the missing artist and would pass for the artist.
        val untagged = song.copy(artists = emptyList())
        val (first, second) = splitUntaggedTitle(song.title) ?: return listOf(untagged)
        return buildList {
            if (onlyNamesVersion(second)) {
                // Brackets of its own, as in "Live (1997)", would end the added ones early.
                add(untagged.copy(title = "$first (${second.replace(BRACKETS_REGEX, "")})"))
            }
            add(untagged.copy(title = second, artist = first))
            add(untagged.copy(title = first, artist = second))
        }
    }

    /** The readings to send requests for. Those for "Artist - Song" find "Song - Artist" as well. */
    private fun readingsToRequest(song: Song): List<Song> {
        val readings = readingsOf(song)
        return readings.dropLast(1).ifEmpty { readings }
    }

    /** The requests of an automatic search. A later round is only sent when the ones before found nothing. */
    private fun automaticSearchRounds(song: Song): List<List<RemoteSearchStrategy>> =
        readingsToRequest(song).flatMap(::searchRoundsFor)

    private fun searchRoundsFor(reading: Song): List<List<RemoteSearchStrategy>> {
        val title = reading.title.trim()
        val artist = reading.displayArtist.trim().takeUnless(::isUnknownArtist)
        val cleanTitle = title.replace(BRACKETED_QUALIFIER_REGEX, "").trim().ifBlank { title }
        val cleanArtist = artist?.replace(BRACKETED_QUALIFIER_REGEX, "")?.trim()?.ifBlank { artist }
        // "(Live)" or "(Radio Edit)" names a recording of its own, so ask for that one first.
        val variantTitle = title.replace(BRACKETED_QUALIFIER_REGEX) { match ->
            if (timingVariantTokens(match.groupValues[1]).isEmpty()) "" else match.value
        }.trim().ifBlank { title }
        val simplifiedArtist = cleanArtist?.split(" feat.", " ft.", " featuring", " & ", " , ")?.first()?.trim()
        val simplifiedTitle = cleanTitle.split(" feat.", " ft.", " featuring", " (").first().trim()
        val smartTitle = cleanTitleSmart(cleanTitle, hasArtist = cleanArtist != null)
        val separatorIndex = cleanTitle.indexOfAny(TITLE_SEPARATORS)
        // Without an artist to check it against, the start of a title finds other songs.
        val shortTitle = if (separatorIndex > 0 && cleanArtist != null) {
            cleanTitle.substring(0, separatorIndex).trim()
        } else {
            ""
        }

        return buildList {
            if (variantTitle != cleanTitle) {
                add(listOf(RemoteSearchStrategy("variant_track+artist", trackName = variantTitle, artistName = cleanArtist)))
            }
            add(buildList {
                add(RemoteSearchStrategy("track+artist", trackName = cleanTitle, artistName = cleanArtist))
                add(RemoteSearchStrategy("combined_query", query = listOfNotNull(cleanArtist, cleanTitle).joinToString(" ")))
                if (simplifiedArtist != cleanArtist || simplifiedTitle != cleanTitle) {
                    add(RemoteSearchStrategy("simplified_track+artist", trackName = simplifiedTitle, artistName = simplifiedArtist))
                }
                if (MultiLangRomanizer.isScriptThatNeedsRomanization(cleanTitle)) {
                    val romanTitle = romanizeForMatch(cleanTitle)
                    if (romanTitle != cleanTitle) {
                        add(RemoteSearchStrategy("romanized_track", trackName = romanTitle, artistName = cleanArtist))
                    }
                }
                if (smartTitle != cleanTitle && smartTitle.isNotBlank()) {
                    add(RemoteSearchStrategy("smart_track_only", trackName = smartTitle))
                }
            })
            if (shortTitle.isNotEmpty() && shortTitle != smartTitle) {
                add(listOf(RemoteSearchStrategy("short_track_only", trackName = shortTitle)))
            }
        }
    }

    private fun LrcLibResponse.toSearchResult(): LyricsSearchResult? {
        val rawLyrics = preferredLyricsContent() ?: return null
        val lyrics = LyricsUtils.parseLyrics(rawLyrics).copy(areFromRemote = true)
        return if (lyrics.isValid()) LyricsSearchResult(this, lyrics, rawLyrics) else null
    }

    private fun embeddedLyricsIssue(
        song: Song,
        inspected: EmbeddedLyricsInspector.Result.Unusable
    ) = EmbeddedLyricsIssue(
        songId = song.id,
        kind = inspected.kind,
        tagKey = inspected.tagKey,
        formatLabel = inspected.formatLabel,
        fileExtension = song.path.substringAfterLast('.', "")
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() && it.length <= 5 }
    )

    private fun hasLyrics(response: LrcLibResponse): Boolean =
        !response.plainLyrics.isNullOrBlank() || response.hasSyncedContent

    private fun hasSyncedLyrics(response: LrcLibResponse): Boolean =
        response.hasSyncedContent

    private fun rankRemoteLyricsMatches(
        song: Song,
        responses: List<LrcLibResponse>,
        mode: RemoteLyricsMatchMode
    ): List<RemoteLyricsMatch> {
        val songDurationSeconds = song.duration / 1000.0
        if (songDurationSeconds <= 0.0) return emptyList()

        val readings = readingsOf(song)
        return responses
            .mapNotNull { response ->
                val score = readings.mapNotNull { reading ->
                    remoteLyricsMatchScore(
                        song = reading,
                        response = response,
                        mode = mode,
                        songDurationSeconds = songDurationSeconds
                    )
                }.maxOrNull() ?: return@mapNotNull null
                RemoteLyricsMatch(response, score)
            }
            .sortedWith(
                compareByDescending<RemoteLyricsMatch> { it.score }
                    .thenByDescending { hasSyncedLyrics(it.response) }
                    .thenBy { abs(it.response.duration - songDurationSeconds) }
            )
    }

    private fun remoteLyricsMatchScore(
        song: Song,
        response: LrcLibResponse,
        mode: RemoteLyricsMatchMode,
        songDurationSeconds: Double
    ): Int? {
        if (!hasLyrics(response) || response.duration <= 0.0) return null
        if (!variantDescriptorsCompatible(song, response)) return null

        val hasSynced = hasSyncedLyrics(response)
        val durationTolerance = remoteDurationToleranceSeconds(songDurationSeconds, hasSynced, mode)
        val durationDiff = abs(response.duration - songDurationSeconds)
        if (durationDiff > durationTolerance) return null

        val titleScore = titleMatchScore(song.title, response.name, mode) ?: return null
        val artistScore = artistMatchScore(song.displayArtist, response.artistName)
        if (!isUnknownArtist(song.displayArtist) && artistScore == null) return null

        val durationScore = (durationTolerance - durationDiff).coerceAtLeast(0.0).toInt()
        val syncedScore = if (hasSynced) 10 else 0
        return titleScore + (artistScore ?: 0) + durationScore + syncedScore
    }

    private fun remoteDurationToleranceSeconds(
        songDurationSeconds: Double,
        hasSyncedLyrics: Boolean,
        mode: RemoteLyricsMatchMode
    ): Double {
        return when (mode) {
            RemoteLyricsMatchMode.AUTOMATIC -> {
                if (hasSyncedLyrics) {
                    (songDurationSeconds * 0.02).coerceIn(5.0, 8.0)
                } else {
                    (songDurationSeconds * 0.04).coerceIn(8.0, 15.0)
                }
            }
            RemoteLyricsMatchMode.CANDIDATE -> 15.0
        }
    }

    private fun titleMatchScore(songTitle: String, responseTitle: String, mode: RemoteLyricsMatchMode): Int? {
        val songRaw = rawBaseTitleForMatching(songTitle)
        val responseRaw = rawBaseTitleForMatching(responseTitle)
        val songBase = normalizeForMatch(songRaw)
        val responseBase = normalizeForMatch(responseRaw)
        if (songBase.isBlank() || responseBase.isBlank()) return null

        if (songBase == responseBase) return 70

        // Attempt Romanized match for non-Latin scripts. Script detection and romanization run on the
        // raw text: normalizeForMatch applies NFD, which splits Hangul syllables into jamo and strips
        // kana voicing marks, so the normalized form no longer romanizes correctly.
        val needsRomanization = MultiLangRomanizer.isScriptThatNeedsRomanization(songRaw) ||
            MultiLangRomanizer.isScriptThatNeedsRomanization(responseRaw)
        if (needsRomanization) {
            val songRoman = romanizedMatchKey(songRaw)
            val responseRoman = romanizedMatchKey(responseRaw)
            if (songRoman == responseRoman && songRoman.isNotBlank()) return 65
        }

        val songTokens = matchTokens(songBase)
        val responseTokens = matchTokens(responseBase)
        if (songTokens.isEmpty() || responseTokens.isEmpty()) return null

        if (songTokens.size == 1 || responseTokens.size == 1) {
            if (songTokens == responseTokens) return 60

            // Fuzzy match for single-token CJK titles, which carry no word separators.
            if (needsRomanization) {
                val s1 = songBase.replace(" ", "")
                val s2 = responseBase.replace(" ", "")
                if (s1.isNotBlank() && s2.isNotBlank() && (s1.contains(s2) || s2.contains(s1))) return 55
            }

            return null
        }

        if (containsWholePhrase(responseBase, songBase) || containsWholePhrase(songBase, responseBase)) {
            return if (mode == RemoteLyricsMatchMode.AUTOMATIC) 58 else 54
        }

        val overlap = songTokens.intersect(responseTokens).size
        val songCoverage = overlap.toDouble() / songTokens.size
        val responseCoverage = overlap.toDouble() / responseTokens.size
        val requiredSongCoverage = if (mode == RemoteLyricsMatchMode.AUTOMATIC) 0.85 else 0.75
        val requiredResponseCoverage = if (mode == RemoteLyricsMatchMode.AUTOMATIC) 0.70 else 0.55

        return if (songCoverage >= requiredSongCoverage && responseCoverage >= requiredResponseCoverage) {
            45
        } else {
            null
        }
    }

    private fun artistMatchScore(songArtist: String, responseArtist: String): Int? {
        if (isUnknownArtist(songArtist)) return 0

        val songBase = normalizeForMatch(songArtist)
        val responseBase = normalizeForMatch(responseArtist)
        if (songBase.isBlank() || responseBase.isBlank()) return null

        if (songBase == responseBase) return 30
        if (containsWholePhrase(responseBase, songBase) || containsWholePhrase(songBase, responseBase)) {
            return 22
        }

        // Attempt Romanized match (on raw text, see titleMatchScore)
        if (MultiLangRomanizer.isScriptThatNeedsRomanization(songArtist) ||
            MultiLangRomanizer.isScriptThatNeedsRomanization(responseArtist)
        ) {
            val songRoman = romanizedMatchKey(songArtist)
            val responseRoman = romanizedMatchKey(responseArtist)
            if (songRoman == responseRoman && songRoman.isNotBlank()) return 28
        }

        val songTokens = artistTokens(songBase)
        val responseTokens = artistTokens(responseBase)
        if (songTokens.isEmpty() || responseTokens.isEmpty()) return null

        val overlap = songTokens.intersect(responseTokens).size
        val smallerArtistCoverage = overlap.toDouble() / minOf(songTokens.size, responseTokens.size)
        return if (smallerArtistCoverage >= 0.5) 12 else null
    }

    private fun variantDescriptorsCompatible(song: Song, response: LrcLibResponse): Boolean {
        val songVariants = timingVariantTokens(song.title) + timingVariantTokensFromFileName(song)
        val responseVariants = timingVariantTokens(response.name)

        if (songVariants.isEmpty()) {
            return responseVariants.isEmpty()
        }

        return responseVariants == songVariants
    }

    private fun baseTitleForMatching(title: String): String =
        normalizeForMatch(rawBaseTitleForMatching(title))

    /** Strips track numbers and droppable qualifiers but keeps the original script and composition. */
    private fun rawBaseTitleForMatching(title: String): String {
        var base = title.replace(TRACK_NUMBER_REGEX, "")

        base = BRACKETED_QUALIFIER_REGEX.replace(base) { match ->
            val qualifier = match.groupValues.getOrNull(1).orEmpty()
            if (shouldDropTitleQualifier(qualifier)) " " else " $qualifier "
        }

        var parts = TITLE_SEPARATOR_REGEX.split(base)
        while (parts.size > 1 && shouldDropTitleQualifier(parts.last())) {
            parts = parts.dropLast(1)
        }

        return parts.joinToString(" ")
    }

    private fun romanizedMatchKey(rawValue: String): String =
        normalizeForMatch(romanizeForMatch(rawValue))

    private fun shouldDropTitleQualifier(value: String): Boolean {
        val normalized = withoutReleaseQualifiers(normalizeForMatch(value))
        if (normalized.isBlank()) return true
        return FEATURE_QUALIFIER_REGEX.containsMatchIn(value) ||
            timingVariantTokens(value).isNotEmpty() ||
            normalized in TITLE_DROP_QUALIFIERS
    }

    /** Whether [value] is nothing but a version, as "Remastered 2011" or "Live 1997", and no song title. */
    private fun onlyNamesVersion(value: String): Boolean {
        val normalized = withoutReleaseQualifiers(normalizeForMatch(value))
        if (normalized.isBlank() || normalized in TITLE_DROP_QUALIFIERS) return true
        val tokens = matchTokens(normalized)
        return tokens.any { it in TIMING_VARIANT_KEYWORDS } &&
            tokens.all { it in TIMING_VARIANT_KEYWORDS || it.all(Char::isDigit) }
    }

    private fun withoutReleaseQualifiers(normalizedValue: String): String =
        normalizedValue.replace(RELEASE_QUALIFIER_REGEX, " ").trim()

    private fun timingVariantTokens(value: String): Set<String> {
        val normalized = withoutReleaseQualifiers(normalizeForMatch(value))
        if (normalized.isBlank()) return emptySet()

        val tokens = normalized.split(' ').filter { it.isNotEmpty() }
        // "Acoustic Version" and "Acoustic" name the same recording. In "Taylor's Version" the word
        // names one by itself, also next to a "Live".
        val variants = tokens.filterIndexedTo(mutableSetOf<String>()) { index, token ->
            token in TIMING_VARIANT_KEYWORDS &&
                !(token == "version" && index > 0 && tokens[index - 1] in TIMING_VARIANT_KEYWORDS)
        }

        if (MASH_UP_REGEX.containsMatchIn(normalized)) {
            variants += "mashup"
        }
        if ("versus" in tokens || "vs" in tokens) {
            variants += "mashup"
        }

        return variants
    }

    private fun timingVariantTokensFromFileName(song: Song): Set<String> {
        val fileName = songFileName(song)
        if (fileName.isBlank()) return emptySet()

        val variants = BRACKETED_QUALIFIER_REGEX
            .findAll(fileName)
            .flatMap { match -> timingVariantTokens(match.groupValues.getOrNull(1).orEmpty()) }
            .toMutableSet()

        val titleBase = baseTitleForMatching(song.title)
        if (titleBase.isBlank()) return variants

        TITLE_SEPARATOR_REGEX.split(fileName).forEach { part ->
            val normalizedPart = normalizeForMatch(part)
            if (normalizedPart.startsWith("$titleBase ")) {
                variants += timingVariantTokens(normalizedPart.removePrefix(titleBase).trim())
            }
        }

        return variants
    }

    private fun songFileName(song: Song): String {
        if (song.path.isBlank()) return ""
        return runCatching { File(song.path).nameWithoutExtension }.getOrDefault("")
    }

    private fun artistTokens(normalizedArtist: String): Set<String> =
        matchTokens(normalizedArtist)
            .filterNot { it in ARTIST_CONNECTOR_TOKENS }
            .toSet()

    private fun matchTokens(normalizedValue: String): Set<String> =
        normalizedValue
            .split(' ')
            .filter { it.isNotBlank() }
            .toSet()

    private fun containsWholePhrase(haystack: String, needle: String): Boolean =
        needle.isNotBlank() && " $haystack ".contains(" $needle ")

    private fun normalizeForMatch(value: String): String =
        Normalizer.normalize(value.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(COMBINING_MARKS_REGEX, "")
            .replace("&", " and ")
            .replace(APOSTROPHES_REGEX, "")
            .replace(NON_WORD_REGEX, " ")
            .trim()

    private fun isUnknownArtist(value: String): Boolean =
        normalizeForMatch(value) in UNKNOWN_ARTISTS

    /** The lyrics files that belong to [song], best match first. */
    private fun lyricsFilesNextTo(song: Song): Sequence<File> {
        val songFile = File(song.path)
        val directory = songFile.parentFile?.takeIf(File::exists) ?: return emptySequence()
        val cleanArtist = song.displayArtist.replace(NON_ALPHANUMERIC_REGEX, "_")
        val cleanTitle = song.title.replace(NON_ALPHANUMERIC_REGEX, "_")
        // The file named like an album image is about the whole album, not one track of its CUE sheet.
        val ownNames = if (song.isCueTrack) cueTrackFileNames(song) else listOf(songFile.nameWithoutExtension)
        return (ownNames + "${cleanArtist}_$cleanTitle")
            .flatMap { name -> LyricsImportSecurity.supportedFileExtensions().map { "$name.$it" } }
            .asSequence()
            .map { File(directory, it) }
            .filter { it.exists() && it.canRead() }
    }

    /** What the file of a CUE track would be called if the album image were split. */
    private fun cueTrackFileNames(song: Song): List<String> {
        val title = song.title.replace(FILE_NAME_RESERVED_REGEX, "_")
        val artist = song.displayArtist.replace(FILE_NAME_RESERVED_REGEX, "_")
        val number = song.trackNumber.toString().padStart(2, '0')
        return listOf("$number - $title", "$number. $title", "$number $title", "$artist - $title", title)
    }

    private fun readLocalLyricsFile(song: Song): Lyrics? =
        lyricsFilesNextTo(song).firstNotNullOfOrNull(::readValidatedLocalLyrics)?.parsedLyrics

    private fun readValidatedLocalLyrics(file: File): ValidatedLyricsImport? =
        when (val validation = LyricsImportSecurity.validateLocalLyricsFile(file)) {
            is LyricsImportValidationResult.Valid -> validation.value
            is LyricsImportValidationResult.Invalid -> null
        }

    /**
     * Reads the song's embedded lyrics tag and classifies what is there. A failed read (missing
     * file, unreadable container) is [EmbeddedLyricsInspector.Result.Absent], never an accusation
     * against the user's tag.
     */
    private suspend fun inspectEmbeddedLyrics(song: Song): EmbeddedLyricsInspector.Result {
        // The tags of an album image are about the whole album, not one track of its CUE sheet.
        if (song.isCueTrack) return EmbeddedLyricsInspector.Result.Absent
        val isCloudSong = CloudOfflineRepository.isCloudSong(song)
        val fields = try {
            if (isCloudSong) {
                // A streamed song's own tags are only readable from a finished download.
                cloudSongLyrics.offlineCopy(song)?.let(offlineCopyFieldsReader)
            } else {
                lyricFieldsReader(song)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Error reading lyrics from file metadata")
            null
        }
        val inFile = EmbeddedLyricsInspector.inspect(fields)
        if (inFile != EmbeddedLyricsInspector.Result.Absent || isCloudSong) return inFile

        // The library scan reads some tags this reader misses, and its copy outlives a file that
        // can't be opened right now.
        val scanned = song.id.toLongOrNull()?.let { lyricsDao.getScannedTagLyrics(it) } ?: return inFile
        return EmbeddedLyricsInspector.inspect(mapOf("LYRICS" to arrayOf(scanned)))
            .takeIf { it is EmbeddedLyricsInspector.Result.Usable } ?: inFile
    }

    private fun logUnreadableEmbeddedLyrics(inspected: EmbeddedLyricsInspector.Result.Unusable) {
        Timber.tag(TAG).w(
            "Skipping unreadable embedded lyrics: key=%s kind=%s format=%s length=%d",
            inspected.tagKey,
            inspected.kind,
            inspected.formatLabel,
            inspected.contentLength
        )
    }

    /** The tag fields of the song's audio file, read in place: by path, else through its content URI. */
    private fun readEmbeddedLyricFields(song: Song): Map<String, Array<String>>? {
        AudioMetadataReader.readLyricsFields(File(song.path))?.let { return it }
        return readTagFieldsByUri(song)
    }

    private fun readTagFieldsByUri(song: Song): Map<String, Array<String>>? {
        if (song.contentUriString.isEmpty()) return null
        return context.contentResolver.openFileDescriptor(song.contentUriString.toUri(), "r")?.use { fd ->
            TagLib.getMetadata(fd.detachFd(), readPictures = false)?.propertyMap
        }
    }

    private fun parseSavedLyrics(saved: LyricsEntity): Lyrics? {
        // Backups of old builds can hold a JSON, XML or binary tag stored as if it were lyrics.
        if (EmbeddedLyricsInspector.isUnreadablePayload(saved.content)) return null
        return LyricsUtils.parseLyrics(saved.content.trim())
            .takeIf { it.isValid() }
            ?.copy(areFromRemote = saved.source == LyricsOrigin.REMOTE || saved.source == LyricsOrigin.PICKED)
    }

    private fun lyricsToRawContent(lyrics: Lyrics): String? {
        val syncedLyrics = lyrics.synced
        if (!syncedLyrics.isNullOrEmpty()) {
            return LyricsUtils.toEnhancedLrc(syncedLyrics, includeWordTimings = syncedLyrics.hasWordTimings())
        }

        return lyrics.plain
            ?.takeIf { it.isNotEmpty() }
            ?.joinToString("\n")
            ?.takeIf { it.isNotBlank() }
    }

    private fun List<SyncedLine>.hasWordTimings(): Boolean =
        any { !it.words.isNullOrEmpty() || !it.background?.words.isNullOrEmpty() }

    override suspend fun fetchFromRemote(song: Song, replaced: Lyrics?): Result<Pair<Lyrics, String>> =
        remoteRequest(R.string.failed_to_fetch_lyrics_from_remote) {
            val answers = RemoteAnswers()
            var found = searchForUser(song, answers)

            // The app picks the best match here, so lyrics the user reset stay out of it. They are
            // still offered in the list searchRemote returns.
            val memory = store.lookup(song.id)
            fun bestFound() = found.firstOrNull { !memory.rejects(it.rawLyrics) }
            var best = bestFound() ?: exactRemoteMatch(song)?.takeUnless { memory.rejects(it.rawLyrics) }
            if (best == null && found.isEmpty()) {
                found = searchByComposer(song, answers)?.second.orEmpty()
                best = bestFound()
            }
            if (best == null) throw NoLyricsFoundException(hasRejectedMatches = found.isNotEmpty())

            saveUserChoice(song.id, best.rawLyrics, LyricsOrigin.PICKED, replaced)
            best.lyrics to best.rawLyrics
        }

    private suspend fun exactRemoteMatch(song: Song): LyricsSearchResult? =
        readingsOf(song)
            .filterNot { isUnknownArtist(it.displayArtist) }
            .firstNotNullOfOrNull { reading ->
                val response = try {
                    withNetworkRetry(operationName = "lrclib_get_lyrics") {
                        lrcLibApiService.getLyrics(
                            trackName = reading.title,
                            artistName = reading.displayArtist,
                            albumName = reading.album,
                            duration = (reading.duration / 1000).toInt()
                        )
                    }
                } catch (e: HttpException) {
                    if (e.code() == HTTP_NOT_FOUND) null else throw e
                }
                rankRemoteLyricsMatches(song, listOfNotNull(response), RemoteLyricsMatchMode.AUTOMATIC)
                    .firstOrNull()?.response?.toSearchResult()
            }

    override suspend fun searchRemote(song: Song): Result<Pair<String, List<LyricsSearchResult>>> =
        remoteRequest(R.string.failed_to_search_for_lyrics) {
            val answers = RemoteAnswers()
            val query = combinedQueryFor(readingsToRequest(song).first())
            searchForUser(song, answers).takeIf { it.isNotEmpty() }?.let { query to it }
                ?: searchByComposer(song, answers)
                ?: throw NoLyricsFoundException(query)
        }

    /** The results for [song] under the artist it names, if any. */
    private suspend fun searchForUser(song: Song, known: RemoteAnswers): List<LyricsSearchResult> {
        val strategies = readingsToRequest(song)
            .flatMap { userSearchStrategies(it, artistIsKnown = !isUnknownArtist(song.artist)) }
        return searchForUser(strategies, known) { responses ->
            rankRemoteLyricsMatches(song, responses, RemoteLyricsMatchMode.CANDIDATE)
                .mapNotNull { it.response.toSearchResult() }
        }
    }

    /** The query and results of the first composer of [song] with any; null when none has. */
    private suspend fun searchByComposer(song: Song, known: RemoteAnswers): Pair<String, List<LyricsSearchResult>>? {
        for (named in composerReadingsOf(song)) {
            awaitRateLimit()
            val found = searchForUser(named, known)
            if (found.isNotEmpty()) return combinedQueryFor(named) to found
        }
        return null
    }

    private fun combinedQueryFor(reading: Song): String =
        listOfNotNull(reading.title.trim(), reading.displayArtist.trim().takeUnless(::isUnknownArtist))
            .joinToString(" ")

    /** Without [artistIsKnown], which half of the title names the artist of [reading] is a guess. */
    private fun userSearchStrategies(reading: Song, artistIsKnown: Boolean): List<RemoteSearchStrategy> {
        val cleanTitle = reading.title.trim()
        val cleanArtist = reading.displayArtist.trim().takeUnless(::isUnknownArtist)
        val smartTitle = cleanTitleSmart(cleanTitle, hasArtist = cleanArtist != null)
        return buildList {
            if (cleanArtist != null) {
                add(
                    RemoteSearchStrategy(
                        name = "query+artist",
                        query = combinedQueryFor(reading),
                        artistName = cleanArtist.takeIf { artistIsKnown }
                    )
                )
                add(RemoteSearchStrategy("track+artist", trackName = cleanTitle, artistName = cleanArtist))
            }
            if (smartTitle != cleanTitle && smartTitle.isNotBlank()) {
                add(RemoteSearchStrategy("smart_track_only", trackName = smartTitle))
            }
            add(RemoteSearchStrategy("track_only", trackName = cleanTitle))
            add(RemoteSearchStrategy("query_title_only", query = cleanTitle))
        }
    }

    override suspend fun searchRemoteByQuery(title: String, artist: String?): Result<Pair<String, List<LyricsSearchResult>>> =
        remoteRequest(R.string.failed_to_search_for_lyrics) {
            val cleanTitle = title.trim()
            val cleanArtist = artist?.trim()?.takeIf { it.isNotBlank() }
            val query = listOfNotNull(cleanTitle.takeIf { it.isNotBlank() }, cleanArtist).joinToString(" ")

            val strategies = buildList {
                add(RemoteSearchStrategy("manual_query", query = query))
                if (cleanArtist != null) {
                    add(RemoteSearchStrategy("manual_track+artist", trackName = cleanTitle, artistName = cleanArtist))
                }
            }

            query to searchForUser(strategies, RemoteAnswers()) { responses ->
                responses.mapNotNull { it.toSearchResult() }
                    .sortedByDescending { it.record.hasSyncedContent }
            }.ifEmpty { throw NoLyricsFoundException(query) }
        }

    /** The results of the first answer with any. Throws when LRCLIB failed to answer. */
    private suspend fun searchForUser(
        strategies: List<RemoteSearchStrategy>,
        known: RemoteAnswers,
        results: (List<LrcLibResponse>) -> List<LyricsSearchResult>
    ): List<LyricsSearchResult> {
        val search = withTimeoutOrNull(ONLINE_LOOKUP_TIMEOUT_MS) {
            searchLrcLib(strategies, known) { responses -> results(responses).takeIf { it.isNotEmpty() } }
        } ?: throw SocketTimeoutException("LRCLIB search took too long")
        search.failure?.let { throw it }
        return search.match.orEmpty()
    }

    /** Runs a request the user is waiting for; a failure carries a message that can be shown. */
    private suspend fun <T> remoteRequest(
        @StringRes fallbackMessage: Int,
        request: suspend () -> T
    ): Result<T> = withContext(Dispatchers.IO) {
        if (!isExternalLyricsEnabled()) {
            return@withContext Result.failure(LyricsException(context.getString(R.string.lyrics_remote_disabled)))
        }
        if (!hasNetwork()) {
            return@withContext Result.failure(LyricsException(context.getString(R.string.lyrics_network_error)))
        }
        try {
            Result.success(request())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            val shown = when (e) {
                is NoLyricsFoundException, is LyricsException -> e
                is SocketTimeoutException -> LyricsException(context.getString(R.string.lyrics_fetch_timeout), e)
                is IOException -> LyricsException(context.getString(R.string.lyrics_network_error), e)
                is HttpException -> LyricsException(context.getString(R.string.lyrics_server_error, e.code()), e)
                else -> LyricsException(context.getString(fallbackMessage), e)
            }
            if (e !is NoLyricsFoundException) Timber.tag(TAG).w(e, "LRCLIB request failed")
            Result.failure(shown)
        }
    }

    override suspend fun updateLyrics(songId: String, lyricsContent: String, replaced: Lyrics?) =
        saveUserChoice(songId, lyricsContent, LyricsOrigin.MANUAL, replaced)

    override suspend fun savePickedLyrics(songId: String, lyricsContent: String, replaced: Lyrics?) =
        saveUserChoice(songId, lyricsContent, LyricsOrigin.PICKED, replaced)

    private suspend fun saveUserChoice(songId: String, content: String, origin: String, replaced: Lyrics?): Unit =
        withContext(Dispatchers.IO) {
            val lyrics = LyricsUtils.parseLyrics(content)
            if (!lyrics.isValid()) {
                Timber.tag(TAG).w("Attempted to save empty lyrics for songId: $songId")
                return@withContext
            }
            // A sync offset corrects one timing: fixing a typo keeps it, other times start without.
            if (!lyrics.isTimedLike(replaced) && userPreferencesRepository.getLyricsSyncOffset(songId) != 0) {
                userPreferencesRepository.setLyricsSyncOffset(songId, 0)
            }
            store.saveUserChoice(songId, content, !lyrics.synced.isNullOrEmpty(), origin)
        }

    override suspend fun resetLyrics(songId: String): Unit = withContext(Dispatchers.IO) {
        store.reset(songId)
        userPreferencesRepository.setLyricsSyncOffset(songId, 0)
    }

    override suspend fun resetAllLyrics(): Unit = withContext(Dispatchers.IO) {
        store.clear()
        userPreferencesRepository.clearLyricsSyncOffsets()
    }

    override suspend fun scanAndAssignLocalLrcFiles(
        songs: List<Song>,
        onProgress: suspend (current: Int, total: Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val updatedCount = AtomicInteger(0)
        val processedCount = AtomicInteger(0)
        val total = songs.size

        val sourcePreference = userPreferencesRepository.lyricsSourcePreferenceFlow.first()
        val savedInfo = songs
            .mapNotNull { it.id.toLongOrNull() }
            .chunked(MAX_SQL_VARIABLES)
            .flatMap { chunk -> lyricsDao.getSavedLyricsInfo(chunk) }
            .associateBy { it.songId }

        // A song has one saved copy, so a file is only saved where it outranks what is there.
        val songsToScan = songs.filter { song ->
            val songId = song.id.toLongOrNull() ?: return@filter false
            val saved = savedInfo[songId]
            when {
                saved != null && LyricsOrigin.isUserChoice(saved.source) -> false
                sourcePreference == LyricsSourcePreference.LOCAL_FIRST -> true
                !song.lyrics.isNullOrBlank() -> false
                else -> sourcePreference != LyricsSourcePreference.API_FIRST || saved?.source != LyricsOrigin.REMOTE
            }
        }
        processedCount.addAndGet(total - songsToScan.size)
        onProgress(processedCount.get(), total)

        val semaphore = Semaphore(8)
        coroutineScope {
            songsToScan.map { song ->
                async {
                    semaphore.withPermit {
                        try {
                            val songId = song.id.toLong()
                            if (assignLocalLyricsFile(song, songId, savedInfo[songId]?.fileModifiedAt)) {
                                updatedCount.incrementAndGet()
                            }
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            Timber.tag(TAG).w("Error scanning lyrics for ${song.title}: ${e.message}")
                        }

                        val current = processedCount.incrementAndGet()
                        if (current % 20 == 0 || current == total) {
                            onProgress(current, total)
                        }
                    }
                }
            }.awaitAll()
        }

        updatedCount.get()
    }

    /** Saves the lyrics file next to [song], unless the copy read at [savedModifiedAt] is still current. */
    private suspend fun assignLocalLyricsFile(song: Song, songId: Long, savedModifiedAt: Long?): Boolean {
        for (file in lyricsFilesNextTo(song)) {
            val modifiedAt = file.lastModified()
            if (modifiedAt == savedModifiedAt) return false
            val validated = readValidatedLocalLyrics(file) ?: continue
            val kept = lyricsDao.insertAutomatic(
                LyricsEntity(
                    songId = songId,
                    content = validated.sanitizedContent,
                    isSynced = !validated.parsedLyrics.synced.isNullOrEmpty(),
                    source = LyricsOrigin.LOCAL_FILE,
                    fileModifiedAt = modifiedAt
                )
            )
            return kept?.source == LyricsOrigin.LOCAL_FILE
        }
        return false
    }

    /**
     * The title without leading track numbers ("01 ", "01. ", "01 - ") and bracketed parts. If the
     * song [hasArtist], also only up to its first hyphen or bracket: matches of the shorter title can
     * be told apart by the artist.
     */
    private fun cleanTitleSmart(title: String, hasArtist: Boolean): String {
        val unnumbered = title.replace(LEADING_NUMBER_REGEX, "")
        return if (hasArtist) {
            unnumbered.split(TITLE_CUT_REGEX).first().trim()
        } else {
            unnumbered.replace(BRACKETED_QUALIFIER_REGEX, "").trim()
        }
    }

    private fun romanizeForMatch(text: String): String {
        return when {
            MultiLangRomanizer.isJapanese(text) ->
                // Matching a title is no reason to download the dictionary; only showing readings is.
                MultiLangRomanizer.romanizeJapanese(text, mayDownload = false) ?: text
            MultiLangRomanizer.isChinese(text) -> MultiLangRomanizer.romanizeChinese(text) ?: text
            MultiLangRomanizer.isKorean(text) -> MultiLangRomanizer.romanizeKorean(text)
            else -> text
        }
    }
}

data class LyricsSearchResult(val record: LrcLibResponse, val lyrics: Lyrics, val rawLyrics: String)

data class NoLyricsFoundException(
    val query: String? = null,
    /** There are matches, but only ones the user reset before. A search for a list still shows them. */
    val hasRejectedMatches: Boolean = false
) : Exception()

class LyricsException(message: String, cause: Throwable? = null) : Exception(message, cause)
