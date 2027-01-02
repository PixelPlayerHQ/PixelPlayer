package com.pixel.player.presentation.viewmodel

import android.net.Uri
import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.PlaylistPreview
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.isSmartPlaylistSource
import com.pixel.player.data.model.toPlaylistSource
import com.pixel.player.data.navidrome.NavidromeAccountSummary
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.pixel.player.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.pixel.player.data.playlist.DEFAULT_PLAYLIST_ICON
import com.pixel.player.data.playlist.M3uFile
import com.pixel.player.data.playlist.M3uManager
import com.pixel.player.data.playlist.PLAYLIST_MANUAL_ORDER
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.playlist.isPickedPlaylistIcon
import com.pixel.player.data.playlist.inCustomOrder
import com.pixel.player.data.playlist.playlistSortOption
import com.pixel.player.data.playlist.savePlaylistIcon
import com.pixel.player.data.playlist.sortedForPlaylist
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.di.AppScope
import com.pixel.player.utils.openReplacingOutputStream
import com.pixel.player.utils.userText
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import com.pixel.player.R
import com.pixel.player.utils.foldedNameOrder
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import timber.log.Timber
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlin.math.roundToInt

/** The width and height of a saved playlist cover, in pixels. */
private const val PLAYLIST_COVER_SIZE = 1024

/** The longest side a cover photo is decoded at: about 36 MB of memory at most. */
private const val MAX_DECODED_COVER_SIDE = 3072

/**
 * The width and height to decode a [width] x [height] photo at for a cover zoomed in by [cropScale]:
 * no larger than the cover needs, so that a photo of 200 megapixels fits into memory.
 */
internal fun playlistCoverDecodeSize(width: Int, height: Int, cropScale: Float): Pair<Int, Int> {
    val scale = minOf(
        1f,
        PLAYLIST_COVER_SIZE * cropScale / minOf(width, height),
        MAX_DECODED_COVER_SIDE.toFloat() / maxOf(width, height)
    )
    return (width * scale).roundToInt().coerceAtLeast(1) to (height * scale).roundToInt().coerceAtLeast(1)
}

data class PlaylistUiState(
    val playlists: ImmutableList<Playlist> = persistentListOf(),
    val previews: Map<String, PlaylistPreview> = emptyMap(),
    /** False until [playlists] is read, when an empty list doesn't mean there are none. */
    val playlistsLoaded: Boolean = false,
    val currentPlaylistSongs: List<Song> = emptyList(),
    val currentPlaylistDetails: Playlist? = null,
    val isLoading: Boolean = false,
    val playlistNotFound: Boolean = false,

    val currentPlaylistSortOption: SortOption = SortOption.PlaylistNameAZ,
    val currentPlaylistSongsSortOption: SortOption = SortOption.SongTitleAZ,
    val playlistSongsOrderMode: PlaylistSongsOrderMode = PlaylistSongsOrderMode.Sorted(SortOption.SongTitleAZ),
    val isPlaylistSearchEnabled: Boolean = true,
) {
    /** What the card of [playlist] shows. A playlist created a moment ago counts with all its songs. */
    fun previewOf(playlist: Playlist): PlaylistPreview =
        previews[playlist.id] ?: PlaylistPreview(playlist.songIds.size, playlist.songIds.take(4))
}

sealed class PlaylistSongsOrderMode {
    object Manual : PlaylistSongsOrderMode()
    data class Sorted(val option: SortOption) : PlaylistSongsOrderMode()
}

enum class PlaylistCreation { IDLE, SAVING, CREATED, FAILED }

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val playlistContents: PlaylistContents,
    private val m3uManager: M3uManager,
    private val serverPlaylists: NavidromePlaylistWriteBack,
    private val jellyfinPlaylists: JellyfinPlaylistWriteBack,
    private val navidromeAccountsLoader: NavidromeAccountsLoader,
    @ApplicationContext private val context: Context,
    @AppScope private val appScope: CoroutineScope
) : ViewModel() {

    /**
     * App ids of server playlists this account can't edit: Navidrome/Subsonic ones it doesn't
     * own or that are smart, and Jellyfin ones the server refused to change.
     */
    val readOnlyServerPlaylistIds: StateFlow<Set<String>> = combine(
        serverPlaylists.readOnlyPlaylistIds,
        jellyfinPlaylists.readOnlyPlaylistIds
    ) { subsonic, jellyfin -> subsonic + jellyfin }
        .stateIn(
            viewModelScope,
            SharingStarted.Eagerly,
            serverPlaylists.readOnlyPlaylistIds.value + jellyfinPlaylists.readOnlyPlaylistIds.value
        )

    /** The Navidrome/Subsonic servers a new playlist can go to; more than one asks which. */
    val serverPlaylistAccounts: StateFlow<List<NavidromeAccountSummary>> = serverPlaylists.playlistAccounts

    /** Whether playlists can be created on a Navidrome/Subsonic server. */
    val canCreateServerPlaylists: StateFlow<Boolean> = serverPlaylists.isAvailable

    /** Whether playlists can be created on a Jellyfin server. */
    val canCreateJellyfinPlaylists: StateFlow<Boolean> = jellyfinPlaylists.isAvailable

    private val _uiState = MutableStateFlow(PlaylistUiState())
    val uiState: StateFlow<PlaylistUiState> = _uiState.asStateFlow()

    private val _playlistCreation = MutableStateFlow(PlaylistCreation.IDLE)

    /** How far the playlist from the create dialog is; it can take a while to copy its cover. */
    val playlistCreation: StateFlow<PlaylistCreation> = _playlistCreation.asStateFlow()

    /** The user was told how the creation ended. */
    fun onPlaylistCreationShown() {
        _playlistCreation.update { if (it == PlaylistCreation.SAVING) it else PlaylistCreation.IDLE }
    }

    companion object {
        const val FOLDER_PLAYLIST_PREFIX = "folder_playlist:"

        fun sanitizeFileName(name: String): String {
            val sanitized = name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_')
            return sanitized.ifEmpty { "Playlist" }
        }
    }

    /** Runs [save], started by the user, to its end even when the screen closes meanwhile. */
    private fun launchSave(onFailed: () -> Unit = {}, save: suspend () -> Unit) {
        appScope.launch(Dispatchers.Main.immediate) {
            try {
                save()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("PlaylistVM").e(e, "Could not save a playlist change")
                onFailed()
            }
        }
    }

    private fun resolvePlaylistSortOption(optionKey: String?): SortOption {
        return SortOption.fromStorageKey(
            optionKey,
            SortOption.PLAYLISTS,
            SortOption.PlaylistNameAZ
        )
    }

    init {
        loadPlaylistsAndInitialSortOption()
        observePlaylistSearchEnabled()
        followMovedPlaylists()
        observePlaylistsKeptLocally()
    }

    /** The playlist the detail screen last asked for. */
    private var openPlaylistId: String? = null

    /** Keeps the open playlist up to date. */
    private var openPlaylistJob: Job? = null

    private data class OpenPlaylist(
        val playlist: Playlist,
        val songs: List<Song>,
        val orderMode: PlaylistSongsOrderMode
    )

    /** A new server playlist gets another id once the server has it; the open one moves along. */
    private fun followMovedPlaylists() {
        viewModelScope.launch {
            playlistPreferencesRepository.rekeyedPlaylistIds.collect { movedIds ->
                val previousId = openPlaylistId ?: return@collect
                val currentId = movedIds[previousId] ?: return@collect
                _uiState.update { state ->
                    val details = state.currentPlaylistDetails?.takeIf { it.id == previousId } ?: return@update state
                    state.copy(currentPlaylistDetails = details.copy(id = currentId))
                }
                loadPlaylistDetails(currentId)
            }
        }
    }

    private suspend fun isOpenPlaylist(playlistId: String): Boolean {
        val shownId = openPlaylistId ?: return false
        return playlistPreferencesRepository.currentPlaylistId(shownId) ==
            playlistPreferencesRepository.currentPlaylistId(playlistId)
    }

    private fun observePlaylistsKeptLocally() {
        viewModelScope.launch {
            merge(serverPlaylists.playlistsKeptLocally, jellyfinPlaylists.playlistsKeptLocally).collect { name ->
                val message = context.getString(R.string.server_playlist_kept_locally, name)
                Toast.makeText(context, message, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun observePlaylistSearchEnabled() {
        viewModelScope.launch {
            playlistPreferencesRepository.playlistSearchEnabledFlow.collect { enabled ->
                _uiState.update { it.copy(isPlaylistSearchEnabled = enabled) }
            }
        }
    }

    fun setPlaylistSearchEnabled(enabled: Boolean) {
        if (_uiState.value.isPlaylistSearchEnabled == enabled) return
        _uiState.update { it.copy(isPlaylistSearchEnabled = enabled) }
        viewModelScope.launch {
            playlistPreferencesRepository.setPlaylistSearchEnabled(enabled)
        }
    }

    /** The order [SortOption.PlaylistCustomOrder] sorts by. */
    private var playlistsCustomOrder: List<String> = emptyList()

    private fun loadPlaylistsAndInitialSortOption() {
        viewModelScope.launch {
            val initialSortOptionName = playlistPreferencesRepository.playlistsSortOptionFlow.first()
            val initialSortOption = resolvePlaylistSortOption(initialSortOptionName)
            _uiState.update { it.copy(currentPlaylistSortOption = initialSortOption) }

            combine(
                playlistPreferencesRepository.userPlaylistsFlow,
                navidromeAccountsLoader.observeSwitchedOffPlaylists(),
                playlistPreferencesRepository.playlistPreviewsFlow,
                playlistPreferencesRepository.playlistsCustomOrderFlow
            ) { playlists, isSwitchedOff, previews, customOrder ->
                Triple(playlists.filterNot { isSwitchedOff(it.id) }, previews, customOrder)
            }.collect { (playlists, previews, customOrder) ->
                playlistsCustomOrder = customOrder
                val currentSortOption =
                    _uiState.value.currentPlaylistSortOption
                val sortedPlaylists = sortPlaylistsList(playlists, currentSortOption)
                _uiState.update {
                    it.copy(playlists = sortedPlaylists.toImmutableList(), previews = previews, playlistsLoaded = true)
                }
            }
        }
        viewModelScope.launch {
            playlistPreferencesRepository.playlistsSortOptionFlow.collect { optionName ->
                val newSortOption = resolvePlaylistSortOption(optionName)
                if (_uiState.value.currentPlaylistSortOption != newSortOption) {
                    sortPlaylists(newSortOption)
                }
            }
        }
    }

    /** Shows the playlist [requestedId], under the id it has now, and follows its changes. */
    fun loadPlaylistDetails(requestedId: String) {
        openPlaylistJob?.cancel()
        openPlaylistJob = viewModelScope.launch {
            val playlistId = playlistPreferencesRepository.currentPlaylistId(requestedId)
            openPlaylistId = playlistId
            val shouldKeepExisting = _uiState.value.currentPlaylistDetails?.id == playlistId
            _uiState.update {
                it.copy(
                    isLoading = true,
                    playlistNotFound = false,
                    currentPlaylistDetails = if (shouldKeepExisting) it.currentPlaylistDetails else null,
                    currentPlaylistSongs = if (shouldKeepExisting) it.currentPlaylistSongs else emptyList()
                )
            }
            try {
                playlistPreferencesRepository.getPlaylistOnce(playlistId)?.let { playlistContents.refreshSmartPlaylist(it) }
                observeOpenPlaylist(playlistId).collect { opened ->
                    if (opened != null) {
                        showOpenPlaylist(opened)
                    } else if (playlistPreferencesRepository.currentPlaylistId(playlistId) == playlistId) {
                        showPlaylistNotFound()
                    }
                    // Otherwise it moved to another id, which followMovedPlaylists opens.
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("PlaylistVM").e(e, "Error loading playlist details for id $playlistId")
                showPlaylistNotFound()
            }
        }
    }

    private fun showOpenPlaylist(opened: OpenPlaylist) = _uiState.update {
        it.copy(
            currentPlaylistDetails = opened.playlist,
            currentPlaylistSongs = opened.songs,
            currentPlaylistSongsSortOption = (opened.orderMode as? PlaylistSongsOrderMode.Sorted)?.option
                ?: it.currentPlaylistSongsSortOption,
            playlistSongsOrderMode = opened.orderMode,
            isLoading = false,
            playlistNotFound = false
        )
    }

    private fun showPlaylistNotFound() = _uiState.update {
        it.copy(
            isLoading = false,
            playlistNotFound = true,
            currentPlaylistDetails = null,
            currentPlaylistSongs = emptyList()
        )
    }

    /** The playlist or folder [playlistId] with its songs in the order chosen for it, or null while there is none. */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun observeOpenPlaylist(playlistId: String): Flow<OpenPlaylist?> {
        val isFolder = isFolderPlaylistId(playlistId)
        val defaultMode =
            if (isFolder) PlaylistSongsOrderMode.Sorted(SortOption.SongTitleAZ) else PlaylistSongsOrderMode.Manual
        val orderModes = playlistPreferencesRepository.playlistSongOrderModesFlow
            .map { modes ->
                val storedMode = modes[playlistId] ?: return@map defaultMode
                playlistSortOption(storedMode)?.let(PlaylistSongsOrderMode::Sorted) ?: PlaylistSongsOrderMode.Manual
            }
            .distinctUntilChanged()
        val playlists =
            if (isFolder) observeFolderPlaylist(playlistId) else playlistPreferencesRepository.observePlaylist(playlistId)
        return playlists.flatMapLatest { playlist ->
            if (playlist == null) return@flatMapLatest flowOf<OpenPlaylist?>(null)
            combine(
                // A sync writes the songs table many times without changing these.
                musicRepository.getSongsByIds(playlist.songIds).distinctUntilChanged(),
                orderModes
            ) { songs, orderMode ->
                val ordered = when (orderMode) {
                    is PlaylistSongsOrderMode.Sorted -> songs.sortedForPlaylist(orderMode.option)
                    PlaylistSongsOrderMode.Manual -> songs
                }
                OpenPlaylist(playlist, ordered, orderMode)
            }
        }.flowOn(Dispatchers.Default)
    }

    /** The folder behind [playlistId] and the folders in it as a playlist. */
    private fun observeFolderPlaylist(playlistId: String): Flow<Playlist?> {
        val folderPath = playlistId.removePrefix(FOLDER_PLAYLIST_PREFIX)
        return musicRepository.getMusicFolders()
            .map { folders ->
                findFolder(folderPath, folders)?.let { folder ->
                    Playlist(
                        id = playlistId,
                        name = folder.name,
                        songIds = folder.collectAllSongs().map { it.id },
                        createdAt = 0L,
                        lastModified = 0L
                    )
                }
            }
            .distinctUntilChanged()
    }

    fun createPlaylist(
        name: String,
        coverImageUri: String? = null,
        coverColor: Int? = null,
        coverIcon: String? = null,
        songIds: List<String> = emptyList(),
        /** What the caller has of [songIds] besides the ids, see [MusicRepository.saveStreamedSongs]. */
        songs: List<Song> = emptyList(),
        cropScale: Float = 1f,
        cropPanX: Float = 0f,
        cropPanY: Float = 0f,
        isQueueGenerated: Boolean = false,
        coverShapeType: String? = null,
        coverShapeDetail1: Float? = null,
        coverShapeDetail2: Float? = null,
        coverShapeDetail3: Float? = null,
        coverShapeDetail4: Float? = null,
        source: String = "LOCAL",
        smartRuleKey: String? = null,
        onServer: Boolean = false,
        onJellyfin: Boolean = false,
        /** The server for [onServer]; null picks the one holding most of [songIds]. */
        serverAccountId: String? = null,
        /** Whether [playlistCreation] reports it; false when the caller tells the user itself. */
        notifyCreated: Boolean = true,
        onCreated: () -> Unit = {}
    ) {
        fun report(state: PlaylistCreation) {
            if (notifyCreated) _playlistCreation.value = state
        }
        report(PlaylistCreation.SAVING)
        launchSave(onFailed = { report(PlaylistCreation.FAILED) }) {
            var savedCoverPath: String? = null

            if (coverImageUri != null) {
                val imageId = UUID.randomUUID().toString()
                savedCoverPath = saveCoverImageToInternalStorage(
                    Uri.parse(coverImageUri),
                    imageId,
                    cropScale,
                    cropPanX,
                    cropPanY
                )
            }
            val savedIcon = coverIcon?.let { savedIconName(it) ?: DEFAULT_PLAYLIST_ICON }

            val resolvedSmartRule = SmartPlaylistRule.fromStorageKey(smartRuleKey)
            val resolvedSongIds = if (resolvedSmartRule != null) {
                playlistContents.smartPlaylistSongIds(resolvedSmartRule)
            } else {
                songIds
            }
            // A smart playlist is rebuilt here, so it can't live on the server.
            val serverAccountId = if (onServer && resolvedSmartRule == null) {
                serverAccountId ?: serverPlaylists.accountForNewPlaylist(resolvedSongIds)
            } else {
                null
            }
            val createOnServer = serverAccountId != null
            val createOnJellyfin = !createOnServer && onJellyfin && resolvedSmartRule == null &&
                jellyfinPlaylists.isAvailable.value
            val serverSongIds = when {
                serverAccountId != null -> serverPlaylists.serverSongsOnly(serverAccountId, resolvedSongIds)
                createOnJellyfin -> jellyfinPlaylists.serverSongsOnly(resolvedSongIds)
                else -> resolvedSongIds
            }
            val resolvedSource = when {
                resolvedSmartRule != null -> resolvedSmartRule.toPlaylistSource()
                createOnServer -> NavidromePlaylistWriteBack.PLAYLIST_SOURCE
                createOnJellyfin -> JellyfinPlaylistWriteBack.PLAYLIST_SOURCE
                else -> source
            }
            val customId = when {
                serverAccountId != null -> serverPlaylists.newPendingPlaylistId(serverAccountId)
                createOnJellyfin -> jellyfinPlaylists.newPendingPlaylistId()
                else -> null
            }

            // A playlist on a server takes none of them.
            if (customId == null) musicRepository.saveStreamedSongs(songs)
            playlistPreferencesRepository.createPlaylist(
                name = name,
                songIds = serverSongIds,
                customId = customId,
                isQueueGenerated = isQueueGenerated,
                coverImageUri = savedCoverPath,
                coverColorArgb = coverColor,
                coverIconName = savedIcon,
                coverShapeType = coverShapeType,
                coverShapeDetail1 = coverShapeDetail1,
                coverShapeDetail2 = coverShapeDetail2,
                coverShapeDetail3 = coverShapeDetail3,
                coverShapeDetail4 = coverShapeDetail4,
                source = resolvedSource
            )
            if (customId != null) {
                if (createOnServer) serverPlaylists.enqueueCreate(customId) else jellyfinPlaylists.enqueueCreate(customId)
                showSongsNotOnServer(resolvedSongIds.size - serverSongIds.size)
            }
            report(PlaylistCreation.CREATED)
            onCreated()
        }
    }

    /** Whether [playlistId] isn't a server playlist the account can't change, or one of a switched-off server. */
    private fun canEditOnServer(playlistId: String): Boolean =
        serverPlaylists.canEdit(playlistId) && jellyfinPlaylists.canEdit(playlistId) && !isOnSwitchedOffServer(playlistId)

    private fun isOnSwitchedOffServer(playlistId: String): Boolean =
        navidromeAccountsLoader.openOrNull()?.isSwitchedOffPlaylist(playlistId) == true

    /**
     * Runs [edit] and queues the matching changes for the Navidrome/Subsonic and Jellyfin
     * playlists among [playlistIds].
     *
     * @return how many added songs were taken back out because they aren't on that server.
     */
    private suspend fun trackServerEdits(playlistIds: Collection<String>, edit: suspend () -> Unit): Int {
        var notOnJellyfin = 0
        val notOnSubsonic = serverPlaylists.trackEdits(playlistIds) {
            notOnJellyfin = jellyfinPlaylists.trackEdits(playlistIds, edit)
        }
        return notOnSubsonic + notOnJellyfin
    }

    /** Whether the user can change [playlist]'s songs: not smart, and not read-only on its server. */
    private fun isSongListEditable(playlist: Playlist): Boolean = isSongListEditable(playlist.id, playlist.source)

    private fun isSongListEditable(playlistId: String, source: String): Boolean =
        !isSmartPlaylistSource(source) && canEditOnServer(playlistId)

    private fun showSongsNotOnServer(count: Int) {
        if (count <= 0) return
        Toast.makeText(
            context,
            context.resources.getQuantityString(R.plurals.subsonic_playlist_songs_not_on_server, count, count),
            Toast.LENGTH_SHORT
        ).show()
    }

    /** Says why [playlistId], a server playlist, can't be changed or deleted. */
    private fun showReadOnlyServerPlaylist(playlistId: String) {
        val message = if (isOnSwitchedOffServer(playlistId)) {
            R.string.navidrome_accounts_playlist_server_off
        } else {
            R.string.subsonic_playlist_read_only
        }
        Toast.makeText(context, context.getString(message), Toast.LENGTH_SHORT).show()
    }

    /** The name to store for [icon], with a picked image saved first; null when it can't be used. */
    private suspend fun savedIconName(icon: String): String? =
        if (isPickedPlaylistIcon(icon)) savePlaylistIcon(context, icon) else icon

    suspend fun saveCoverImageToInternalStorage(
        uri: Uri,
        uniqueId: String,
        cropScale: Float,
        cropPanX: Float,
        cropPanY: Float
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                val source = if (uri.scheme == null || uri.scheme == "file") {
                    ImageDecoder.createSource(File(uri.path.orEmpty()))
                } else {
                    ImageDecoder.createSource(context.contentResolver, uri)
                }
                val originalBitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                    val (width, height) = playlistCoverDecodeSize(info.size.width, info.size.height, cropScale)
                    decoder.setTargetSize(width, height)
                    decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                }

                val targetSize = PLAYLIST_COVER_SIZE

                val targetBitmap = Bitmap.createBitmap(targetSize, targetSize, Bitmap.Config.ARGB_8888)
                val canvas = android.graphics.Canvas(targetBitmap)

                val bitmapWidth = originalBitmap.width.toFloat()
                val bitmapHeight = originalBitmap.height.toFloat()
                val bitmapRatio = bitmapWidth / bitmapHeight

                val (baseWidth, baseHeight) = if (bitmapRatio > 1f) {
                    targetSize * bitmapRatio to targetSize.toFloat()
                } else {
                    targetSize.toFloat() to targetSize / bitmapRatio
                }

                val scaledWidth = baseWidth * cropScale
                val scaledHeight = baseHeight * cropScale

                val panPxX = cropPanX * targetSize
                val panPxY = cropPanY * targetSize

                val dx = (targetSize - scaledWidth) / 2f + panPxX
                val dy = (targetSize - scaledHeight) / 2f + panPxY

                val matrix = android.graphics.Matrix()
                matrix.postScale(scaledWidth / bitmapWidth, scaledHeight / bitmapHeight)
                matrix.postTranslate(dx, dy)

                canvas.drawBitmap(originalBitmap, matrix, null)

                val fileName = "playlist_cover_$uniqueId.jpg"
                val file = File(context.filesDir, fileName)
                FileOutputStream(file).use { out ->
                    targetBitmap.compress(Bitmap.CompressFormat.JPEG, 90, out)
                }

                if (originalBitmap != targetBitmap) originalBitmap.recycle()

                file.absolutePath
            } catch (e: Exception) {
                Timber.e(e, "Could not save a playlist cover")
                null
            } catch (e: OutOfMemoryError) {
                // The playlist matters more than its cover and is saved without one.
                Timber.e(e, "No memory for a playlist cover")
                null
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        if (isFolderPlaylistId(playlistId)) return
        launchSave {
            // Its own page is closing and shouldn't say on the way out that the playlist is missing.
            if (isOpenPlaylist(playlistId)) openPlaylistJob?.cancel()
            deletePlaylistsHereAndOnServer(listOf(playlistId)).firstOrNull()?.let(::showReadOnlyServerPlaylist)
        }
    }

    /** @return the ones of [playlistIds] that stay: server playlists that can't be deleted now. */
    private suspend fun deletePlaylistsHereAndOnServer(playlistIds: List<String>): List<String> {
        val (subsonic, others) = playlistIds.map { playlistPreferencesRepository.currentPlaylistId(it) }
            .partition(serverPlaylists::isServerPlaylist)
        val (jellyfin, local) = others.partition(jellyfinPlaylists::isServerPlaylist)
        local.forEach { playlistPreferencesRepository.deletePlaylist(it) }
        return serverPlaylists.deletePlaylists(subsonic) + jellyfinPlaylists.deletePlaylists(jellyfin)
    }

    /** Makes a playlist of the M3U file at [uri] and tells the user what became of it. */
    fun importM3u(uri: Uri) {
        launchSave {
            var failure = R.string.import_list_read_failed
            val message = try {
                val file = m3uManager.parseM3u(uri)
                failure = R.string.import_list_create_failed
                createImportedPlaylist(file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error importing M3U")
                e.userText(failure).resolve(context)
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    private suspend fun createImportedPlaylist(file: M3uFile): String {
        val songIds = file.content.songIds
        val missing = file.content.unmatchedEntries.size
        if (songIds.isEmpty()) {
            return context.getString(if (missing == 0) R.string.import_list_empty else R.string.m3u_import_none_found)
        }
        val name = file.name ?: context.getString(R.string.import_list_default_name)
        playlistPreferencesRepository.createPlaylist(name, songIds)
        if (missing == 0) return context.getString(R.string.import_list_created, name)
        val total = songIds.size + missing
        return context.resources.getQuantityString(R.plurals.m3u_import_partial, total, name, songIds.size, total)
    }

    /** Writes [playlist] to the file at [uri] and tells the user what became of it. */
    fun exportM3u(playlist: Playlist, uri: Uri) {
        launchSave {
            val message = try {
                val songs = musicRepository.getSongsByIds(playlist.songIds).first()
                withContext(Dispatchers.IO) {
                    val m3uContent = m3uManager.generateM3u(playlist, songs)
                    context.contentResolver.openReplacingOutputStream(uri).bufferedWriter().use { writer ->
                        writer.write(m3uContent)
                    }
                }
                val total = playlist.songIds.size
                if (songs.size == total) {
                    context.getString(R.string.m3u_export_done, playlist.name)
                } else {
                    context.resources.getQuantityString(
                        R.plurals.m3u_export_partial, total, playlist.name, songs.size, total
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error exporting M3U")
                context.getString(R.string.m3u_export_failed, playlist.name)
            }
            Toast.makeText(context, message, Toast.LENGTH_LONG).show()
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        if (isFolderPlaylistId(playlistId)) return
        if (!canEditOnServer(playlistId)) {
            showReadOnlyServerPlaylist(playlistId)
            return
        }
        launchSave {
            trackServerEdits(listOf(playlistId)) {
                playlistPreferencesRepository.renamePlaylist(playlistId, newName)
            }
        }
    }

    fun updatePlaylistParameters(
        playlistId: String,
        name: String,
        coverImageUri: String?,
        coverColor: Int?,
        coverIcon: String?,
        cropScale: Float,
        cropPanX: Float,
        cropPanY: Float,
        coverShapeType: String?,
        coverShapeDetail1: Float?,
        coverShapeDetail2: Float?,
        coverShapeDetail3: Float?,
        coverShapeDetail4: Float?
    ) {
        if (isFolderPlaylistId(playlistId)) return

        launchSave {
            val savedIcon = coverIcon?.let { savedIconName(it) }
            // Everything but a new cover first: a large photo takes a while to prepare.
            val previous = editStoredPlaylist(playlistId) { stored ->
                stored.copy(
                    // A read-only server playlist keeps the server's name; its cover is ours to change.
                    name = if (canEditOnServer(stored.id)) name.trim().ifEmpty { stored.name } else stored.name,
                    coverImageUri = if (coverImageUri == null) null else stored.coverImageUri,
                    coverColorArgb = coverColor,
                    // An image that can't be used changes nothing.
                    coverIconName = savedIcon ?: coverIcon?.let { stored.coverIconName ?: DEFAULT_PLAYLIST_ICON },
                    coverShapeType = coverShapeType,
                    coverShapeDetail1 = coverShapeDetail1,
                    coverShapeDetail2 = coverShapeDetail2,
                    coverShapeDetail3 = coverShapeDetail3,
                    coverShapeDetail4 = coverShapeDetail4
                )
            }
            if (previous == null) {
                playlistPreferencesRepository.deleteUnusedIcon(savedIcon)
                return@launchSave
            }
            playlistPreferencesRepository.deleteUnusedIcon(previous.coverIconName)

            if (coverImageUri != null) {
                val isNewImage = coverImageUri != previous.coverImageUri
                val isAdjusted = cropScale != 1f || cropPanX != 0f || cropPanY != 0f
                if (!isNewImage && !isAdjusted) return@launchSave
                val newPath = saveCoverImageToInternalStorage(
                    Uri.parse(coverImageUri),
                    UUID.randomUUID().toString(),
                    cropScale,
                    cropPanX,
                    cropPanY
                ) ?: return@launchSave
                if (editStoredPlaylist(playlistId) { it.copy(coverImageUri = newPath) } == null) {
                    deleteSavedCover(newPath)
                    return@launchSave
                }
            }
            deleteSavedCover(previous.coverImageUri)
        }
    }

    /** @return the playlist from before the change, or null when it no longer exists. */
    private suspend fun editStoredPlaylist(playlistId: String, change: PlaylistChange): Playlist? {
        var edit: PlaylistEdit? = null
        trackServerEdits(listOf(playlistId)) {
            edit = playlistPreferencesRepository.editPlaylist(playlistId, change = change)
        }
        return edit?.before
    }

    /** Deletes a cover [saveCoverImageToInternalStorage] made; any other image isn't the app's to delete. */
    private suspend fun deleteSavedCover(path: String?) {
        if (path == null || !path.contains("playlist_cover_")) return
        withContext(Dispatchers.IO) { runCatching { File(path).delete() } }
    }

    /** Runs [edit] on the songs of [playlistId], here and on its server, unless they can't be changed. */
    private fun editPlaylistSongs(playlistId: String, edit: suspend () -> Unit) {
        if (isFolderPlaylistId(playlistId)) return
        launchSave {
            val isLocked = playlistPreferencesRepository.getPlaylistOnce(playlistId)?.let { !isSongListEditable(it) }
            if (isLocked != false) return@launchSave
            showSongsNotOnServer(trackServerEdits(listOf(playlistId), edit))
        }
    }

    /** Adds [added] to [playlistId] and takes every copy of [removed] out, in one change. */
    fun updateSongsInPlaylist(playlistId: String, added: List<String>, removed: Set<String>) {
        if (added.isEmpty() && removed.isEmpty()) return
        editPlaylistSongs(playlistId) {
            playlistPreferencesRepository.updateSongsInPlaylist(playlistId, added, removed)
        }
    }

    /**
     * Adds [song] to the playlists [addTo] and takes every copy of it out of [removeFrom]. Other
     * playlists aren't touched, so what changed in them since the choice was made stays.
     */
    fun updatePlaylistsOfSong(
        song: Song,
        addTo: Set<String>,
        removeFrom: Set<String>,
        onSaved: () -> Unit = {}
    ) {
        launchSave {
            val locked = lockedPlaylistIds()
            val targetIds = addTo - locked
            if (targetIds.isNotEmpty()) musicRepository.saveStreamedSongs(listOf(song))
            val notOnServer = trackServerEdits((addTo + removeFrom) - locked) {
                targetIds.forEach { playlistPreferencesRepository.addSongsToPlaylist(it, listOf(song.id)) }
                (removeFrom - locked).forEach { playlistPreferencesRepository.removeSongFromPlaylist(it, song.id) }
            }
            showSongsNotOnServer(notOnServer)
            onSaved()
        }
    }

    /** The playlists whose songs the user can't change. */
    private suspend fun lockedPlaylistIds(): Set<String> = playlistPreferencesRepository.getPlaylistRowsOnce()
        .filterNot { isSongListEditable(it.id, it.source) }
        .mapTo(HashSet()) { it.id }

    /** Adds [songs] to each of [playlistIds]; [onSaved] is called once they are saved. */
    fun addSongsToPlaylists(songs: List<Song>, playlistIds: List<String>, onSaved: () -> Unit = {}) {
        launchSave {
            val songIds = songs.map { it.id }
            val targetIds = playlistIds - lockedPlaylistIds()
            if (targetIds.isNotEmpty()) musicRepository.saveStreamedSongs(songs)
            val notOnServer = trackServerEdits(targetIds) {
                targetIds.forEach { playlistId ->
                    playlistPreferencesRepository.addSongsToPlaylist(playlistId, songIds)
                }
            }
            showSongsNotOnServer(notOnServer)
            onSaved()
        }
    }

    /** Takes [songId] out of [playlistId]: its [copy]-th copy, counted from 0, or every copy when null. */
    fun removeSongFromPlaylist(playlistId: String, songId: String, copy: Int? = null) =
        editPlaylistSongs(playlistId) {
            playlistPreferencesRepository.removeSongFromPlaylist(playlistId, songId, copy)
        }

    /**
     * Saves the order [shownSongIds] of the songs [playlistId] shows, which becomes its own order.
     * The result tells whether it was saved.
     */
    fun reorderSongsInPlaylist(playlistId: String, shownSongIds: List<String>): Deferred<Boolean> {
        val result = CompletableDeferred<Boolean>()
        val currentPlaylist = _uiState.value.currentPlaylistDetails?.takeIf { it.id == playlistId }
        if (currentPlaylist == null || isFolderPlaylistId(playlistId) || !isSongListEditable(currentPlaylist)) {
            result.complete(false)
            return result
        }
        launchSave {
            var isSaved = false
            try {
                trackServerEdits(listOf(playlistId)) {
                    isSaved = playlistPreferencesRepository.reorderSongsInPlaylist(playlistId, shownSongIds) != null
                }
                if (isSaved) playlistPreferencesRepository.setPlaylistSongOrderMode(playlistId, PLAYLIST_MANUAL_ORDER)
            } finally {
                result.complete(isSaved)
            }
        }
        return result
    }

    fun sortPlaylists(sortOption: SortOption) {
        if (_uiState.value.currentPlaylistSortOption.storageKey == sortOption.storageKey) {
            return
        }

        _uiState.update { it.copy(currentPlaylistSortOption = sortOption) }

        val currentPlaylists = _uiState.value.playlists
        val sortedPlaylists = sortPlaylistsList(currentPlaylists, sortOption)

        _uiState.update { it.copy(playlists = sortedPlaylists.toImmutableList()) }

        viewModelScope.launch {
            playlistPreferencesRepository.setPlaylistsSortOption(sortOption.storageKey)
        }
    }

    /** Saves the custom order of the playlists; [playlistIds] are the ones the user sees. */
    fun reorderPlaylists(playlistIds: List<String>) {
        launchSave(onFailed = {
            Toast.makeText(context, context.getString(R.string.custom_order_save_failed), Toast.LENGTH_SHORT).show()
        }) {
            playlistPreferencesRepository.reorderPlaylists(playlistIds)
        }
    }

    /** Sorts the open playlist by [sortOption], or puts it back in its own order. */
    fun sortPlaylistSongs(sortOption: SortOption) {
        val playlistId = _uiState.value.currentPlaylistDetails?.id ?: return
        val mode = if (sortOption == SortOption.SongDefaultOrder) PLAYLIST_MANUAL_ORDER else sortOption.storageKey
        viewModelScope.launch {
            playlistPreferencesRepository.setPlaylistSongOrderMode(playlistId, mode)
        }
    }

    private fun isFolderPlaylistId(playlistId: String): Boolean =
        playlistId.startsWith(FOLDER_PLAYLIST_PREFIX)

    private fun findFolder(
        targetPath: String,
        folders: List<com.pixel.player.data.model.MusicFolder>
    ): com.pixel.player.data.model.MusicFolder? {
        val queue: ArrayDeque<com.pixel.player.data.model.MusicFolder> = ArrayDeque(folders)
        while (queue.isNotEmpty()) {
            val folder = queue.removeFirst()
            if (folder.path == targetPath) {
                return folder
            }
            folder.subFolders.forEach { queue.addLast(it) }
        }
        return null
    }

    private fun com.pixel.player.data.model.MusicFolder.collectAllSongs(): List<Song> {
        return songs + subFolders.flatMap { it.collectAllSongs() }
    }

    private fun sortPlaylistsList(
        playlists: List<com.pixel.player.data.model.Playlist>,
        sortOption: SortOption
    ): List<com.pixel.player.data.model.Playlist> {
        val nameOrder = foldedNameOrder()
        return when (sortOption) {
            SortOption.PlaylistNameAZ -> playlists.sortedWith(
                compareBy<com.pixel.player.data.model.Playlist, String>(nameOrder) { it.name }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
            SortOption.PlaylistNameZA -> playlists.sortedWith(
                compareByDescending<com.pixel.player.data.model.Playlist, String>(nameOrder) { it.name }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
            SortOption.PlaylistDateCreated -> playlists.sortedWith(
                compareByDescending<com.pixel.player.data.model.Playlist> { it.createdAt }
                    .thenBy(nameOrder) { it.name }
                    .thenBy { it.id }
            )
            SortOption.PlaylistDateCreatedAsc -> playlists.sortedWith(
                compareBy<com.pixel.player.data.model.Playlist> { it.createdAt }
                    .thenBy(nameOrder) { it.name }
                    .thenBy { it.id }
            )
            SortOption.PlaylistCustomOrder ->
                playlists.inCustomOrder(playlistsCustomOrder, { it.id }, { it.createdAt })
            else -> playlists.sortedWith(
                compareBy<com.pixel.player.data.model.Playlist, String>(nameOrder) { it.name }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
        }
    }

    /**
     * Delete multiple playlists in batch
     */
    fun deletePlaylistsInBatch(playlistIds: List<String>) {
        launchSave {
            deletePlaylistsHereAndOnServer(playlistIds.filterNot(::isFolderPlaylistId))
                .firstOrNull()
                ?.let(::showReadOnlyServerPlaylist)
        }
    }

    /**
     * Get all playlists with their song data for bulk operations
     */
    suspend fun getPlaylistsWithSongs(playlistIds: List<String>): List<Pair<Playlist, List<Song>>> {
        return try {
            val selectedPlaylists = _uiState.value.playlists.filter { it.id in playlistIds }
            selectedPlaylists.map { playlist ->
                val songs = musicRepository.getSongsByIds(playlist.songIds).first()
                playlist to songs
            }
        } catch (e: Exception) {
            Timber.tag("PlaylistViewModel").e(e, "Error getting playlists with songs")
            emptyList()
        }
    }

    /**
     * Share all selected playlists as M3U files in a ZIP
     */
    fun shareSelectedPlaylistsAsZip(playlistIds: List<String>, activity: android.app.Activity?) {
        if (activity == null) {
            Timber.tag("PlaylistViewModel").w("Activity is null, cannot share")
            return
        }

        viewModelScope.launch {
            try {
                Timber.tag("PlaylistViewModel").d("Starting share of ${playlistIds.size} playlists")
                val playlistsWithSongs = getPlaylistsWithSongs(playlistIds)

                if (playlistsWithSongs.isEmpty()) {
                    Timber.tag("PlaylistViewModel").w("No playlists found to share")
                    Toast.makeText(context, context.getString(R.string.playlist_none_to_share), Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val sharePayload = withContext(Dispatchers.IO) {
                    val file: File
                    val fileName: String
                    val mimeType: String

                    if (playlistsWithSongs.size == 1) {
                        val (playlist, songs) = playlistsWithSongs.first()
                        val m3uContent = m3uManager.generateM3u(playlist, songs)
                        val sanitizedName = sanitizeFileName(playlist.name)
                        fileName = "$sanitizedName.m3u"
                        file = File(context.cacheDir, fileName)
                        file.writeText(m3uContent)
                        mimeType = "audio/mpegurl"
                        Timber.tag("PlaylistViewModel").d("Created M3U file: ${file.absolutePath}, size: ${file.length()} bytes")
                    } else {
                        val firstPlaylistName = sanitizeFileName(playlistsWithSongs.first().first.name)
                        val zipFileName = "Playlists_${firstPlaylistName}_and_${playlistsWithSongs.size - 1}_more.zip"
                        file = File(context.cacheDir, zipFileName)
                        FileOutputStream(file).use { outputStream ->
                            java.util.zip.ZipOutputStream(outputStream).use { zipOut ->
                                val usedNames = mutableSetOf<String>()
                                playlistsWithSongs.forEach { (playlist, songs) ->
                                    val m3uContent = m3uManager.generateM3u(playlist, songs)
                                    val baseName = sanitizeFileName(playlist.name)
                                    var entryName = "$baseName.m3u"
                                    var counter = 1
                                    while (usedNames.contains(entryName)) {
                                        entryName = "${baseName}_$counter.m3u"
                                        counter++
                                    }
                                    usedNames.add(entryName)

                                    val entry = java.util.zip.ZipEntry(entryName)
                                    zipOut.putNextEntry(entry)
                                    zipOut.write(m3uContent.toByteArray())
                                    zipOut.closeEntry()
                                }
                            }
                        }

                        fileName = zipFileName
                        mimeType = "application/zip"
                        Timber.tag("PlaylistViewModel").d("Created ZIP file: ${file.absolutePath}, size: ${file.length()} bytes")
                    }

                    val contentUri = androidx.core.content.FileProvider.getUriForFile(
                        context,
                        "${context.packageName}.provider",
                        file
                    )
                    Triple(fileName, mimeType, contentUri)
                }
                val (shareFileName, shareMimeType, uri) = sharePayload

                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                    type = shareMimeType
                    putExtra(Intent.EXTRA_STREAM, uri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }

                Timber.tag("PlaylistViewModel").d("Launching share intent for: $shareFileName")
                activity.startActivity(Intent.createChooser(shareIntent, context.getString(R.string.playlist_share_chooser_title)))
                val n = playlistsWithSongs.size
                val sharingMsg = context.resources.getQuantityString(R.plurals.sharing_playlists_message, n, n)
                Toast.makeText(context, sharingMsg, Toast.LENGTH_SHORT).show()

            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error sharing playlists")
                Toast.makeText(context, context.getString(R.string.playlist_share_failed, e.message ?: ""), Toast.LENGTH_LONG).show()
            }
        }
    }

    /**
     * Merge multiple playlists into one new playlist
     * @param playlistIds List of playlist IDs to merge
     * @param newPlaylistName Name for the merged playlist
     */
    fun mergePlaylistsIntoOne(playlistIds: List<String>, newPlaylistName: String) {
        if (playlistIds.isEmpty() || newPlaylistName.isEmpty()) return

        viewModelScope.launch {
            try {
                val currentPlaylists = _uiState.value.playlists

                val allSongs = mutableSetOf<String>()
                playlistIds.forEach { playlistId ->
                    val playlist = currentPlaylists.find { it.id == playlistId }
                    if (playlist != null) {
                        allSongs.addAll(playlist.songIds)
                    }
                }

                val newPlaylist = Playlist(
                    id = UUID.randomUUID().toString(),
                    name = newPlaylistName,
                    songIds = allSongs.toList(),
                    createdAt = System.currentTimeMillis(),
                    lastModified = System.currentTimeMillis(),
                    isQueueGenerated = false
                )

                playlistPreferencesRepository.createPlaylist(
                    name = newPlaylistName,
                    songIds = allSongs.toList(),
                    isQueueGenerated = false
                )

                Timber.tag("PlaylistViewModel").d("Successfully merged ${playlistIds.size} playlists into '$newPlaylistName' with ${allSongs.size} total unique songs")

            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error merging playlists")
            }
        }
    }

    /**
     * Export selected playlists as M3U files to device storage
     */
    fun exportPlaylistsAsM3u(playlistIds: List<String>) {
        if (playlistIds.isEmpty()) return

        viewModelScope.launch {
            try {
                Timber.tag("PlaylistViewModel").d("Starting export of ${playlistIds.size} playlists")
                val playlistsWithSongs = getPlaylistsWithSongs(playlistIds)
                if (playlistsWithSongs.isEmpty()) {
                    Timber.tag("PlaylistViewModel").w("No playlists found to export")
                    Toast.makeText(context, context.getString(R.string.playlist_none_to_export), Toast.LENGTH_SHORT).show()
                    return@launch
                }

                val exportDir = withContext(Dispatchers.IO) {
                    val musicDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_MUSIC)
                    if (!musicDir.exists()) {
                        musicDir.mkdirs()
                    }

                    val targetDir = File(musicDir, "PixelPlayer Exports")
                    if (!targetDir.exists()) {
                        targetDir.mkdirs()
                    }

                    playlistsWithSongs.forEach { (playlist, songs) ->
                        val m3uContent = m3uManager.generateM3u(playlist, songs)
                        val baseName = sanitizeFileName(playlist.name)
                        var file = File(targetDir, "$baseName.m3u")
                        var counter = 1
                        while (file.exists()) {
                            file = File(targetDir, "${baseName}_$counter.m3u")
                            counter++
                        }
                        file.writeText(m3uContent)
                        Timber.tag("PlaylistViewModel").d("Exported playlist '${playlist.name}' to ${file.absolutePath}")
                    }
                    targetDir
                }

                Timber.tag("PlaylistViewModel").d("Successfully exported ${playlistIds.size} playlists to $exportDir")
                val count = playlistsWithSongs.size
                val folderLabel = context.getString(R.string.playlist_export_folder_display)
                val exportedMsg = context.resources.getQuantityString(R.plurals.exported_playlists_message, count, count, folderLabel)
                Toast.makeText(context, exportedMsg, Toast.LENGTH_SHORT).show()

            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error exporting playlists")
                Toast.makeText(context, context.getString(R.string.playlist_export_failed, e.message ?: ""), Toast.LENGTH_SHORT).show()
            }
        }
    }
}
