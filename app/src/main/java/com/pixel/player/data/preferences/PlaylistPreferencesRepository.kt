package com.pixel.player.data.preferences

import com.pixel.player.data.database.LocalPlaylistDao
import com.pixel.player.data.database.PlaylistChange
import com.pixel.player.data.database.PlaylistEdit
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.TransitionDao
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.PlaylistPreview
import com.pixel.player.data.model.SongSource
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.database.toPlaylist
import com.pixel.player.data.model.isSmartPlaylist
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.isAppPlaylistSource
import com.pixel.player.data.playlist.PLAYLIST_ICON_FILE_PREFIX
import com.pixel.player.data.playlist.inCustomOrder
import com.pixel.player.data.playlist.mergePlaylistsCustomOrder
import com.pixel.player.data.playlist.mergeVisiblePlaylistOrder
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.di.AppScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaylistPreferencesRepository @Inject constructor(
    private val localPlaylistDao: LocalPlaylistDao,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val transitionDao: TransitionDao,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    private val m3uSyncPreferences: M3uSyncPreferences,
    private val youTubeLibrary: dagger.Lazy<YouTubeLibrary>,
    @AppScope appScope: CoroutineScope
) {
    private val migrationMutex = Mutex()
    @Volatile
    private var migrationChecked = false

    /**
     * Held for a whole [rekeyPlaylist] and by what writes the custom order from the stored playlists:
     * halfway through a move, the settings name the new id while the playlist still has the old one.
     */
    private val customOrderMutex = Mutex()

    private val _rekeyedPlaylistIds = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Old id to new id of every playlist [rekeyPlaylist] moved since the app started. */
    val rekeyedPlaylistIds: StateFlow<Map<String, String>> = _rekeyedPlaylistIds.asStateFlow()

    /**
     * Every playlist with its songs, for lists that show them all. Its collectors share one read of
     * the tables. A write can take a moment to show up here: read once with [getPlaylistsOnce].
     */
    val userPlaylistsFlow: Flow<List<Playlist>> = localPlaylistDao.observePlaylistsWithSongs()
        .onStart { ensureMigratedIfNeeded() }
        .map { rows -> rows.map { it.toPlaylist() } }
        .flowOn(Dispatchers.Default)
        .shareIn(
            scope = appScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
            replay = 1
        )

    /** Every playlist without its songs. */
    val playlistRowsFlow: Flow<List<PlaylistEntity>> = localPlaylistDao.observePlaylistRows()
        .onStart { ensureMigratedIfNeeded() }

    /** The name of [playlistId], also after [rekeyPlaylist] moved it; null while there is none. */
    fun observePlaylistName(playlistId: String): Flow<String?> = playlistRowsFlow
        .map { rows ->
            val row = rows.firstOrNull { it.id == playlistId }
                ?: currentPlaylistId(playlistId).let { currentId -> rows.firstOrNull { it.id == currentId } }
            row?.name
        }
        .distinctUntilChanged()

    /** What the card of each playlist shows, by playlist id: only the songs the library has right now. */
    val playlistPreviewsFlow: Flow<Map<String, PlaylistPreview>> = localPlaylistDao.observePlaylistPreviews()
        .onStart { ensureMigratedIfNeeded() }
        .map { rows ->
            rows.associate { row ->
                row.playlistId to PlaylistPreview(row.songCount, row.coverSongIds?.split(',').orEmpty())
            }
        }
        // Every write to the songs table reads them again, mostly without a difference.
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)
        .shareIn(
            scope = appScope,
            started = SharingStarted.WhileSubscribed(stopTimeoutMillis = 5_000, replayExpirationMillis = 0),
            replay = 1
        )

    /** The playlist [playlistId], or null while there is none. */
    fun observePlaylist(playlistId: String): Flow<Playlist?> = localPlaylistDao.observePlaylistWithSongs(playlistId)
        .onStart { ensureMigratedIfNeeded() }
        .map { it?.toPlaylist() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.Default)

    val playlistSongOrderModesFlow: Flow<Map<String, String>> =
        userPreferencesRepository.playlistSongOrderModesFlow
    val playlistsSortOptionFlow: Flow<String> = userPreferencesRepository.playlistsSortOptionFlow
    val playlistsCustomOrderFlow: Flow<List<String>> = userPreferencesRepository.playlistsCustomOrderFlow
    val playlistSearchEnabledFlow: Flow<Boolean> = userPreferencesRepository.playlistSearchEnabledFlow

    suspend fun createPlaylist(
        name: String,
        songIds: List<String> = emptyList(),
        isQueueGenerated: Boolean = false,
        coverImageUri: String? = null,
        coverColorArgb: Int? = null,
        coverIconName: String? = null,
        coverShapeType: String? = null,
        coverShapeDetail1: Float? = null,
        coverShapeDetail2: Float? = null,
        coverShapeDetail3: Float? = null,
        coverShapeDetail4: Float? = null,
        customId: String? = null,
        source: String = "LOCAL"
    ): Playlist {
        ensureMigratedIfNeeded()
        saveYouTubeSongs(songIds)
        val now = System.currentTimeMillis()
        val newPlaylist = Playlist(
            id = customId ?: UUID.randomUUID().toString(),
            name = name,
            songIds = songIds.filter { SongSource.canBeStoredInPlaylist(it) },
            createdAt = now,
            lastModified = now,
            isQueueGenerated = isQueueGenerated,
            coverImageUri = coverImageUri,
            coverColorArgb = coverColorArgb,
            coverIconName = coverIconName,
            coverShapeType = coverShapeType,
            coverShapeDetail1 = coverShapeDetail1,
            coverShapeDetail2 = coverShapeDetail2,
            coverShapeDetail3 = coverShapeDetail3,
            coverShapeDetail4 = coverShapeDetail4,
            source = source,
        )
        localPlaylistDao.insertPlaylist(newPlaylist.toEntity(), newPlaylist.songIds)
        if (customId != null) m3uSyncPreferences.unmarkPlaylistsDeleted(setOf(customId))
        return newPlaylist
    }

    suspend fun deletePlaylist(playlistId: String) {
        ensureMigratedIfNeeded()
        m3uSyncPreferences.markPlaylistDeleted(playlistId)
        val stored = localPlaylistDao.getPlaylistById(playlistId)
        localPlaylistDao.deletePlaylistWithSongs(playlistId)
        transitionDao.deleteRulesForPlaylist(playlistId)
        clearPlaylistSongOrderMode(playlistId)
        userPreferencesRepository.forgetMovedPlaylist(playlistId)
        // The copy of a server playlist also goes when its server does, and may come back with it.
        if (stored == null || isAppPlaylistSource(stored.source)) {
            userPreferencesRepository.editPlaylistsCustomOrder { it - playlistId }
        }
        equalizerPreferencesRepository.setPlaylistEqPreset(playlistId, null)
        stored?.coverImageUri?.let { deleteUnusedCover(it) }
        deleteUnusedIcon(stored?.coverIconName)
    }

    /** Only covers the app saved itself; any other image isn't its to delete. */
    private suspend fun deleteUnusedCover(path: String) {
        val file = File(path)
        if (!file.name.startsWith("playlist_cover_") || localPlaylistDao.isCoverUsed(path)) return
        withContext(Dispatchers.IO) { file.delete() }
    }

    /** Deletes the image behind [iconName] once no playlist shows it; built-in icons have none. */
    suspend fun deleteUnusedIcon(iconName: String?) {
        val file = File(iconName ?: return)
        if (!file.name.startsWith(PLAYLIST_ICON_FILE_PREFIX) || localPlaylistDao.isCoverIconUsed(iconName)) return
        withContext(Dispatchers.IO) { file.delete() }
    }

    /**
     * Moves playlist [oldId] to [newId] and [source] with everything stored about it: songs,
     * transition rules, song order, place in the custom order and equalizer preset.
     * [currentPlaylistId] leads from the old id to the new one from then on, also after a restart.
     *
     * The playlist itself moves last: a move cut short is still to be made and can just be repeated.
     *
     * @return false when there is no playlist [oldId] (any more).
     */
    suspend fun rekeyPlaylist(oldId: String, newId: String, source: String): Boolean {
        ensureMigratedIfNeeded()
        customOrderMutex.withLock {
            if (localPlaylistDao.getPlaylistById(oldId) == null) return false
            userPreferencesRepository.rekeyPlaylist(oldId, newId)
            equalizerPreferencesRepository.rekeyPlaylistEqPreset(oldId, newId)
            if (!localPlaylistDao.rekeyPlaylist(oldId, newId, source)) return false
        }
        _rekeyedPlaylistIds.update { it + (oldId to newId) }
        return true
    }

    /**
     * The id [playlistId] has now, for whatever got or stored its id before [rekeyPlaylist]: screens
     * the system restores, saved queues and jobs.
     */
    suspend fun currentPlaylistId(playlistId: String): String {
        val movedTo = userPreferencesRepository.movedPlaylistIdsFlow.first()[playlistId] ?: return playlistId
        // Not moved yet, or stored under its old id once more.
        return if (localPlaylistDao.getPlaylistById(playlistId) != null) playlistId else movedTo
    }

    /** [currentPlaylistId], again whenever a playlist moves. */
    fun observeCurrentPlaylistId(playlistId: String): Flow<String> =
        rekeyedPlaylistIds.map { currentPlaylistId(playlistId) }.distinctUntilChanged()

    /** The playlist [playlistId] as stored, or null when there is none. */
    suspend fun getPlaylistOnce(playlistId: String): Playlist? {
        ensureMigratedIfNeeded()
        return localPlaylistDao.getPlaylistWithSongsById(currentPlaylistId(playlistId))?.toPlaylist()
    }

    /**
     * The only way to change a stored playlist: saves [change] applied to [playlistId] as it is
     * stored at that moment. Never pass on a playlist read earlier, which would undo what was
     * changed since.
     *
     * @param keepDate Leaves `lastModified` as it is, for writes the user didn't ask for: they
     *   must not move the playlist in lists sorted by date.
     * @return the playlist before and after, or null when there is none or [change] left it alone.
     */
    suspend fun editPlaylist(playlistId: String, keepDate: Boolean = false, change: PlaylistChange): PlaylistEdit? {
        ensureMigratedIfNeeded()
        val edit = localPlaylistDao.editPlaylist(currentPlaylistId(playlistId)) { stored ->
            val changed = change.applyTo(stored)
            if (changed == null || changed == stored || keepDate) changed
            else changed.copy(lastModified = System.currentTimeMillis())
        } ?: return null
        val (before, after) = edit
        if (after.songIds != before.songIds) {
            // Rules only go away once no copy of the track is left in the playlist.
            (before.songIds.toHashSet() - after.songIds.toHashSet()).forEach { removedId ->
                transitionDao.deleteRulesForTrack(after.id, removedId)
            }
        }
        return edit
    }

    /**
     * A playlist puts the songs of YouTube Music it gets in the library, before it names them.
     * Fails when nothing is known about one of them: the playlist could never show it.
     */
    private suspend fun saveYouTubeSongs(songIds: List<String>) {
        val youTubeIds = songIds.filter { YouTubeIds.isSongId(it) }
        if (youTubeIds.isEmpty()) return
        val unknown = youTubeLibrary.get().saveByIds(youTubeIds)
        check(unknown.isEmpty()) { "Nothing is known about ${unknown.size} of ${youTubeIds.size} songs" }
    }

    /** [editPlaylist] for the songs of a playlist the user fills: a smart one makes its own. */
    private suspend fun editSongs(playlistId: String, change: (List<String>) -> List<String>): PlaylistEdit? =
        editPlaylist(playlistId) { stored ->
            if (stored.isSmartPlaylist) null else stored.copy(songIds = change(stored.songIds))
        }

    suspend fun renamePlaylist(playlistId: String, newName: String): PlaylistEdit? =
        editPlaylist(playlistId) { it.copy(name = newName) }

    /**
     * Takes every copy of [removed] out of [playlistId] and adds the ones of [added] it doesn't have
     * yet at its end, in their order.
     */
    suspend fun updateSongsInPlaylist(playlistId: String, added: List<String>, removed: Set<String>): PlaylistEdit? {
        saveYouTubeSongs(added)
        return editSongs(playlistId) { stored ->
            val kept = stored.filterNot { it in removed }
            val present = kept.toHashSet()
            kept + added.filter { SongSource.canBeStoredInPlaylist(it) && present.add(it) }
        }
    }

    suspend fun addSongsToPlaylist(playlistId: String, songIdsToAdd: List<String>): PlaylistEdit? =
        updateSongsInPlaylist(playlistId, added = songIdsToAdd, removed = emptySet())

    /**
     * Takes [songId] out of [playlistId]: only its [copy]-th copy, counted from 0, or all of them
     * when null. With fewer copies left than that by now, the last one goes.
     */
    suspend fun removeSongFromPlaylist(playlistId: String, songId: String, copy: Int? = null): PlaylistEdit? =
        editSongs(playlistId) { stored ->
            if (copy == null) {
                stored.filterNot { it == songId }
            } else {
                val copies = stored.indices.filter { stored[it] == songId }
                val removed = copies.getOrNull(copy) ?: copies.lastOrNull()
                stored.filterIndexed { index, _ -> index != removed }
            }
        }

    /**
     * Puts the songs of [playlistId] in the order of [shownSongIds], the songs a screen shows.
     * See [mergeVisiblePlaylistOrder] for songs only one of the two has.
     */
    suspend fun reorderSongsInPlaylist(playlistId: String, shownSongIds: List<String>): PlaylistEdit? =
        editSongs(playlistId) { stored -> mergeVisiblePlaylistOrder(stored, shownSongIds) }

    suspend fun setPlaylistSongOrderMode(playlistId: String, modeValue: String) =
        userPreferencesRepository.setPlaylistSongOrderMode(currentPlaylistId(playlistId), modeValue)

    suspend fun clearPlaylistSongOrderMode(playlistId: String) =
        userPreferencesRepository.clearPlaylistSongOrderMode(playlistId)

    suspend fun setPlaylistSongOrderModes(modes: Map<String, String>) =
        userPreferencesRepository.setPlaylistSongOrderModes(modes)

    suspend fun setPlaylistsSortOption(optionKey: String) =
        userPreferencesRepository.setPlaylistsSortOption(optionKey)

    /** Puts the playlists in the order of [shownIds], the ones a screen shows. See [mergePlaylistsCustomOrder]. */
    suspend fun reorderPlaylists(shownIds: List<String>) = customOrderMutex.withLock {
        val rows = getPlaylistRowsOnce()
        // A new server playlist can have got its final id while the user was dragging.
        val currentIds = currentPlaylistIds(shownIds, rows)
        userPreferencesRepository.editPlaylistsCustomOrder { order ->
            val newestFirst = rows.inCustomOrder(emptyList(), { it.id }, { it.createdAt }).map { it.id }
            mergePlaylistsCustomOrder(order, newestFirst, currentIds)
        }
    }

    /**
     * Takes over the custom order of a backup. Server playlists that are here but not in the backup
     * come after the ones that are.
     */
    suspend fun restorePlaylistsCustomOrder(order: List<String>) = customOrderMutex.withLock {
        val rows = getPlaylistRowsOnce()
        val serverIds = rows.filterNot { isAppPlaylistSource(it.source) }.mapTo(HashSet()) { it.id }
        // The backup can be from before a server playlist got its final id.
        val restored = currentPlaylistIds(order, rows)
        userPreferencesRepository.editPlaylistsCustomOrder { current ->
            (restored + current.filter { it in serverIds }).distinct()
        }
    }

    /** [currentPlaylistId] for many [playlistIds], given the stored [rows]. */
    private suspend fun currentPlaylistIds(playlistIds: List<String>, rows: List<PlaylistEntity>): List<String> {
        val storedIds = rows.mapTo(HashSet()) { it.id }
        val movedIds = userPreferencesRepository.movedPlaylistIdsFlow.first()
        return playlistIds.map { if (it in storedIds) it else movedIds[it] ?: it }
    }

    suspend fun setPlaylistsCustomOrder(order: List<String>) =
        userPreferencesRepository.editPlaylistsCustomOrder { order }

    suspend fun setPlaylistSearchEnabled(enabled: Boolean) =
        userPreferencesRepository.setPlaylistSearchEnabled(enabled)

    suspend fun getPlaylistsOnce(): List<Playlist> {
        ensureMigratedIfNeeded()
        return withContext(Dispatchers.Default) { localPlaylistDao.getPlaylistsWithSongs().map { it.toPlaylist() } }
    }

    suspend fun getPlaylistsOnce(playlistIds: List<String>): List<Playlist> {
        ensureMigratedIfNeeded()
        // Chunked under SQLite's 999 bound-variable limit.
        return playlistIds.chunked(900).flatMap { chunk ->
            localPlaylistDao.getPlaylistsWithSongsByIds(chunk).map { it.toPlaylist() }
        }
    }

    /** Every playlist without its songs, which is all that names, ids and sources need. */
    suspend fun getPlaylistRowsOnce(): List<PlaylistEntity> = playlistRowsFlow.first()

    /** Replaces the playlists made in the app with [playlists]; copies of server playlists stay. */
    suspend fun replaceAppPlaylists(playlists: List<Playlist>) {
        ensureMigratedIfNeeded()
        localPlaylistDao.replaceAppPlaylists(
            playlists.map { playlist -> playlist.toEntity() to playlist.songIds }
        )
        m3uSyncPreferences.unmarkPlaylistsDeleted(playlists.mapTo(HashSet()) { it.id })
    }

    suspend fun replaceAllPlaylists(playlists: List<Playlist>) {
        ensureMigratedIfNeeded()
        localPlaylistDao.replaceAllPlaylistsTransactional(
            playlists.map { playlist -> playlist.toEntity() to playlist.songIds }
        )
        m3uSyncPreferences.unmarkPlaylistsDeleted(playlists.mapTo(HashSet()) { it.id })
        userPreferencesRepository.clearLegacyUserPlaylists()
    }

    /** Takes [songIds] out of every playlist, with one write for each playlist that has any. */
    suspend fun removeSongsFromAllPlaylists(songIds: Set<String>) {
        ensureMigratedIfNeeded()
        songIds.flatMapTo(LinkedHashSet()) { localPlaylistDao.getIdsOfPlaylistsWithSong(it) }.forEach { playlistId ->
            editPlaylist(playlistId) { stored -> stored.copy(songIds = stored.songIds.filterNot { it in songIds }) }
        }
    }

    suspend fun resetPlaylistPreferencesToDefaults() {
        setPlaylistSongOrderModes(emptyMap())
        setPlaylistsSortOption(SortOption.PlaylistNameAZ.storageKey)
        setPlaylistsCustomOrder(emptyList())
    }

    private suspend fun ensureMigratedIfNeeded() {
        if (migrationChecked) return
        migrationMutex.withLock {
            if (migrationChecked) return
            val roomCount = localPlaylistDao.getPlaylistCount()
            if (roomCount == 0) {
                val legacy = userPreferencesRepository.getLegacyUserPlaylistsOnce()
                legacy.forEach { playlist ->
                    localPlaylistDao.insertPlaylist(playlist.toEntity(), playlist.songIds)
                }
                if (legacy.isNotEmpty()) {
                    userPreferencesRepository.clearLegacyUserPlaylists()
                }
            }
            migrationChecked = true
        }
    }
}
