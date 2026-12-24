package com.pixel.player.presentation.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.Song
import com.pixel.player.data.playlist.importer.ImportEntry
import com.pixel.player.data.playlist.importer.MatchConfidence
import com.pixel.player.data.playlist.importer.ParsedImport
import com.pixel.player.data.playlist.importer.PlaylistMatcher
import com.pixel.player.data.playlist.importer.PlaylistTextParser
import com.pixel.player.data.playlist.readPlaylistText
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject

/** How a row of the import review stands. */
enum class ImportRowStatus { MATCHED, REVIEW, MISSING, SKIPPED }

@Immutable
data class ImportRow(val index: Int, val entry: ImportEntry, val song: Song?, val status: ImportRowStatus)

@Immutable
data class PlaylistImportState(
    val phase: Phase = Phase.SOURCE,
    val name: String = "",
    val rows: ImmutableList<ImportRow> = persistentListOf(),
    /** The list has more songs than [rows], which stop at [PlaylistTextParser.MAX_ENTRIES]. */
    val isTruncated: Boolean = false,
    /** The user confirmed, changed or skipped a match. */
    val hasCorrections: Boolean = false,
    @StringRes val error: Int? = null,
    val isCreating: Boolean = false,
) {
    enum class Phase { SOURCE, MATCHING, REVIEW }

    private val includedSongIds: List<String>
        get() = rows.mapNotNull { row -> row.song?.id?.takeIf { row.status != ImportRowStatus.SKIPPED } }

    /** Rows that have a song: matched and not skipped. */
    val songCount: Int get() = includedSongIds.size

    /** The songs the playlist will get, each once. */
    val playlistSongIds: List<String> get() = includedSongIds.distinct()
}

/** The library [songs] that match the trimmed [query]. */
@Immutable
data class ImportSearchResults(val query: String, val songs: List<Song>)

/**
 * Imports a playlist from a CSV export, an M3U file or a pasted text list: parses it, matches
 * every song to the library ([PlaylistMatcher]), lets the user check and fix matches, then
 * creates the playlist.
 */
@OptIn(FlowPreview::class, ExperimentalCoroutinesApi::class)
@HiltViewModel
class PlaylistImportViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
) : ViewModel() {

    private val _state = MutableStateFlow(PlaylistImportState())
    val state: StateFlow<PlaylistImportState> = _state.asStateFlow()

    /** The list the user types or pastes. */
    var pastedText by mutableStateOf(savedState.get<String>(KEY_PASTED_TEXT).orEmpty())
        private set

    private val _created = Channel<Playlist>(Channel.BUFFERED)
    /** A created playlist, once. */
    val created: Flow<Playlist> = _created.receiveAsFlow()

    /** A search in the fix-up sheet. The first one after it opens runs at once, without typing to wait for. */
    private class SongSearch(val query: String, val isFirst: Boolean)

    private val songSearch = MutableStateFlow<SongSearch?>(null)

    /** Library songs for the fix-up search; null until the open sheet's first search is done. */
    val searchResults: StateFlow<ImportSearchResults?> = songSearch
        .debounce { search -> if (search == null || search.isFirst) 0L else SEARCH_DEBOUNCE_MS }
        .flatMapLatest { search ->
            when {
                search == null -> flowOf<ImportSearchResults?>(null)
                search.query.isEmpty() -> flowOf(ImportSearchResults("", emptyList()))
                else -> musicRepository.searchSongs(search.query)
                    .map { songs -> ImportSearchResults(search.query, songs.take(MAX_RESULTS)) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private var matchJob: Job? = null

    fun editPastedText(text: String) {
        pastedText = text
        // Too large a saved state crashes the app when it goes to the background.
        savedState[KEY_PASTED_TEXT] = text.takeIf { it.length <= MAX_SAVED_TEXT_LENGTH }
    }

    fun importFile(uri: Uri) {
        startMatching {
            val name = displayNameOf(uri)
            val size = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
                }
            }.getOrNull()
            if (size != null && size > MAX_FILE_BYTES) throw ImportFailure(R.string.import_list_too_large)
            val stream = context.contentResolver.openInputStream(uri)
                ?: throw ImportFailure(R.string.import_list_read_failed)
            val text = stream.use { it.readPlaylistText(MAX_FILE_BYTES) }
                ?: throw ImportFailure(R.string.import_list_too_large)
            PlaylistTextParser.parse(text, name)
        }
    }

    fun importPastedText() {
        val text = pastedText
        if (text.isBlank()) return
        startMatching { PlaylistTextParser.parse(text) }
    }

    private fun startMatching(parse: suspend () -> ParsedImport) {
        matchJob?.cancel()
        _state.value = PlaylistImportState(phase = PlaylistImportState.Phase.MATCHING)
        matchJob = viewModelScope.launch {
            try {
                val parsed = withContext(Dispatchers.IO) { parse() }
                if (parsed.entries.isEmpty()) throw ImportFailure(R.string.import_list_empty)
                val library = musicRepository.getAllSongsOnce()
                val rows = withContext(Dispatchers.Default) {
                    val matcher = PlaylistMatcher(library)
                    parsed.entries.mapIndexed { index, entry ->
                        ensureActive()
                        val match = matcher.match(entry)
                        val status = when (match.confidence) {
                            MatchConfidence.EXACT -> ImportRowStatus.MATCHED
                            MatchConfidence.LIKELY -> ImportRowStatus.REVIEW
                            MatchConfidence.NONE -> ImportRowStatus.MISSING
                        }
                        ImportRow(index, entry, match.song, status)
                    }
                }
                _state.value = PlaylistImportState(
                    phase = PlaylistImportState.Phase.REVIEW,
                    name = parsed.suggestedName?.trim()?.take(MAX_NAME_LENGTH)
                        ?: context.getString(R.string.import_list_default_name),
                    rows = rows.toImmutableList(),
                    isTruncated = parsed.isTruncated,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: ImportFailure) {
                _state.value = PlaylistImportState(error = failure.messageRes)
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Playlist import failed")
                _state.value = PlaylistImportState(error = R.string.import_list_read_failed)
            }
        }
    }

    fun setName(name: String) = _state.update { it.copy(name = name.take(MAX_NAME_LENGTH)) }

    fun search(query: String) = songSearch.update { SongSearch(query.trim(), isFirst = it == null) }

    /** Forgets the results, so the sheet doesn't open on those of another song. */
    fun endSearch() {
        songSearch.value = null
    }

    /** The user checked a likely match and it is right. */
    fun confirm(index: Int) = updateRow(index) { it.copy(status = ImportRowStatus.MATCHED) }

    fun replace(index: Int, song: Song) = updateRow(index) { it.copy(song = song, status = ImportRowStatus.MATCHED) }

    fun skip(index: Int) = updateRow(index) { it.copy(status = ImportRowStatus.SKIPPED) }

    private fun updateRow(index: Int, change: (ImportRow) -> ImportRow) = _state.update { state ->
        state.copy(
            rows = state.rows.map { if (it.index == index) change(it) else it }.toImmutableList(),
            hasCorrections = true,
        )
    }

    fun startOver() {
        matchJob?.cancel()
        _state.value = PlaylistImportState()
    }

    fun create() {
        val current = _state.value
        if (current.isCreating || current.phase != PlaylistImportState.Phase.REVIEW) return
        val songIds = current.playlistSongIds
        if (songIds.isEmpty()) return
        val name = current.name.trim().ifEmpty { context.getString(R.string.import_list_default_name) }
        _state.update { it.copy(isCreating = true, error = null) }
        viewModelScope.launch {
            try {
                val playlist = playlistPreferencesRepository.createPlaylist(name = name, songIds = songIds)
                _created.send(playlist)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).e(error, "Creating the imported playlist failed")
                _state.update { it.copy(error = R.string.import_list_create_failed) }
            } finally {
                _state.update { it.copy(isCreating = false) }
            }
        }
    }

    private fun displayNameOf(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private class ImportFailure(@StringRes val messageRes: Int) : Exception()

    private companion object {
        const val TAG = "PlaylistImport"
        const val MAX_FILE_BYTES = 4 * 1024 * 1024
        const val MAX_NAME_LENGTH = 80
        const val MAX_RESULTS = 30
        const val KEY_PASTED_TEXT = "pasted_text"
        const val MAX_SAVED_TEXT_LENGTH = 50_000
        const val SEARCH_DEBOUNCE_MS = 250L
    }
}
