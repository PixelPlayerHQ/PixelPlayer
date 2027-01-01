package com.pixel.player.presentation.viewmodel

import com.pixel.player.data.DailyMixManager
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.model.SongIdMoveBatch
import com.pixel.player.data.model.newIdOf
import com.pixel.player.data.playlist.nlp.MixReason
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.worker.SongIdMoves
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.PersistentList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages Daily Mix and Your Mix state.
 * Extracted from PlayerViewModel to improve modularity.
 *
 * Responsibilities:
 * - Generate and update daily/your mixes
 * - Persist and restore mix state
 * - Check if mix needs updating based on day change
 */
@Singleton
class DailyMixStateHolder @Inject constructor(
    private val dailyMixManager: DailyMixManager,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val mixPreferences: MixPreferences,
    private val songIdMoves: SongIdMoves
) {
    private var scope: CoroutineScope? = null
    private var loadJob: Job? = null
    private var updateJob: Job? = null
    private var checkJob: Job? = null
    private var observerJob: Job? = null

    /** Set by every [checkAndUpdateIfNeeded] call; the running check repeats until it is clear. */
    @Volatile
    private var checkRequested = false

    /**
     * When [setDailyMixSongs] last replaced the Daily Mix, set at once; the saved copy is written
     * a moment later and covers restarts. A generation that day keeps the replacement.
     */
    @Volatile
    private var dailyMixReplacedAtMillis = 0L

    /**
     * Guards [dailyMixReplacements] and [dailyMixReasons] together with the shown Daily Mix, so a
     * generated mix is only shown if no replacement arrived while it was being made.
     */
    private val dailyMixLock = Any()

    /** Counts [setDailyMixSongs] calls; guarded by [dailyMixLock]. */
    private var dailyMixReplacements = 0

    /** Orders the saved Daily Mix ids the same way the shown ones changed. */
    private val dailyMixSaveMutex = Mutex()
    private val owners = OwnerStack<CoroutineScope> { it }

    private val _dailyMixSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val dailyMixSongs: StateFlow<ImmutableList<Song>> = _dailyMixSongs.asStateFlow()

    /**
     * Why each song of a Daily Mix made with Smart Mix is in it, by song id. Empty for a Daily Mix
     * ranked by listening habits. Set before the songs it belongs to are shown.
     */
    @Volatile
    var dailyMixReasons: Map<String, List<MixReason>> = emptyMap()
        private set

    private val _isDailyMixLoading = MutableStateFlow(true)

    /**
     * True until the saved mix and the day's first check are done, and while the user regenerates
     * the mix. Once false, an empty Daily Mix means there is nothing to put in it.
     */
    val isDailyMixLoading: StateFlow<Boolean> = _isDailyMixLoading.asStateFlow()

    private val _yourMixSongs = MutableStateFlow<ImmutableList<Song>>(persistentListOf())
    val yourMixSongs: StateFlow<ImmutableList<Song>> = _yourMixSongs.asStateFlow()

    /**
     * Initialize with coroutine scope from ViewModel.
     */
    fun initialize(coroutineScope: CoroutineScope) {
        owners.push(coroutineScope)
        scope = coroutineScope
        observeIn(coroutineScope)
    }

    private fun observeIn(owner: CoroutineScope?) {
        observerJob?.cancel()
        observerJob = owner?.launch {
            launch { songIdMoves.applied.collect(::moveShownSongs) }
            observeExclusions()
        }
    }

    /** Keeps the shown songs the same when a sync finds that they have new ids; the saved ones follow by themselves. */
    private suspend fun moveShownSongs(batches: List<SongIdMoveBatch>) {
        fun List<Song>.moved() = map { it.copy(id = batches.newIdOf(it.id, it.title, it.duration)) }.toImmutableList()
        synchronized(dailyMixLock) {
            val shown = _dailyMixSongs.value
            val moved = shown.moved()
            val newIds = shown.indices.associate { shown[it].id to moved[it].id }
            dailyMixReasons = dailyMixReasons.mapKeys { newIds[it.key] ?: it.key }
            _dailyMixSongs.value = moved
        }
        _yourMixSongs.update { it.moved() }
        refreshTodaysMixes()
    }

    /** Excluding a song or album removes it from the mixes already shown, at once. */
    private suspend fun observeExclusions() {
        mixPreferences.mixExclusionsFlow.collect { exclusions ->
            val (dailyIds, replacements) = synchronized(dailyMixLock) {
                val filtered = exclusions.filter(_dailyMixSongs.value)
                val changed = filtered.size != _dailyMixSongs.value.size
                if (changed) _dailyMixSongs.value = filtered.toImmutableList()
                // Only persist when something was removed: the first emission must
                // not overwrite saved ids with the still-empty shown mix.
                (if (changed) filtered.map { it.id } else null) to dailyMixReplacements
            }
            val yourFiltered = exclusions.filter(_yourMixSongs.value)
            val yourChanged = yourFiltered.size != _yourMixSongs.value.size
            if (yourChanged) _yourMixSongs.value = yourFiltered.toImmutableList()
            if (dailyIds != null) {
                dailyMixSaveMutex.withLock {
                    // A newer replacement saves its own songs; this pass filters it next.
                    if (replacements == synchronized(dailyMixLock) { dailyMixReplacements }) {
                        userPreferencesRepository.saveDailyMixSongIds(dailyIds)
                    }
                }
            }
            if (yourChanged) {
                userPreferencesRepository.saveYourMixSongIds(yourFiltered.map { it.id })
            }
        }
    }

    /** [songs] minus the excluded songs and albums, for mix playback paths. */
    suspend fun eligibleMixSongs(songs: List<Song>): List<Song> =
        mixPreferences.mixExclusions().filter(songs)

    /**
     * Remove a song from the daily mix using structural sharing.
     */
    fun removeFromDailyMix(songId: String) {
        _dailyMixSongs.update { currentList ->
            val index = currentList.indexOfFirst { it.id == songId }
            if (index == -1) {
                currentList
            } else {
                val persistent = currentList as? PersistentList<Song> ?: currentList.toPersistentList()
                persistent.removingAt(index)
            }
        }
    }

    /**
     * Replaces today's Daily Mix (e.g. with a Smart Mix preview) and persists it. [reasons] says
     * why each song was picked, by song id; empty for a mix ranked by listening habits.
     */
    fun setDailyMixSongs(songs: List<Song>, reasons: Map<String, List<MixReason>> = emptyMap()) {
        updateJob?.cancel()
        val replacedAt = System.currentTimeMillis()
        val replacement = synchronized(dailyMixLock) {
            dailyMixReplacedAtMillis = replacedAt
            dailyMixReasons = reasons
            _dailyMixSongs.value = songs.toImmutableList()
            ++dailyMixReplacements
        }
        _isDailyMixLoading.value = false
        updateJob = scope?.launch {
            dailyMixSaveMutex.withLock {
                // A newer replacement saves its own songs.
                if (replacement != synchronized(dailyMixLock) { dailyMixReplacements }) return@withLock
                mixPreferences.saveDailyMixReasons(reasons)
                userPreferencesRepository.saveDailyMixSongIds(songs.map { it.id })
                userPreferencesRepository.saveDailyMixReplacedAt(replacedAt)
            }
        }
    }

    /**
     * Makes and saves both mixes. The day's own mixes ([regenerate] false) keep a Daily Mix the
     * user replaced today; when the user asks for new ones, they replace the ones shown.
     */
    private suspend fun generateMixes(regenerate: Boolean) {
        val replacementsBefore = synchronized(dailyMixLock) { dailyMixReplacements }
        val replacedDailyIds = if (regenerate) _dailyMixSongs.value.idSet() else null
        val replacedYourIds = if (regenerate) _yourMixSongs.value.idSet() else null
        val allSongs = mixPreferences.mixExclusions().filter(musicRepository.getAllSongsOnce())
        if (allSongs.isNotEmpty()) {
            val favoriteIds = musicRepository.getFavoriteSongIdsOnce()

            val mix = dailyMixManager.generateDailyMix(allSongs, favoriteIds, replacedIds = replacedDailyIds)
            if (regenerate || !isKeepingReplacedDailyMix()) {
                dailyMixSaveMutex.withLock {
                    val shown = synchronized(dailyMixLock) {
                        // A Daily Mix the user applied while this one was made wins, even if
                        // the checks above still saw the one before it.
                        (dailyMixReplacements == replacementsBefore).also { unchanged ->
                            if (unchanged) {
                                dailyMixReasons = emptyMap()
                                _dailyMixSongs.value = mix.toImmutableList()
                            }
                        }
                    }
                    if (shown) {
                        mixPreferences.saveDailyMixReasons(emptyMap())
                        userPreferencesRepository.saveDailyMixSongIds(mix.map { it.id })
                    }
                }
            }

            val yourMix = dailyMixManager.generateYourMix(allSongs, favoriteIds, replacedIds = replacedYourIds)
            _yourMixSongs.value = yourMix.toImmutableList()
            userPreferencesRepository.saveYourMixSongIds(yourMix.map { it.id })
        } else {
            // Nothing eligible remains: clear both shown and saved mixes, unless a
            // replacement arrived while generating (it wins and is filtered live).
            dailyMixSaveMutex.withLock {
                val cleared = synchronized(dailyMixLock) {
                    (dailyMixReplacements == replacementsBefore).also { unchanged ->
                        if (unchanged) {
                            dailyMixReasons = emptyMap()
                            _dailyMixSongs.value = persistentListOf()
                        }
                    }
                }
                if (cleared) {
                    mixPreferences.saveDailyMixReasons(emptyMap())
                    userPreferencesRepository.saveDailyMixSongIds(emptyList())
                }
            }
            _yourMixSongs.value = persistentListOf()
            userPreferencesRepository.saveYourMixSongIds(emptyList())
        }
    }

    private fun List<Song>.idSet(): Set<String> = mapTo(HashSet(size)) { it.id }

    /**
     * Load persisted daily mix from storage using direct DB queries by IDs
     * instead of combining with the full allSongs flow.
     * Songs in folders excluded since the mix was saved are left out.
     */
    fun loadPersistedDailyMix() {
        loadJob = scope?.launch {
            val dailyMixIds = userPreferencesRepository.dailyMixSongIdsFlow.first()
            if (dailyMixIds.isNotEmpty() && _dailyMixSongs.value.isEmpty()) {
                val songs = withContext(Dispatchers.IO) { librarySongs(dailyMixIds) }
                if (songs.isNotEmpty()) {
                    val songMap = songs.associateBy { it.id }
                    val orderedSongs = mixPreferences.mixExclusions()
                        .filter(dailyMixIds.mapNotNull { songMap[it] })
                    val reasons = mixPreferences.dailyMixReasons()
                    synchronized(dailyMixLock) {
                        // A mix made or applied during the reads is newer than the saved one.
                        if (_dailyMixSongs.value.isEmpty()) {
                            dailyMixReasons = reasons
                            _dailyMixSongs.value = orderedSongs.toImmutableList()
                        }
                    }
                }
            }
        }

        scope?.launch {
            val yourMixIds = userPreferencesRepository.yourMixSongIdsFlow.first()
            if (yourMixIds.isNotEmpty() && _yourMixSongs.value.isEmpty()) {
                val songs = withContext(Dispatchers.IO) { librarySongs(yourMixIds) }
                if (songs.isNotEmpty()) {
                    val songMap = songs.associateBy { it.id }
                    val orderedSongs = mixPreferences.mixExclusions()
                        .filter(yourMixIds.mapNotNull { songMap[it] })
                    _yourMixSongs.value = orderedSongs.toImmutableList()
                }
            }
        }
    }

    /**
     * Replaces both mixes with different ones, whatever the day.
     */
    fun forceUpdate() {
        val owner = scope ?: return
        updateJob?.cancel()
        checkJob?.cancel()
        _isDailyMixLoading.value = true
        updateJob = owner.launch(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            generateMixes(regenerate = true)
            userPreferencesRepository.saveLastDailyMixUpdateTimestamp(startedAt)
            _isDailyMixLoading.value = false
        }
    }

    /**
     * Generates the mixes again on a new day, or when none of today's Daily Mix is in the
     * library (e.g. the library was still empty at the day's first check). Generating ranks the
     * whole library, so finished syncs and cold starts call this rather than [forceUpdate].
     */
    fun checkAndUpdateIfNeeded() {
        checkRequested = true
        // A check already running goes again once it finishes (e.g. to see the songs of a sync
        // that ended meanwhile), rather than a second check reading the whole library while the
        // first one's copy is still in memory.
        if (checkJob?.isActive == true) return
        checkJob = scope?.launch {
            while (checkRequested) {
                checkRequested = false
                // The saved mix is shown before a check decides that there is none.
                loadJob?.join()
                // A regeneration from Regenerate Daily Mix finishes first, so two never read
                // the library at once.
                updateJob?.join()
                updateIfDue()
                _isDailyMixLoading.value = false
            }
        }
    }

    private suspend fun updateIfDue() {
        val lastUpdate = userPreferencesRepository.lastDailyMixUpdateFlow.first()
        val now = System.currentTimeMillis()
        if (!isDifferentDay(lastUpdate, now) && hasDailyMixInLibrary()) {
            refreshTodaysMixes()
            return
        }
        withContext(Dispatchers.IO) { generateMixes(regenerate = false) }
        userPreferencesRepository.saveLastDailyMixUpdateTimestamp(now)
    }

    /**
     * Whether the user replaced the Daily Mix today and some of it is still in the library. A
     * replacement whose songs a sync removed is generated over like any other mix.
     */
    private suspend fun isKeepingReplacedDailyMix(): Boolean {
        val replacedAt = maxOf(dailyMixReplacedAtMillis, userPreferencesRepository.dailyMixReplacedAtFlow.first())
        if (isDifferentDay(replacedAt, System.currentTimeMillis())) return false
        // The shown mix is the replacement as soon as it is applied, while its saved ids may still
        // be on their way; after a restart nothing may be shown yet, so the saved ids decide.
        val replacementIds = _dailyMixSongs.value.map { it.id }
            .ifEmpty { userPreferencesRepository.dailyMixSongIdsFlow.first() }
        return replacementIds.isNotEmpty() && librarySongs(replacementIds).isNotEmpty()
    }

    /** Without songs of YouTube Music that left the library, which the history still knows. */
    private suspend fun librarySongs(songIds: Collection<String>): List<Song> =
        musicRepository.getSongsByIdsOnce(songIds).filter { it.isInLibrary }

    private suspend fun hasDailyMixInLibrary(): Boolean {
        val dailyMixIds = userPreferencesRepository.dailyMixSongIdsFlow.first()
        return dailyMixIds.isNotEmpty() && librarySongs(dailyMixIds).isNotEmpty()
    }

    /** Keeps today's picks and their order, minus songs now removed or in an excluded folder, with current details. */
    private suspend fun refreshTodaysMixes() {
        val shownIds = (_dailyMixSongs.value + _yourMixSongs.value).map { it.id }.distinct()
        if (shownIds.isEmpty()) return
        val inLibrary = mixPreferences.mixExclusions()
            .filter(librarySongs(shownIds))
            .associateBy { it.id }
        val checkedIds = shownIds.toSet()
        // A song that joined a mix after the read (e.g. the saved mix finished loading) stays.
        fun List<Song>.refreshed() = mapNotNull { song ->
            if (song.id in checkedIds) inLibrary[song.id] else song
        }.toImmutableList()
        _dailyMixSongs.update { it.refreshed() }
        _yourMixSongs.update { it.refreshed() }
    }

    /**
     * A stale PlayerViewModel clearing leaves the newer binding alone; the current one clearing
     * hands the holder back to the previous live PlayerViewModel instead of leaving it
     * scope-less, which would stop Daily Mix updates until process restart.
     */
    fun onCleared(owner: CoroutineScope) {
        owners.remove(owner) { next ->
            if (next == null) {
                updateJob?.cancel()
                checkJob?.cancel()
            }
            scope = next
            // The observers ran in the cleared owner's scope; carry them over to the next one.
            observeIn(next)
        }
    }
}

/** Whether the two instants fall on different calendar days in [zoneId]. */
internal fun isDifferentDay(
    firstMillis: Long,
    secondMillis: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): Boolean =
    Instant.ofEpochMilli(firstMillis).atZone(zoneId).toLocalDate() !=
        Instant.ofEpochMilli(secondMillis).atZone(zoneId).toLocalDate()
