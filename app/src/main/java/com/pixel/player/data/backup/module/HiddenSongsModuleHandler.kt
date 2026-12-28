package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.worker.LocalSongStore
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

private data class HiddenSongEntry(
    @SerializedName("songId") val songId: Long,
    @SerializedName("hiddenAt") val hiddenAt: Long
)

/**
 * The songs the user hid from the library. Those this phone doesn't have yet are hidden once a scan
 * finds them. The songs a restore shows again return with the scan that follows it. Songs whose
 * file is gone at the moment count like the others, because they stay hidden when it returns.
 */
@Singleton
class HiddenSongsModuleHandler @Inject constructor(
    private val localSongStore: LocalSongStore,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.HIDDEN_SONGS

    // A bare id must at least name a song that is here, or it could hide another one later.
    private val rows = SongRowRestorer(
        section, HiddenSongEntry::class.java, pendingStore, gson,
        songIdOf = { it.songId.toString() },
        findSong = BackupSongResolver.Matcher::matchInLibrary
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(hiddenSongs(), out)
    }

    override suspend fun songIds(): Set<String> = hiddenSongs().mapTo(HashSet()) { it.songId.toString() }

    override suspend fun snapshot(out: Writer) = export(out)

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val entries = readEntries(payload)
            val restored = ArrayList<HiddenSongEntry>()
            rows.restore(entries.iterator(), songResolver.matcher(songMetadata)) { matched ->
                matched.mapTo(restored) { (songId, entry) -> entry.copy(songId = songId.toLong()) }
            }
            replaceHiddenSongs(restored + missingSongsIn(entries, songMetadata))
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        replaceHiddenSongs(readEntries(snapshot))
    }

    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        rows.applyPending(waiting, songResolver) { matched ->
            hide(matched.map { (songId, entry) -> entry.copy(songId = songId.toLong()) })
        }
    }

    /**
     * The hidden songs without a file that the backup hides as well. The library can't match them,
     * and without their mark they would show up when the file returns.
     */
    private suspend fun missingSongsIn(
        entries: List<HiddenSongEntry>,
        songMetadata: Map<String, BackupSongMetadata>
    ): List<HiddenSongEntry> {
        // The title tells the tracks of a CUE sheet apart, which share their file.
        val files = entries.mapNotNullTo(HashSet()) { entry ->
            songMetadata[entry.songId.toString()]?.let { it.path to it.title }
        }
        return localSongStore.getAllHiddenSongs()
            .filter { it.deletedAt != null && (it.filePath to it.title) in files }
            .mapNotNull { song -> song.hiddenAt?.let { HiddenSongEntry(song.songId, it) } }
    }

    private suspend fun hiddenSongs(): List<HiddenSongEntry> = localSongStore.getAllHiddenSongs()
        .mapNotNull { song -> song.hiddenAt?.let { HiddenSongEntry(song.songId, it) } }

    private suspend fun replaceHiddenSongs(entries: List<HiddenSongEntry>) {
        val current = hiddenSongs()
        val hiddenIds = entries.mapTo(HashSet()) { it.songId }
        localSongStore.showSongs(current.map { it.songId }.filter { it !in hiddenIds })
        hide(entries - current.toSet())
    }

    /** Songs hidden together share their time, so this takes few steps for many songs. */
    private suspend fun hide(entries: List<HiddenSongEntry>) {
        entries.groupBy({ it.hiddenAt }, { it.songId })
            .forEach { (hiddenAt, songIds) -> localSongStore.hideSongs(songIds, hiddenAt) }
    }

    private fun readEntries(payload: Reader): List<HiddenSongEntry> {
        val type = TypeToken.getParameterized(List::class.java, HiddenSongEntry::class.java).type
        return gson.fromJson(payload, type) ?: emptyList()
    }
}
