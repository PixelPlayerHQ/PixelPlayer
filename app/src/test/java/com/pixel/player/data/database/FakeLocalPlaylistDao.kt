package com.pixel.player.data.database

import com.pixel.player.data.model.Playlist
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.yield

/**
 * Keeps playlists in memory. Like the database, it runs one transaction at a time and shows its
 * writes together at the end. Every read and write lets other coroutines run, so a change made
 * between reading and writing gets lost here too.
 */
internal class FakeLocalPlaylistDao(vararg playlists: Playlist) : LocalPlaylistDao {

    private data class Stored(
        val rows: Map<String, PlaylistEntity> = emptyMap(),
        val songs: Map<String, List<PlaylistSongEntity>> = emptyMap(),
        /** How many transition rules each playlist has. */
        val rules: Map<String, Int> = emptyMap()
    ) {
        fun playlist(id: String): PlaylistWithSongsEntity? =
            rows[id]?.let { PlaylistWithSongsEntity(it, songs[id].orEmpty()) }

        fun playlists(): List<PlaylistWithSongsEntity> =
            rows.values.sortedByDescending { it.lastModified }.mapNotNull { playlist(it.id) }
    }

    private val committed = MutableStateFlow(
        Stored(
            rows = playlists.associate { it.id to it.toEntity() },
            songs = playlists.associate { it.id to songRows(it.id, it.songIds) }
        )
    )
    private val transaction = Mutex()

    /** What the running transaction has written so far. */
    private var uncommitted: Stored? = null

    fun playlist(id: String): Playlist? = committed.value.playlist(id)?.toPlaylist()

    var transitionRules: Map<String, Int>
        get() = committed.value.rules
        set(value) {
            committed.value = committed.value.copy(rules = value)
        }

    fun songIds(id: String): List<String> = playlist(id)?.songIds.orEmpty()

    private suspend fun read(): Stored {
        yield()
        return committed.value
    }

    private suspend fun write(change: Stored.() -> Stored) {
        yield()
        val running = uncommitted
        if (running == null) committed.value = committed.value.change() else uncommitted = running.change()
    }

    private suspend inline fun <T> inTransaction(block: () -> T): T = transaction.withLock {
        uncommitted = committed.value
        try {
            block().also { committed.value = checkNotNull(uncommitted) }
        } finally {
            uncommitted = null
        }
    }

    override suspend fun insertPlaylist(playlist: PlaylistEntity, songIds: List<String>) =
        inTransaction { super.insertPlaylist(playlist, songIds) }

    override suspend fun editPlaylist(playlistId: String, change: PlaylistChange): PlaylistEdit? =
        inTransaction { super.editPlaylist(playlistId, change) }

    override suspend fun deletePlaylistWithSongs(playlistId: String) =
        inTransaction { super.deletePlaylistWithSongs(playlistId) }

    override suspend fun rekeyPlaylist(oldId: String, newId: String, source: String): Boolean =
        inTransaction { super.rekeyPlaylist(oldId, newId, source) }

    override fun observePlaylistsWithSongs(): Flow<List<PlaylistWithSongsEntity>> =
        committed.map { it.playlists() }.distinctUntilChanged()

    override suspend fun getPlaylistsWithSongs() = read().playlists()

    override suspend fun getPlaylistsWithSongsByIds(playlistIds: List<String>) =
        read().playlists().filter { it.playlist.id in playlistIds }

    override fun observePlaylistRows(): Flow<List<PlaylistEntity>> =
        committed.map { stored -> stored.playlists().map { it.playlist } }.distinctUntilChanged()

    override suspend fun isCoverUsed(coverImageUri: String) =
        read().rows.values.any { it.coverImageUri == coverImageUri }

    override suspend fun isCoverIconUsed(coverIconName: String) =
        read().rows.values.any { it.coverIconName == coverIconName }

    override fun observePlaylistWithSongs(playlistId: String): Flow<PlaylistWithSongsEntity?> =
        committed.map { it.playlist(playlistId) }.distinctUntilChanged()

    override suspend fun getPlaylistWithSongsById(playlistId: String) =
        read().playlist(playlistId)

    /** Counts every song as one of the library. */
    override fun observePlaylistPreviews(): Flow<List<PlaylistPreviewRow>> = committed.map { stored ->
        stored.playlists().map { (playlist, songs) ->
            val coverSongIds = songs.take(4).joinToString(",") { it.songId }.ifEmpty { null }
            PlaylistPreviewRow(playlist.id, songs.size, coverSongIds)
        }
    }

    override suspend fun getIdsOfPlaylistsWithSong(songId: String) =
        read().songs.filterValues { songs -> songs.any { it.songId == songId } }.keys.toList()

    override suspend fun getPlaylistById(playlistId: String) = read().rows[playlistId]

    override suspend fun getPlaylistCount() = read().rows.size

    override suspend fun upsertPlaylist(entity: PlaylistEntity) = write { copy(rows = rows + (entity.id to entity)) }

    override suspend fun updatePlaylist(entity: PlaylistEntity) =
        write { if (entity.id in rows) copy(rows = rows + (entity.id to entity)) else this }

    override suspend fun deletePlaylist(playlistId: String) = write { copy(rows = rows - playlistId) }

    override suspend fun upsertPlaylistSongs(entities: List<PlaylistSongEntity>) = write {
        copy(songs = songs + entities.groupBy { it.playlistId }.mapValues { (id, added) -> songs[id].orEmpty() + added })
    }

    override suspend fun clearPlaylistSongs(playlistId: String) = write { copy(songs = songs - playlistId) }

    override suspend fun clearAllPlaylistSongs() = write { copy(songs = emptyMap()) }

    override suspend fun clearAllPlaylists() = write { copy(rows = emptyMap()) }

    override suspend fun movePlaylistSongs(oldId: String, newId: String) = write {
        val moved = songs[oldId].orEmpty().map { it.copy(playlistId = newId) }
        copy(songs = songs - oldId + (newId to moved))
    }

    override suspend fun clearTransitionRules(playlistId: String) = write { copy(rules = rules - playlistId) }

    override suspend fun moveTransitionRules(oldId: String, newId: String) = write {
        val moved = rules[oldId] ?: return@write this
        copy(rules = rules - oldId + (newId to moved))
    }

    override suspend fun getPlaylistSources() = read().rows.values.map { PlaylistSourceRow(it.id, it.source) }

    private companion object {
        fun songRows(playlistId: String, songIds: List<String>) =
            songIds.mapIndexed { index, songId -> PlaylistSongEntity(playlistId, songId, index) }
    }
}
