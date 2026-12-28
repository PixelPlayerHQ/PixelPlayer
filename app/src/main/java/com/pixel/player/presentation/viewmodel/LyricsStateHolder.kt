package com.pixel.player.presentation.viewmodel

import android.content.Context
import com.pixel.player.R
import com.pixel.player.data.media.SongMetadataEditor
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.EmbeddedLyricsFallbackPolicy
import com.pixel.player.data.model.EmbeddedLyricsIssue
import com.pixel.player.data.model.Lyrics
import com.pixel.player.data.model.LyricsResolution
import com.pixel.player.data.model.LyricsSourcePreference
import com.pixel.player.data.model.OfflineLyrics
import com.pixel.player.data.model.Song
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.repository.LyricsSearchResult
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.repository.NoLyricsFoundException
import com.pixel.player.ui.glancewidget.LyricsWidgetUpdater
import com.pixel.player.utils.EmbeddedLyricsIssueKind
import com.pixel.player.utils.ValidatedLyricsImport
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.collections.immutable.toImmutableList

/**
 * Callback interface for lyrics loading results.
 * Used to update StablePlayerState in PlayerViewModel.
 */
interface LyricsLoadCallback {
    fun onLoadingStarted(songId: String)
    fun onLyricsLoaded(songId: String, lyrics: Lyrics?)
}

/**
 * Manages lyrics loading, search state, and sync offset.
 * Extracted from PlayerViewModel to improve modularity.
 */
@Singleton
class LyricsStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val songMetadataEditor: SongMetadataEditor,
    @ApplicationContext private val context: Context
) {
    private var scope: CoroutineScope? = null
    private var loadingJob: Job? = null
    /** The scope [loadingJob] runs in. */
    private var loadingScope: CoroutineScope? = null
    /** The automatic load [loadingJob] is running, so a handover can restart it. */
    private var pendingLoad: Pair<Song, LyricsSourcePreference>? = null
    private var loadCallback: LyricsLoadCallback? = null
    private val owners = OwnerStack<Pair<CoroutineScope, LyricsLoadCallback>> { it.first }

    private var playerState: StateFlow<StablePlayerState>? = null
    private val currentSongId: String?
        get() = playerState?.value?.currentSong?.id
    private val _currentSongSyncOffset = MutableStateFlow(0)
    val currentSongSyncOffset: StateFlow<Int> = _currentSongSyncOffset.asStateFlow()

    private val _searchUiState = MutableStateFlow<LyricsSearchUiState>(LyricsSearchUiState.Idle)
    val searchUiState: StateFlow<LyricsSearchUiState> = _searchUiState.asStateFlow()

    private val _songUpdates = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Song, Lyrics?>>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val songUpdates = _songUpdates.asSharedFlow()

    // Set when a song's embedded lyrics exist but are unusable and the user has not yet decided
    // whether to look online. Nothing has gone online for that song while this is non-null.
    private val _embeddedLyricsIssue = MutableStateFlow<EmbeddedLyricsIssue?>(null)
    val embeddedLyricsIssue: StateFlow<EmbeddedLyricsIssue?> = _embeddedLyricsIssue.asStateFlow()

    // A dismissed prompt is not an answer, but asking again on every track would be nagging.
    // For the rest of the session an undecided user is treated as "don't go online".
    private var embeddedPromptDismissed = false
    /** The latest automatic load, kept so an answer to the prompt can reload that song. */
    private var lastLoadRequest: Pair<Song, LyricsSourcePreference>? = null

    private val _messageEvents = kotlinx.coroutines.flow.MutableSharedFlow<String>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val messageEvents = _messageEvents.asSharedFlow()

    /**
     * Initialize with coroutine scope and callback from ViewModel.
     */
    fun initialize(
        coroutineScope: CoroutineScope,
        callback: LyricsLoadCallback,
        stablePlayerState: StateFlow<com.pixel.player.presentation.viewmodel.StablePlayerState>
    ) {
        owners.push(coroutineScope to callback)
        scope = coroutineScope
        loadCallback = callback
        playerState = stablePlayerState

        coroutineScope.launch {
            stablePlayerState
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .collect { songId ->
                    if (songId != null) {
                        updateSyncOffsetForSong(songId)
                    }
                }
        }
    }

    /**
     * Load lyrics for a song.
     * @param song The song to load lyrics for
     * @param sourcePreference The preferred source for lyrics
     */
    fun loadLyricsForSong(song: Song, sourcePreference: LyricsSourcePreference) {
        loadingJob?.cancel()
        val targetSongId = song.id
        if (_embeddedLyricsIssue.value?.songId != targetSongId) {
            _embeddedLyricsIssue.value = null
        }
        // A live station changes songs on its own; there is nothing to look lyrics up for.
        if (RadioStationMedia.isStation(targetSongId)) {
            pendingLoad = null
            loadCallback?.onLyricsLoaded(targetSongId, null)
            return
        }
        val request = song to sourcePreference
        pendingLoad = request
        lastLoadRequest = request
        loadingScope = scope

        loadingJob = scope?.launch {
            loadCallback?.onLoadingStarted(targetSongId)

            val resolution = try {
                withContext(Dispatchers.IO) {
                    musicRepository.resolveLyrics(
                        song = song,
                        sourcePreference = sourcePreference,
                        embeddedFallback = effectiveEmbeddedFallbackPolicy()
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                LyricsResolution.NotFound
            }

            if (pendingLoad === request) pendingLoad = null
            val fetchedLyrics = when (resolution) {
                is LyricsResolution.Found -> resolution.lyrics
                LyricsResolution.NotFound -> null
                is LyricsResolution.EmbeddedUnusable -> {
                    _embeddedLyricsIssue.value = resolution.issue
                    null
                }
            }
            loadCallback?.onLyricsLoaded(targetSongId, fetchedLyrics)
        }
    }

    private suspend fun effectiveEmbeddedFallbackPolicy(): EmbeddedLyricsFallbackPolicy {
        val stored = userPreferencesRepository.getEmbeddedLyricsFallbackPolicy()
        return if (stored == EmbeddedLyricsFallbackPolicy.ASK && embeddedPromptDismissed) {
            EmbeddedLyricsFallbackPolicy.KEEP_EMBEDDED
        } else {
            stored
        }
    }

    /**
     * Records the user's answer to the unusable-embedded-lyrics prompt and, if the song they were
     * asked about is still the latest one loaded, loads it again under that answer.
     */
    fun answerEmbeddedLyricsIssue(choice: EmbeddedLyricsFallbackPolicy) {
        require(choice != EmbeddedLyricsFallbackPolicy.ASK) { "ASK is not an answer" }
        val issue = _embeddedLyricsIssue.value ?: return
        if (choice == EmbeddedLyricsFallbackPolicy.GO_ONLINE && lastLoadRequest?.first?.id == issue.songId) {
            // The choice is saved first; until then the song must not look like one without lyrics.
            loadCallback?.onLoadingStarted(issue.songId)
        }
        _embeddedLyricsIssue.value = null
        embeddedPromptDismissed = false

        scope?.launch {
            userPreferencesRepository.setEmbeddedLyricsFallbackPolicy(choice)
            if (choice == EmbeddedLyricsFallbackPolicy.GO_ONLINE) {
                lastLoadRequest
                    ?.takeIf { (song, _) -> song.id == issue.songId }
                    ?.let { (song, preference) -> loadLyricsForSong(song, preference) }
            }
        }
    }

    /** The prompt was closed without an answer; ask again next session rather than next track. */
    fun dismissEmbeddedLyricsIssue() {
        embeddedPromptDismissed = true
        _embeddedLyricsIssue.value = null
    }

    /**
     * Cancel any ongoing lyrics loading.
     */
    fun cancelLoading() {
        loadingJob?.cancel()
        pendingLoad = null
    }

    /**
     * Drops the automatic load of [songId] if it is still running, so that its result can't land
     * on top of what the user is choosing instead.
     */
    private fun abandonAutomaticLoad(songId: String) {
        if (pendingLoad?.first?.id != songId) return
        cancelLoading()
        loadCallback?.onLyricsLoaded(songId, null)
    }

    /** Makes room for a search the user started: only one load or search runs at a time. */
    private fun cancelForSearch() {
        pendingLoad?.let { (song, _) -> abandonAutomaticLoad(song.id) }
        loadingJob?.cancel()
    }

    /** The lyrics on screen for [songId], which its sync offset was set for; null when it isn't playing. */
    private fun shownLyrics(songId: String): Lyrics? =
        playerState?.value?.takeIf { it.currentSong?.id == songId }?.lyrics

    /** The saved lyrics of [songId] changed, and with them maybe its sync offset. */
    private suspend fun onSavedLyricsChanged(songId: String) {
        if (songId == currentSongId) updateSyncOffsetForSong(songId)
        LyricsWidgetUpdater.requestRefresh()
    }

    /**
     * Set sync offset for a song. Shown before it is stored: the next tap on + or - counts from it.
     */
    fun setSyncOffset(songId: String, offsetMs: Int) {
        if (songId == currentSongId) _currentSongSyncOffset.value = offsetMs
        scope?.launch {
            userPreferencesRepository.setLyricsSyncOffset(songId, offsetMs)
            LyricsWidgetUpdater.requestRefresh()
        }
    }

    /**
     * Update sync offset from song ID (called when song changes).
     */
    suspend fun updateSyncOffsetForSong(songId: String) {
        val offset = userPreferencesRepository.getLyricsSyncOffset(songId)
        _currentSongSyncOffset.value = offset
    }

    /**
     * Reset the lyrics search state to idle.
     */
    fun resetSearchState() {
        _searchUiState.value = LyricsSearchUiState.Idle
    }

    /**
     * Fetch lyrics for the given song, respecting the user's source preference.
     */
    fun fetchLyricsForSong(
        song: Song,
        forcePickResults: Boolean,
        sourcePreference: LyricsSourcePreference,
        contextHelper: (Int) -> String
    ) {
        val replaced = shownLyrics(song.id)
        cancelForSearch()
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading

            if (!forcePickResults) {
                when (val offline = musicRepository.findOfflineLyrics(song, sourcePreference)) {
                    is OfflineLyrics.Found -> {
                        _songUpdates.emit(song to offline.lyrics)
                        _searchUiState.value = LyricsSearchUiState.Success(offline.lyrics)
                        val messageResId = when (offline.origin) {
                            OfflineLyrics.Origin.SAVED -> R.string.lyrics_already_available
                            OfflineLyrics.Origin.EMBEDDED -> R.string.lyrics_embedded_already_available
                            OfflineLyrics.Origin.LOCAL_FILE -> R.string.local_lrc_already_available
                        }
                        _messageEvents.emit(contextHelper(messageResId))
                        return@launch
                    }
                    is OfflineLyrics.Missing -> {
                        // Say why the file's own lyrics are skipped before looking elsewhere.
                        val messageResId = when (offline.unreadableTag) {
                            null -> null
                            EmbeddedLyricsIssueKind.CORRUPTED -> R.string.lyrics_embedded_unreadable_damaged
                            else -> R.string.lyrics_embedded_unreadable_format
                        }
                        messageResId?.let { _messageEvents.emit(contextHelper(it)) }
                    }
                }
            }

            if (forcePickResults) {
                musicRepository.searchRemoteLyrics(song)
                    .onSuccess { (query, results) ->
                        _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                    }
                    .onFailure { error ->
                        handleError(error, song)
                    }
            } else {
                musicRepository.getLyricsFromRemote(song, replaced)
                    .onSuccess { (lyrics, rawLyrics) ->
                        // The search closes on success, so the player must have the lyrics by then.
                        _songUpdates.emit(song.copy(lyrics = rawLyrics) to lyrics)
                        _searchUiState.value = LyricsSearchUiState.Success(lyrics)
                        onSavedLyricsChanged(song.id)
                        persistLyricsToFileMetadataIfPossible(song, rawLyrics)
                    }
                    .onFailure { error ->
                        if (error is NoLyricsFoundException && error.hasRejectedMatches) {
                            musicRepository.searchRemoteLyrics(song)
                                .onSuccess { (query, results) ->
                                    _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                                }
                                .onFailure { searchError -> handleError(searchError, song) }
                        } else {
                            handleError(error, song)
                        }
                    }
            }
        }
    }

    /**
     * Manual search by query.
     */
    fun searchLyricsManually(title: String, artist: String?) {
        if (title.isBlank()) return
        val song = playerState?.value?.currentSong
        cancelForSearch()
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading
            musicRepository.searchRemoteLyricsByQuery(title, artist)
                .onSuccess { (q, results) ->
                    _searchUiState.value = LyricsSearchUiState.PickResult(q, results.toImmutableList())
                }
                .onFailure { error -> handleError(error, song) }
        }
    }

    /**
     * Accept a search result.
     */
    fun acceptLyricsSearchResult(result: LyricsSearchResult, currentSong: Song) {
        val replaced = shownLyrics(currentSong.id)
        abandonAutomaticLoad(currentSong.id)
        scope?.launch {
            _songUpdates.emit(currentSong.copy(lyrics = result.rawLyrics) to result.lyrics)
            _searchUiState.value = LyricsSearchUiState.Success(result.lyrics)

            musicRepository.savePickedLyrics(currentSong.id, result.rawLyrics, replaced)
            onSavedLyricsChanged(currentSong.id)
            persistLyricsToFileMetadataIfPossible(currentSong, result.rawLyrics)
        }
    }

    /**
     * Import from file.
     */
    fun importLyricsFromFile(songId: String, validatedImport: ValidatedLyricsImport, currentSong: Song?) {
        val replaced = shownLyrics(songId)
        abandonAutomaticLoad(songId)
        scope?.launch {
            val sanitizedContent = validatedImport.sanitizedContent
            val parsedLyrics = validatedImport.parsedLyrics

            val importedSong = currentSong?.takeIf { it.id == songId }
            // Before they are saved: the lyrics screen opens at once.
            if (importedSong != null) {
                _songUpdates.emit(
                    importedSong.copy(lyrics = sanitizedContent) to parsedLyrics.takeIf(::hasValidLyrics)
                )
            }
            musicRepository.updateLyrics(songId, sanitizedContent, replaced)
            onSavedLyricsChanged(songId)
            _messageEvents.emit(context.getString(R.string.lyrics_import_success))
            if (importedSong != null) persistLyricsToFileMetadataIfPossible(importedSong, sanitizedContent)
        }
    }

    fun resetLyrics(songId: String) {
        resetSearchState()
        abandonAutomaticLoad(songId)
        scope?.launch {
            musicRepository.resetLyrics(songId)
            onLyricsReset(songId)
        }
    }

    fun resetAllLyrics() {
        resetSearchState()
        pendingLoad?.let { (song, _) -> abandonAutomaticLoad(song.id) }
        scope?.launch {
            musicRepository.resetAllLyrics()
            currentSongId?.let { onLyricsReset(it) }
        }
    }

    /** Drops the text shown for [songId] and shows the lyrics it has besides the ones just deleted. */
    private suspend fun onLyricsReset(songId: String) {
        onSavedLyricsChanged(songId)
        _songUpdates.emit(Song.emptySong().copy(id = songId) to null)
        lastLoadRequest
            ?.takeIf { (song, _) -> song.id == songId }
            ?.let { (song, preference) -> loadLyricsForSong(song, preference) }
    }

    private suspend fun handleError(error: Throwable, song: Song?) {
        _searchUiState.value = if (error is NoLyricsFoundException) {
            LyricsSearchUiState.NotFound(
                message = context.getString(R.string.lyrics_not_found),
                composers = song?.let { musicRepository.composersOf(it) }.orEmpty().toImmutableList()
            )
        } else {
            LyricsSearchUiState.Error(error.message ?: context.getString(R.string.error_unknown))
        }
    }

    private fun hasValidLyrics(lyrics: Lyrics?): Boolean {
        if (lyrics == null) return false
        return !lyrics.synced.isNullOrEmpty() || !lyrics.plain.isNullOrEmpty()
    }

    /**
     * Writes the lyrics into the song file as well when the app may change it. The library
     * already has them, so a file that is read-only or cannot be edited is left alone.
     */
    private suspend fun persistLyricsToFileMetadataIfPossible(song: Song, rawLyrics: String) {
        val songId = song.id.toLongOrNull() ?: return
        val lyrics = rawLyrics.trim().ifEmpty { return }
        songMetadataEditor.editSongMetadata(songId, song.path, SongTagChanges(lyrics = lyrics))
    }

    /**
     * A stale PlayerViewModel clearing leaves the newer binding alone; the current one clearing
     * hands lyric loading back to the previous live PlayerViewModel. Its sync-offset collector
     * from [initialize] is still running in its own scope.
     */
    fun onCleared(owner: CoroutineScope) {
        owners.remove(owner) { next ->
            if (next == null) loadingJob?.cancel()
            scope = next?.first
            loadCallback = next?.second
        }
        // A load dies with the scope it was launched in. An interrupted automatic load would
        // leave the song's lyrics loading, and the survivor doesn't reload an unchanged song,
        // so restart it in the scope that is current now.
        if (loadingScope === owner) {
            val interrupted = pendingLoad
            loadingJob = null
            loadingScope = null
            pendingLoad = null
            if (interrupted != null && scope != null) {
                loadLyricsForSong(interrupted.first, interrupted.second)
            }
        }
    }
}
