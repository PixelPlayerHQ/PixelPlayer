package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.media.AudioMetadataReader
import com.lostf1sh.pixelplayeross.data.media.CoverArtUpdate
import com.lostf1sh.pixelplayeross.data.media.SongMetadataEditor
import com.lostf1sh.pixelplayeross.data.model.EmbeddedLyricsFallbackPolicy
import com.lostf1sh.pixelplayeross.data.model.EmbeddedLyricsIssue
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.LyricsResolution
import com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.radio.RadioStationMedia
import com.lostf1sh.pixelplayeross.data.repository.LyricsSearchResult
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.repository.NoLyricsFoundException
import com.lostf1sh.pixelplayeross.utils.EmbeddedLyricsInspector
import com.lostf1sh.pixelplayeross.utils.EmbeddedLyricsIssueKind
import com.lostf1sh.pixelplayeross.utils.LyricsImportSecurity
import com.lostf1sh.pixelplayeross.utils.LyricsImportValidationResult
import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import com.lostf1sh.pixelplayeross.utils.ValidatedLyricsImport
import java.io.File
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
    private val songMetadataEditor: SongMetadataEditor
) {
    private var scope: CoroutineScope? = null
    private var loadingJob: Job? = null
    /** The scope [loadingJob] runs in. */
    private var loadingScope: CoroutineScope? = null
    /** The automatic load [loadingJob] is running, so a handover can restart it. */
    private var pendingLoad: Pair<Song, LyricsSourcePreference>? = null
    private var loadCallback: LyricsLoadCallback? = null
    private val owners = OwnerStack<Pair<CoroutineScope, LyricsLoadCallback>> { it.first }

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
        stablePlayerState: StateFlow<com.lostf1sh.pixelplayeross.presentation.viewmodel.StablePlayerState>
    ) {
        owners.push(coroutineScope to callback)
        scope = coroutineScope
        loadCallback = callback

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
     * Set sync offset for a song.
     */
    fun setSyncOffset(songId: String, offsetMs: Int) {
        scope?.launch {
            userPreferencesRepository.setLyricsSyncOffset(songId, offsetMs)
            _currentSongSyncOffset.value = offsetMs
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
        loadingJob?.cancel()
        pendingLoad = null
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading

            if (!forcePickResults) {
                val storedLyrics = withContext(Dispatchers.IO) {
                    musicRepository.getStoredLyrics(song)
                }
                if (storedLyrics != null) {
                    val (lyrics, rawLyrics) = storedLyrics
                    _searchUiState.value = LyricsSearchUiState.Success(lyrics)
                    _songUpdates.emit(song.withPersistedLyrics(rawLyrics, refreshedAlbumArtUri = null) to lyrics)
                    _messageEvents.emit(contextHelper(R.string.lyrics_already_available))
                    return@launch
                }
            }

            val localSourceChecks: List<suspend () -> LocalLyricsMatch?> = when (sourcePreference) {
                LyricsSourcePreference.API_FIRST -> emptyList()
                LyricsSourcePreference.EMBEDDED_FIRST -> listOf(
                    {
                        readEmbeddedLyrics(song, contextHelper)?.let { (parsed, raw) ->
                            LocalLyricsMatch(raw, parsed, R.string.lyrics_embedded_already_available)
                        }
                    },
                    {
                        readLocalLyricsFile(song)?.let { raw ->
                            LocalLyricsMatch(raw, LyricsUtils.parseLyrics(raw), R.string.local_lrc_already_available)
                        }
                    }
                )
                LyricsSourcePreference.LOCAL_FIRST -> listOf(
                    {
                        readLocalLyricsFile(song)?.let { raw ->
                            LocalLyricsMatch(raw, LyricsUtils.parseLyrics(raw), R.string.local_lrc_already_available)
                        }
                    },
                    {
                        readEmbeddedLyrics(song, contextHelper)?.let { (parsed, raw) ->
                            LocalLyricsMatch(raw, parsed, R.string.lyrics_embedded_already_available)
                        }
                    }
                )
            }

            for (sourceCheck in localSourceChecks) {
                val result = withContext(Dispatchers.IO) { sourceCheck() }
                if (result != null) {
                    val (rawLyrics, parsed, messageResId) = result
                    if (hasValidLyrics(parsed)) {
                        val lyrics = parsed.copy(areFromRemote = false)
                        _searchUiState.value = LyricsSearchUiState.Success(lyrics)

                        val songId = song.id.toLongOrNull()
                        if (songId != null) {
                            musicRepository.updateLyrics(songId, rawLyrics)
                        }

                        _songUpdates.emit(song.copy(lyrics = rawLyrics) to lyrics)
                        _messageEvents.emit(contextHelper(messageResId))
                        return@launch
                    }
                }
            }

            if (forcePickResults) {
                musicRepository.searchRemoteLyrics(song)
                    .onSuccess { (query, results) ->
                        _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                    }
                    .onFailure { error ->
                        handleError(error)
                    }
            } else {
                musicRepository.getLyricsFromRemote(song)
                    .onSuccess { (lyrics, rawLyrics) ->
                        _searchUiState.value = LyricsSearchUiState.Success(lyrics)
                        val refreshedAlbumArtUri = persistLyricsToFileMetadataIfPossible(song, rawLyrics)
                        val updatedSong = song.withPersistedLyrics(rawLyrics, refreshedAlbumArtUri)
                        _songUpdates.emit(updatedSong to lyrics)
                    }
                    .onFailure { error ->
                        if (error is NoLyricsFoundException) {
                            musicRepository.searchRemoteLyrics(song)
                                .onSuccess { (query, results) ->
                                    _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                                }
                                .onFailure { searchError -> handleError(searchError) }
                        } else {
                            handleError(error)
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
        loadingJob?.cancel()
        pendingLoad = null
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading
            musicRepository.searchRemoteLyricsByQuery(title, artist)
                .onSuccess { (q, results) ->
                    _searchUiState.value = LyricsSearchUiState.PickResult(q, results.toImmutableList())
                }
                .onFailure { error -> handleError(error) }
        }
    }

    /**
     * Accept a search result.
     */
    fun acceptLyricsSearchResult(result: LyricsSearchResult, currentSong: Song) {
        scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Success(result.lyrics)

            currentSong.id.toLongOrNull()?.let { songId ->
                musicRepository.updateLyrics(songId, result.rawLyrics)
            }

            val refreshedAlbumArtUri = persistLyricsToFileMetadataIfPossible(currentSong, result.rawLyrics)
            val updatedSong = currentSong.withPersistedLyrics(result.rawLyrics, refreshedAlbumArtUri)

            _songUpdates.emit(updatedSong to result.lyrics)
        }
    }

    /**
     * Import from file.
     */
    fun importLyricsFromFile(songId: Long, validatedImport: ValidatedLyricsImport, currentSong: Song?) {
        scope?.launch {
            val sanitizedContent = validatedImport.sanitizedContent
            val parsedLyrics = validatedImport.parsedLyrics

            musicRepository.updateLyrics(songId, sanitizedContent)

            if (currentSong != null && currentSong.id.toLongOrNull() == songId) {
                val refreshedAlbumArtUri = persistLyricsToFileMetadataIfPossible(currentSong, sanitizedContent)
                val updatedSong = currentSong.withPersistedLyrics(sanitizedContent, refreshedAlbumArtUri)
                _songUpdates.emit(updatedSong to parsedLyrics.takeIf(::hasValidLyrics))
            }

            _messageEvents.emit("Lyrics imported successfully!")
        }
    }

    fun resetLyrics(songId: Long) {
        resetSearchState()
        scope?.launch {
            musicRepository.resetLyrics(songId)
            _songUpdates.emit(Song.emptySong().copy(id = songId.toString()) to null)
        }
    }

    fun resetAllLyrics() {
        resetSearchState()
        scope?.launch {
            musicRepository.resetAllLyrics()
        }
    }

    private fun handleError(error: Throwable) {
        _searchUiState.value = if (error is NoLyricsFoundException) {
            LyricsSearchUiState.NotFound("Lyrics not found")
        } else {
            LyricsSearchUiState.Error(error.message ?: "Unknown error")
        }
    }

    private fun hasValidLyrics(lyrics: Lyrics?): Boolean {
        if (lyrics == null) return false
        return !lyrics.synced.isNullOrEmpty() || !lyrics.plain.isNullOrEmpty()
    }

    private data class LocalLyricsMatch(
        val rawLyrics: String,
        val parsedLyrics: Lyrics,
        val messageResId: Int
    )

    /**
     * The song's usable embedded lyrics and raw tag text, or null. When the tag is there but
     * unreadable the user is told why it was skipped, instead of the search silently moving on.
     */
    private suspend fun readEmbeddedLyrics(song: Song, contextHelper: (Int) -> String): Pair<Lyrics, String>? =
        when (val inspected = inspectEmbeddedLyrics(song)) {
            is EmbeddedLyricsInspector.Result.Usable -> {
                val trimmed = inspected.rawText.trim()
                val parsed = if (trimmed == inspected.rawText) inspected.lyrics else LyricsUtils.parseLyrics(trimmed)
                parsed to trimmed
            }
            is EmbeddedLyricsInspector.Result.Unusable -> {
                val messageResId = if (inspected.kind == EmbeddedLyricsIssueKind.CORRUPTED) {
                    R.string.lyrics_embedded_unreadable_damaged
                } else {
                    R.string.lyrics_embedded_unreadable_format
                }
                _messageEvents.emit(contextHelper(messageResId))
                null
            }
            EmbeddedLyricsInspector.Result.Absent -> null
        }

    /** The lyrics stored for the song from its tag, falling back to the tag fields of its file. */
    private fun inspectEmbeddedLyrics(song: Song): EmbeddedLyricsInspector.Result {
        val stored = song.lyrics
            ?.takeIf { it.isNotBlank() }
            ?.let { EmbeddedLyricsInspector.inspect(mapOf("LYRICS" to arrayOf(it))) }
        if (stored is EmbeddedLyricsInspector.Result.Usable) return stored

        val fromFile = EmbeddedLyricsInspector.inspect(AudioMetadataReader.readLyricsFields(File(song.path)))
        // A file that can no longer be read says nothing about the stored copy being broken.
        return if (fromFile == EmbeddedLyricsInspector.Result.Absent && stored != null) stored else fromFile
    }

    private fun readLocalLyricsFile(song: Song): String? {
        return runCatching {
            val songFile = File(song.path)
            val directory = songFile.parentFile ?: return@runCatching null
            for (extension in LyricsImportSecurity.supportedFileExtensions()) {
                val lyricsFile = File(directory, "${songFile.nameWithoutExtension}.$extension")
                if (!lyricsFile.exists() || !lyricsFile.canRead()) continue

                when (val validation = LyricsImportSecurity.validateLocalLyricsFile(lyricsFile)) {
                    is LyricsImportValidationResult.Valid -> return@runCatching validation.value.sanitizedContent
                    is LyricsImportValidationResult.Invalid -> continue
                }
            }
            null
        }.getOrNull()
    }

    private suspend fun persistLyricsToFileMetadataIfPossible(song: Song, rawLyrics: String): String? {
        val songId = song.id.toLongOrNull() ?: return null
        val normalizedLyrics = rawLyrics.trim()
        if (normalizedLyrics.isBlank()) return null

        return withContext(Dispatchers.IO) {
            val existingArtwork = runCatching {
                AudioMetadataReader.read(File(song.path))?.artwork
            }.getOrNull()

            val coverArtUpdate = existingArtwork?.let { artwork ->
                CoverArtUpdate(
                    bytes = artwork.bytes,
                    mimeType = artwork.mimeType ?: "image/jpeg"
                )
            }

            runCatching {
                songMetadataEditor.editSongMetadata(
                    songId = songId,
                    newTitle = song.title,
                    newArtist = song.artist,
                    newAlbum = song.album,
                    newGenre = song.genre ?: "",
                    newLyrics = normalizedLyrics,
                    newTrackNumber = song.trackNumber,
                    newDiscNumber = song.discNumber,
                    coverArtUpdate = coverArtUpdate
                )
            }.getOrNull()?.updatedAlbumArtUri
        }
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

internal fun Song.withPersistedLyrics(rawLyrics: String, refreshedAlbumArtUri: String?): Song {
    return copy(
        lyrics = rawLyrics,
        albumArtUriString = refreshedAlbumArtUri ?: albumArtUriString
    )
}
