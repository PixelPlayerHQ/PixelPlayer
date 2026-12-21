package com.lostf1sh.pixelplayeross.presentation.viewmodel

import android.net.Uri
import android.content.Intent
import android.widget.Toast
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.DailyMixManager
import com.lostf1sh.pixelplayeross.data.model.Playlist
import com.lostf1sh.pixelplayeross.data.model.SmartPlaylistRule
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SortOption
import com.lostf1sh.pixelplayeross.data.model.fromPlaylistSource
import com.lostf1sh.pixelplayeross.data.model.isSmartPlaylist
import com.lostf1sh.pixelplayeross.data.model.toPlaylistSource
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccountSummary
import com.lostf1sh.pixelplayeross.data.navidrome.playlist.NavidromePlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.playlist.M3uManager
import com.lostf1sh.pixelplayeross.data.playlist.SmartPlaylistBuilder
import com.lostf1sh.pixelplayeross.data.preferences.PlaylistPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import java.io.OutputStreamWriter
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.os.Build
import android.provider.MediaStore
import com.lostf1sh.pixelplayeross.R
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

data class PlaylistUiState(
    val playlists: ImmutableList<Playlist> = persistentListOf(),
    val currentPlaylistSongs: List<Song> = emptyList(),
    val currentPlaylistDetails: Playlist? = null,
    val isLoading: Boolean = false,
    val playlistNotFound: Boolean = false,

    val currentPlaylistSortOption: SortOption = SortOption.PlaylistNameAZ,
    val currentPlaylistSongsSortOption: SortOption = SortOption.SongTitleAZ,
    val playlistSongsOrderMode: PlaylistSongsOrderMode = PlaylistSongsOrderMode.Sorted(SortOption.SongTitleAZ),
    val playlistOrderModes: Map<String, PlaylistSongsOrderMode> = emptyMap(),
    val isPlaylistSearchEnabled: Boolean = true,
)

sealed class PlaylistSongsOrderMode {
    object Manual : PlaylistSongsOrderMode()
    data class Sorted(val option: SortOption) : PlaylistSongsOrderMode()
}

@HiltViewModel
class PlaylistViewModel @Inject constructor(
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val musicRepository: MusicRepository,
    private val dailyMixManager: DailyMixManager,
    private val m3uManager: M3uManager,
    private val serverPlaylists: NavidromePlaylistWriteBack,
    private val jellyfinPlaylists: JellyfinPlaylistWriteBack,
    @ApplicationContext private val context: Context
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

    private val _playlistCreationEvent = MutableSharedFlow<Boolean>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val playlistCreationEvent: SharedFlow<Boolean> = _playlistCreationEvent.asSharedFlow()

    companion object {
        const val FOLDER_PLAYLIST_PREFIX = "folder_playlist:"
        private const val MANUAL_ORDER_MODE = "manual"
        private const val SMART_PLAYLIST_MAX_ITEMS = 100

        fun sanitizeFileName(name: String): String {
            val sanitized = name.replace(Regex("[\\\\/:*?\"<>|\\s]+"), "_").trim('_')
            return sanitized.ifEmpty { "Playlist" }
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
        observePlaylistOrderModes()
        observePlaylistSearchEnabled()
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

    private fun observePlaylistOrderModes() {
        viewModelScope.launch {
            playlistPreferencesRepository.playlistSongOrderModesFlow.collect { storedModes ->
                val resolvedModes = storedModes.mapValues { (_, value) ->
                    decodeOrderMode(value)
                }
                _uiState.update { it.copy(playlistOrderModes = resolvedModes) }
            }
        }
    }

    private fun loadPlaylistsAndInitialSortOption() {
        viewModelScope.launch {
            val initialSortOptionName = playlistPreferencesRepository.playlistsSortOptionFlow.first()
            val initialSortOption = resolvePlaylistSortOption(initialSortOptionName)
            _uiState.update { it.copy(currentPlaylistSortOption = initialSortOption) }

            playlistPreferencesRepository.userPlaylistsFlow.collect { playlists ->
                val currentSortOption =
                    _uiState.value.currentPlaylistSortOption
                val sortedPlaylists = sortPlaylistsList(playlists, currentSortOption)
                _uiState.update { it.copy(playlists = sortedPlaylists.toImmutableList()) }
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

    fun loadPlaylistDetails(playlistId: String) {
        viewModelScope.launch {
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
                if (isFolderPlaylistId(playlistId)) {
                    val folderPath = Uri.decode(playlistId.removePrefix(FOLDER_PLAYLIST_PREFIX))
                    val folders = musicRepository.getMusicFolders().first()
                    val folder = findFolder(folderPath, folders)

                    if (folder != null) {
                        val songsList = withContext(Dispatchers.IO) {
                            val rawSongs = folder.collectAllSongs()
                            if (rawSongs.any { it.contentUriString.isBlank() }) {
                                musicRepository.getSongsByIds(rawSongs.map { it.id }).first()
                            } else {
                                rawSongs
                            }
                        }
                        val pseudoPlaylist = Playlist(
                            id = playlistId,
                            name = folder.name,
                            songIds = songsList.map { it.id }
                        )

                        val folderSortOption = _uiState.value.currentPlaylistSongsSortOption
                        val sortedFolderSongs = withContext(Dispatchers.Default) {
                            applySortToSongs(songsList, folderSortOption)
                        }
                        _uiState.update {
                            it.copy(
                                currentPlaylistDetails = pseudoPlaylist,
                                currentPlaylistSongs = sortedFolderSongs,
                                playlistSongsOrderMode = PlaylistSongsOrderMode.Sorted(folderSortOption),
                                isLoading = false,
                                playlistNotFound = false
                            )
                        }
                    } else {
                        Timber.tag("PlaylistVM").w("Folder playlist with path $folderPath not found.")
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                playlistNotFound = true,
                                currentPlaylistDetails = null,
                                currentPlaylistSongs = emptyList()
                            )
                        }
                    }
                } else {
                    val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                        .find { it.id == playlistId }

                    if (playlist != null) {
                        val playlistForDisplay = refreshSmartPlaylistIfNeeded(playlist)
                        val orderMode = _uiState.value.playlistOrderModes[playlistId]
                            ?: PlaylistSongsOrderMode.Manual

                        val songsList: List<Song> = withContext(kotlinx.coroutines.Dispatchers.IO) {
                            musicRepository.getSongsByIds(playlistForDisplay.songIds).first()
                        }

                        val orderedSongs = when (orderMode) {
                            is PlaylistSongsOrderMode.Sorted -> withContext(Dispatchers.Default) {
                                applySortToSongs(songsList, orderMode.option)
                            }
                            PlaylistSongsOrderMode.Manual -> songsList
                        }

                        _uiState.update {
                            it.copy(
                                currentPlaylistDetails = playlistForDisplay,
                                currentPlaylistSongs = orderedSongs,
                                currentPlaylistSongsSortOption = (orderMode as? PlaylistSongsOrderMode.Sorted)?.option
                                    ?: it.currentPlaylistSongsSortOption,
                                playlistSongsOrderMode = orderMode,
                                playlistOrderModes = it.playlistOrderModes + (playlistId to orderMode),
                                isLoading = false,
                                playlistNotFound = false
                            )
                        }
                    } else {
                        Timber.tag("PlaylistVM").w("Playlist with id $playlistId not found.")
                        _uiState.update {
                            it.copy(
                                isLoading = false,
                                playlistNotFound = true,
                                currentPlaylistDetails = null,
                                currentPlaylistSongs = emptyList()
                            )
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag("PlaylistVM").e(e, "Error loading playlist details for id $playlistId")
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        playlistNotFound = true,
                        currentPlaylistDetails = null,
                        currentPlaylistSongs = emptyList()
                    )
                }
            }
        }
    }

    fun createPlaylist(
        name: String,
        coverImageUri: String? = null,
        coverColor: Int? = null,
        coverIcon: String? = null,
        songIds: List<String> = emptyList(),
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
        serverAccountId: String? = null
    ) {
        viewModelScope.launch {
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

            val resolvedSmartRule = SmartPlaylistRule.fromStorageKey(smartRuleKey)
            val resolvedSongIds = if (resolvedSmartRule != null) {
                buildSmartPlaylistSongIds(
                    rule = resolvedSmartRule,
                    limit = SMART_PLAYLIST_MAX_ITEMS
                )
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

            playlistPreferencesRepository.createPlaylist(
                name = name,
                songIds = serverSongIds,
                customId = customId,
                isQueueGenerated = isQueueGenerated,
                coverImageUri = savedCoverPath,
                coverColorArgb = coverColor,
                coverIconName = coverIcon,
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
            _playlistCreationEvent.emit(true)
        }
    }

    /** Whether [playlistId] isn't a server playlist the account can't change. */
    private fun canEditOnServer(playlistId: String): Boolean =
        serverPlaylists.canEdit(playlistId) && jellyfinPlaylists.canEdit(playlistId)

    /**
     * Runs [edit] and queues the matching changes for the Navidrome/Subsonic and Jellyfin
     * playlists among [playlistIds] (all of them when null).
     *
     * @return how many added songs were taken back out because they aren't on that server.
     */
    private suspend fun trackServerEdits(playlistIds: Collection<String>?, edit: suspend () -> Unit): Int {
        var notOnJellyfin = 0
        val notOnSubsonic = serverPlaylists.trackEdits(playlistIds) {
            notOnJellyfin = jellyfinPlaylists.trackEdits(playlistIds, edit)
        }
        return notOnSubsonic + notOnJellyfin
    }

    /** Whether the user can change [playlist]'s songs: not smart, and not read-only on its server. */
    private fun isSongListEditable(playlist: Playlist): Boolean =
        !playlist.isSmartPlaylist && canEditOnServer(playlist.id)

    private fun showSongsNotOnServer(count: Int) {
        if (count <= 0) return
        Toast.makeText(
            context,
            context.resources.getQuantityString(R.plurals.subsonic_playlist_songs_not_on_server, count, count),
            Toast.LENGTH_SHORT
        ).show()
    }

    private fun showReadOnlyServerPlaylist() {
        Toast.makeText(context, context.getString(R.string.subsonic_playlist_read_only), Toast.LENGTH_SHORT).show()
    }

    private suspend fun buildSmartPlaylistSongIds(
        rule: SmartPlaylistRule,
        limit: Int
    ): List<String> {
        val allSongs = musicRepository.getAllSongsOnce()
        if (allSongs.isEmpty()) return emptyList()

        return SmartPlaylistBuilder.buildSongIds(
            rule = rule,
            allSongs = allSongs,
            engagements = dailyMixManager.getAllEngagementStats(),
            favoriteIds = musicRepository.getFavoriteSongIdsOnce(),
            now = System.currentTimeMillis(),
            limit = limit
        )
    }

    private suspend fun refreshSmartPlaylistIfNeeded(playlist: Playlist): Playlist {
        val smartRule = SmartPlaylistRule.fromPlaylistSource(playlist.source) ?: return playlist
        val refreshedSongIds = buildSmartPlaylistSongIds(
            rule = smartRule,
            limit = SMART_PLAYLIST_MAX_ITEMS
        )

        if (refreshedSongIds == playlist.songIds) return playlist

        val refreshedPlaylist = playlist.copy(
            songIds = refreshedSongIds,
            lastModified = System.currentTimeMillis()
        )
        playlistPreferencesRepository.updatePlaylist(refreshedPlaylist)
        return refreshedPlaylist
    }


    suspend fun saveCoverImageToInternalStorage(
        uri: Uri,
        uniqueId: String,
        cropScale: Float,
        cropPanX: Float,
        cropPanY: Float
    ): String? {
        return withContext(Dispatchers.IO) {
            try {
                val originalBitmap = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val source = when {
                        uri.scheme == "content" -> ImageDecoder.createSource(context.contentResolver, uri)
                        uri.scheme == "file" || uri.path?.startsWith("/") == true -> {
                            ImageDecoder.createSource(File(uri.path ?: ""))
                        }
                        else -> ImageDecoder.createSource(context.contentResolver, uri)
                    }
                    ImageDecoder.decodeBitmap(source) { decoder, _, _ ->
                        decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    }
                } else {
                    @Suppress("DEPRECATION")
                    if (uri.scheme == "content") {
                        MediaStore.Images.Media.getBitmap(context.contentResolver, uri)
                    } else {
                        android.graphics.BitmapFactory.decodeFile(uri.path)
                    }
                }

                if (originalBitmap == null) return@withContext null

                val targetSize = 1024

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
                Timber.e(e)
                null
            }
        }
    }

    fun deletePlaylist(playlistId: String) {
        if (isFolderPlaylistId(playlistId)) return
        viewModelScope.launch {
            deletePlaylistHereAndOnServer(playlistId)
        }
    }

    /** @return false when [playlistId] is a read-only server playlist, which stays. */
    private suspend fun deletePlaylistHereAndOnServer(playlistId: String): Boolean {
        if (serverPlaylists.isServerPlaylist(playlistId)) {
            return serverPlaylists.deletePlaylist(playlistId)
        }
        if (jellyfinPlaylists.isServerPlaylist(playlistId)) {
            return jellyfinPlaylists.deletePlaylist(playlistId)
        }
        playlistPreferencesRepository.deletePlaylist(playlistId)
        return true
    }

    fun importM3u(uri: Uri) {
        viewModelScope.launch {
            try {
                val (name, songIds) = m3uManager.parseM3u(uri)
                if (songIds.isNotEmpty()) {
                    playlistPreferencesRepository.createPlaylist(name, songIds)
                }
            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error importing M3U")
            }
        }
    }

    fun exportM3u(playlist: Playlist, uri: Uri, context: android.content.Context) {
        viewModelScope.launch {
            try {
                val songs = musicRepository.getSongsByIds(playlist.songIds).first()
                withContext(Dispatchers.IO) {
                    val m3uContent = m3uManager.generateM3u(playlist, songs)
                    context.contentResolver.openOutputStream(uri)?.use { outputStream ->
                        OutputStreamWriter(outputStream).use { writer ->
                            writer.write(m3uContent)
                        }
                    }
                }
            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error exporting M3U")
            }
        }
    }

    fun renamePlaylist(playlistId: String, newName: String) {
        if (isFolderPlaylistId(playlistId)) return
        if (!canEditOnServer(playlistId)) {
            showReadOnlyServerPlaylist()
            return
        }
        viewModelScope.launch {
            trackServerEdits(listOf(playlistId)) {
                playlistPreferencesRepository.renamePlaylist(playlistId, newName)
            }
            if (_uiState.value.currentPlaylistDetails?.id == playlistId) {
                _uiState.update {
                    it.copy(
                        currentPlaylistDetails = it.currentPlaylistDetails?.copy(
                            name = newName
                        )
                    )
                }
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
        val currentPlaylist = _uiState.value.currentPlaylistDetails ?: return
        if (currentPlaylist.id != playlistId) return

        viewModelScope.launch {
            var savedCoverPath: String? = currentPlaylist.coverImageUri

            val isNewImage = coverImageUri != null && coverImageUri != currentPlaylist.coverImageUri
            val isAdjusted = cropScale != 1f || cropPanX != 0f || cropPanY != 0f

            if (coverImageUri != null && (isNewImage || isAdjusted)) {
                val imageId = UUID.randomUUID().toString()
                val newPath = saveCoverImageToInternalStorage(
                    Uri.parse(coverImageUri),
                    imageId,
                    cropScale,
                    cropPanX,
                    cropPanY
                )
                if (newPath != null) {
                    currentPlaylist.coverImageUri?.let { oldPath ->
                        if (oldPath.contains("playlist_cover_")) {
                            withContext(Dispatchers.IO) {
                                try { File(oldPath).delete() } catch (_: Exception) {}
                            }
                        }
                    }
                    savedCoverPath = newPath
                }
            } else if (coverImageUri == null) {
                currentPlaylist.coverImageUri?.let { oldPath ->
                    if (oldPath.contains("playlist_cover_")) {
                        withContext(Dispatchers.IO) {
                            try { File(oldPath).delete() } catch (_: Exception) {}
                        }
                    }
                }
                savedCoverPath = null
            }


            val updatedPlaylist = currentPlaylist.copy(
                // A read-only server playlist keeps the server's name; its cover is ours to change.
                name = if (canEditOnServer(playlistId)) name else currentPlaylist.name,
                coverImageUri = savedCoverPath,
                coverColorArgb = coverColor,
                coverIconName = coverIcon,
                coverShapeType = coverShapeType,
                coverShapeDetail1 = coverShapeDetail1,
                coverShapeDetail2 = coverShapeDetail2,
                coverShapeDetail3 = coverShapeDetail3,
                coverShapeDetail4 = coverShapeDetail4
            )

            _uiState.update {
                it.copy(currentPlaylistDetails = updatedPlaylist)
            }

            trackServerEdits(listOf(playlistId)) {
                playlistPreferencesRepository.updatePlaylist(updatedPlaylist)
            }
        }
    }

    fun addSongsToPlaylist(playlistId: String, songIdsToAdd: List<String>) {
        if (isFolderPlaylistId(playlistId)) return
        viewModelScope.launch {
            if (playlistPreferencesRepository.getPlaylistsOnce().any { it.id == playlistId && !isSongListEditable(it) }) {
                return@launch
            }
            val notOnServer = trackServerEdits(listOf(playlistId)) {
                playlistPreferencesRepository.addSongsToPlaylist(playlistId, songIdsToAdd)
            }
            showSongsNotOnServer(notOnServer)
            if (_uiState.value.currentPlaylistDetails?.id == playlistId) {
                loadPlaylistDetails(playlistId)
            }
        }
    }

    /**
     * @param playlistIds Ids of playlists to add the song to
     * */
    fun addOrRemoveSongFromPlaylists(
        songId: String,
        playlistIds: List<String>,
        currentPlaylistId: String?
    ) {
        viewModelScope.launch {
            val playlists = playlistPreferencesRepository.getPlaylistsOnce()
            val lockedPlaylistIds = playlists.filterNot { isSongListEditable(it) }.map { it.id }.toSet()
            // Read-only server playlists aren't offered, so they'd count as "remove": keep their song.
            val keptReadOnlyIds = playlists
                .filter { !it.isSmartPlaylist && !canEditOnServer(it.id) && songId in it.songIds }
                .map { it.id }
            val editablePlaylistIds = playlistIds.filterNot { it in lockedPlaylistIds } + keptReadOnlyIds
            var removedFromPlaylists: List<String> = emptyList()
            val notOnServer = trackServerEdits(null) {
                removedFromPlaylists =
                    playlistPreferencesRepository.addOrRemoveSongFromPlaylists(songId, editablePlaylistIds)
            }
            showSongsNotOnServer(notOnServer)
            if (currentPlaylistId != null && removedFromPlaylists.contains (currentPlaylistId)) {
                removeSongFromPlaylist(currentPlaylistId, songId)
            }
        }
    }

    fun addSongsToPlaylists(songIds: List<String>, playlistIds: List<String>) {
        viewModelScope.launch {
            val lockedPlaylistIds = playlistPreferencesRepository.getPlaylistsOnce()
                .filterNot { isSongListEditable(it) }
                .map { it.id }
                .toSet()
            val targetIds = playlistIds.filterNot { it in lockedPlaylistIds }
            val notOnServer = trackServerEdits(targetIds) {
                targetIds.forEach { playlistId ->
                    playlistPreferencesRepository.addSongsToPlaylist(playlistId, songIds)
                }
            }
            showSongsNotOnServer(notOnServer)
        }
    }

    fun removeSongFromPlaylist(playlistId: String, songIdToRemove: String) {
        if (isFolderPlaylistId(playlistId)) return
        viewModelScope.launch {
            if (playlistPreferencesRepository.getPlaylistsOnce().any { it.id == playlistId && !isSongListEditable(it) }) {
                return@launch
            }
            trackServerEdits(listOf(playlistId)) {
                playlistPreferencesRepository.removeSongFromPlaylist(playlistId, songIdToRemove)
            }
            if (_uiState.value.currentPlaylistDetails?.id == playlistId) {
                _uiState.update {
                    it.copy(
                        currentPlaylistDetails = it.currentPlaylistDetails?.let { details ->
                            details.copy(songIds = details.songIds.filterNot { id -> id == songIdToRemove })
                        },
                        currentPlaylistSongs = it.currentPlaylistSongs.filterNot { s -> s.id == songIdToRemove }
                    )
                }
            }
        }
    }

    fun reorderSongsInPlaylist(playlistId: String, fromIndex: Int, toIndex: Int) {
        if (isFolderPlaylistId(playlistId)) return
        val currentPlaylist = _uiState.value.currentPlaylistDetails ?: return
        if (currentPlaylist.id != playlistId || !isSongListEditable(currentPlaylist)) return
        viewModelScope.launch {
            val currentSongs = _uiState.value.currentPlaylistSongs.toMutableList()
            if (fromIndex in currentSongs.indices && toIndex in currentSongs.indices) {
                val item = currentSongs.removeAt(fromIndex)
                currentSongs.add(toIndex, item)
                // The repository merges the visible order into the stored one, so songs that
                // are unavailable right now keep their place instead of being dropped.
                var savedOrder: List<String>? = null
                trackServerEdits(listOf(playlistId)) {
                    savedOrder = playlistPreferencesRepository.reorderSongsInPlaylist(
                        playlistId,
                        currentSongs.map { it.id }
                    )
                }
                val fullOrder = savedOrder
                if (fullOrder == null) {
                    Timber.tag("PlaylistVM").w("Reorder of playlist $playlistId rejected; reloading it.")
                    if (_uiState.value.currentPlaylistDetails?.id == playlistId) {
                        loadPlaylistDetails(playlistId)
                    }
                    return@launch
                }
                playlistPreferencesRepository.setPlaylistSongOrderMode(
                    playlistId,
                    MANUAL_ORDER_MODE
                )
                _uiState.update {
                    val updatedModes = it.playlistOrderModes + (playlistId to PlaylistSongsOrderMode.Manual)
                    val details = it.currentPlaylistDetails
                    if (details?.id != playlistId) {
                        return@update it.copy(playlistOrderModes = updatedModes)
                    }
                    it.copy(
                        currentPlaylistDetails = details.copy(songIds = fullOrder),
                        currentPlaylistSongs = currentSongs,
                        playlistSongsOrderMode = PlaylistSongsOrderMode.Manual,
                        playlistOrderModes = updatedModes
                    )
                }
            }
        }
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

    fun sortPlaylistSongs(sortOption: SortOption) {
        val playlistId = _uiState.value.currentPlaylistDetails?.id

        if (sortOption == SortOption.SongDefaultOrder) {
            if (playlistId != null) {
                viewModelScope.launch {
                    playlistPreferencesRepository.setPlaylistSongOrderMode(
                        playlistId,
                        MANUAL_ORDER_MODE
                    )
                    loadPlaylistDetails(playlistId)
                }
            }
            return
        }

        val currentSongs = _uiState.value.currentPlaylistSongs
        viewModelScope.launch {
            val sortedSongs = withContext(Dispatchers.Default) {
                sortSongsList(currentSongs, sortOption)
            }

            _uiState.update {
                if (playlistId != it.currentPlaylistDetails?.id) {
                    return@update it
                }
                val updatedModes = if (playlistId != null) {
                    it.playlistOrderModes + (playlistId to PlaylistSongsOrderMode.Sorted(sortOption))
                } else {
                    it.playlistOrderModes
                }
                it.copy(
                    currentPlaylistSongs = sortedSongs,
                    currentPlaylistSongsSortOption = sortOption,
                    playlistSongsOrderMode = PlaylistSongsOrderMode.Sorted(sortOption),
                    playlistOrderModes = updatedModes
                )
            }

            if (playlistId != null) {
                playlistPreferencesRepository.setPlaylistSongOrderMode(
                    playlistId,
                    sortOption.storageKey
                )
            }
        }
    }

    private fun isFolderPlaylistId(playlistId: String): Boolean =
        playlistId.startsWith(FOLDER_PLAYLIST_PREFIX)

    private fun findFolder(
        targetPath: String,
        folders: List<com.lostf1sh.pixelplayeross.data.model.MusicFolder>
    ): com.lostf1sh.pixelplayeross.data.model.MusicFolder? {
        val queue: ArrayDeque<com.lostf1sh.pixelplayeross.data.model.MusicFolder> = ArrayDeque(folders)
        while (queue.isNotEmpty()) {
            val folder = queue.removeFirst()
            if (folder.path == targetPath) {
                return folder
            }
            folder.subFolders.forEach { queue.addLast(it) }
        }
        return null
    }

    private fun com.lostf1sh.pixelplayeross.data.model.MusicFolder.collectAllSongs(): List<Song> {
        return songs + subFolders.flatMap { it.collectAllSongs() }
    }

    private fun applySortToSongs(songs: List<Song>, sortOption: SortOption): List<Song> {
        return sortSongsList(songs, sortOption)
    }

    private fun sortPlaylistsList(
        playlists: List<com.lostf1sh.pixelplayeross.data.model.Playlist>,
        sortOption: SortOption
    ): List<com.lostf1sh.pixelplayeross.data.model.Playlist> {
        return when (sortOption) {
            SortOption.PlaylistNameAZ -> playlists.sortedWith(
                compareBy<com.lostf1sh.pixelplayeross.data.model.Playlist> { it.name.lowercase() }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
            SortOption.PlaylistNameZA -> playlists.sortedWith(
                compareByDescending<com.lostf1sh.pixelplayeross.data.model.Playlist> { it.name.lowercase() }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
            SortOption.PlaylistDateCreated -> playlists.sortedWith(
                compareByDescending<com.lostf1sh.pixelplayeross.data.model.Playlist> { it.lastModified }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.PlaylistDateCreatedAsc -> playlists.sortedWith(
                compareBy<com.lostf1sh.pixelplayeross.data.model.Playlist> { it.lastModified }
                    .thenBy { it.name.lowercase() }
                    .thenBy { it.id }
            )
            else -> playlists.sortedWith(
                compareBy<com.lostf1sh.pixelplayeross.data.model.Playlist> { it.name.lowercase() }
                    .thenByDescending { it.lastModified }
                    .thenBy { it.id }
            )
        }
    }

    private fun sortSongsList(
        songs: List<Song>,
        sortOption: SortOption
    ): List<Song> {
        return when (sortOption) {
            SortOption.SongTitleAZ -> songs.sortedWith(
                compareBy<Song> { it.title.lowercase() }
                    .thenBy { it.artist.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongTitleZA -> songs.sortedWith(
                compareByDescending<Song> { it.title.lowercase() }
                    .thenBy { it.artist.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongArtist -> songs.sortedWith(
                compareBy<Song> { it.artist.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongArtistDesc -> songs.sortedWith(
                compareByDescending<Song> { it.artist.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongAlbum -> songs.sortedWith(
                compareBy<Song> { it.album.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongAlbumDesc -> songs.sortedWith(
                compareByDescending<Song> { it.album.lowercase() }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDuration -> songs.sortedWith(
                compareByDescending<Song> { it.duration }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDurationAsc -> songs.sortedWith(
                compareBy<Song> { it.duration }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDateAdded -> songs.sortedWith(
                compareByDescending<Song> { it.dateAdded }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDateAddedAsc -> songs.sortedWith(
                compareBy<Song> { it.dateAdded }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDateModified -> songs.sortedWith(
                compareByDescending<Song> { it.dateModified }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            SortOption.SongDateModifiedAsc -> songs.sortedWith(
                compareBy<Song> { it.dateModified }
                    .thenBy { it.title.lowercase() }
                    .thenBy { it.id }
            )
            else -> songs
        }
    }

    private fun decodeOrderMode(value: String): PlaylistSongsOrderMode {
        return if (value == MANUAL_ORDER_MODE) {
            PlaylistSongsOrderMode.Manual
        } else {
            val option = SortOption.fromStorageKey(value, SortOption.SONGS, SortOption.SongTitleAZ)
            PlaylistSongsOrderMode.Sorted(option)
        }
    }

    /**
     * Delete multiple playlists in batch
     */
    fun deletePlaylistsInBatch(playlistIds: List<String>) {
        viewModelScope.launch {
            var keptReadOnly = 0
            playlistIds.forEach { playlistId ->
                if (!isFolderPlaylistId(playlistId) && !deletePlaylistHereAndOnServer(playlistId)) {
                    keptReadOnly++
                }
            }
            if (keptReadOnly > 0) showReadOnlyServerPlaylist()
        }
    }

    /**
     * Merge selected playlists into a new playlist
     * Collects all songs from all selected playlists (removing duplicates)
     */
    fun mergeSelectedPlaylists(playlistIds: List<String>, newPlaylistName: String) {
        if (newPlaylistName.isBlank()) return

        viewModelScope.launch {
            try {
                val selectedPlaylists = _uiState.value.playlists.filter { it.id in playlistIds }
                val mergedSongIds = selectedPlaylists
                    .flatMap { it.songIds }
                    .distinct()
                    .toList()

                if (mergedSongIds.isNotEmpty()) {
                    playlistPreferencesRepository.createPlaylist(newPlaylistName, mergedSongIds)
                    _playlistCreationEvent.emit(true)
                }
            } catch (e: Exception) {
                Timber.tag("PlaylistViewModel").e(e, "Error merging playlists")
            }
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
