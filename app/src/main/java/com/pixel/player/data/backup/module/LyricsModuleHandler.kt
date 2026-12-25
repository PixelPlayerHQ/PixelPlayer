package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.stream.JsonWriter
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Saved lyrics, as an array of [LyricsEntity] (the shape every version reads). They are the largest
 * section, so they are read and written a few songs at a time.
 */
@Singleton
class LyricsModuleHandler @Inject constructor(
    private val lyricsDao: LyricsDao,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.LYRICS

    private val rows = SongRowRestorer(
        section, LyricsEntity::class.java, pendingStore, gson, songIdOf = { it.songId.toString() }
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val json = JsonWriter(out)
        json.beginArray()
        var lastSongId = Long.MIN_VALUE
        while (true) {
            val page = lyricsDao.getPageAfter(lastSongId, PAGE_SIZE)
            if (page.isEmpty()) break
            page.forEach { gson.toJson(it, LyricsEntity::class.java, json) }
            lastSongId = page.last().songId
        }
        json.endArray()
        json.flush()
    }

    override suspend fun songIds(): Set<String> = withContext(Dispatchers.IO) {
        lyricsDao.getAllSongIds().mapTo(HashSet()) { it.toString() }
    }

    override suspend fun snapshot(out: Writer) = export(out)

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val matcher = songResolver.matcher(songMetadata)
            lyricsDao.deleteAll()
            rows.restore(readLyrics(payload), matcher) { restored ->
                lyricsDao.insertAll(restored.map { it.withLibraryId() })
            }
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        lyricsDao.deleteAll()
        readLyrics(snapshot).asSequence().chunked(PAGE_SIZE).forEach { lyricsDao.insertAll(it) }
    }

    /**
     * Lyrics the user chose replace what this phone has found on its own meanwhile, and the others
     * only fill gaps. Lyrics chosen here since the restore always stay.
     */
    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        rows.applyPending(waiting, songResolver) { restored ->
            restored.map { it.withLibraryId() }.forEach { lyrics ->
                val saved = lyricsDao.getLyrics(lyrics.songId)
                when {
                    saved == null -> lyricsDao.insert(lyrics)
                    LyricsOrigin.isUserChoice(saved.source) -> Unit
                    LyricsOrigin.isUserChoice(lyrics.source) -> lyricsDao.insertUserChoice(lyrics)
                }
            }
        }
    }

    private fun RestoredRow<LyricsEntity>.withLibraryId(): LyricsEntity = row.copy(songId = songId.toLong())

    /** Gson leaves a missing text null in spite of its type; the database can't store such a row. */
    @Suppress("SENSELESS_COMPARISON")
    private fun readLyrics(payload: Reader): Iterator<LyricsEntity> =
        readObjects(payload).asSequence()
            .map { gson.fromJson(it, LyricsEntity::class.java) }
            .filter { it.content != null }
            .iterator()

    private companion object {
        const val PAGE_SIZE = 100
    }
}
