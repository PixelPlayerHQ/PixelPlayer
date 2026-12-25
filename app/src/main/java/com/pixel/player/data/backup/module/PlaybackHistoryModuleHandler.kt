package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonWriter
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.PlaybackHistoryBackupEntry
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.isRestoredSongId
import com.pixel.player.data.database.restoredSongId
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Every recorded play, as an array of [PlaybackHistoryBackupEntry].
 *
 * Listening totals count the plays of songs that aren't in the library, so plays whose song isn't
 * here (yet) are restored too, under a [restoredSongId] that no song has. They move to the song
 * once the library gets it.
 */
@Singleton
class PlaybackHistoryModuleHandler @Inject constructor(
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.PLAYBACK_HISTORY

    /** Only the backup's song ids wait; their plays are in the history already. */
    private val waitingSongs = SongRowRestorer(
        section, String::class.java, pendingStore, gson, songIdOf = { it }
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val json = JsonWriter(out)
        json.beginArray()
        playbackStatsRepository.exportEventsForBackup().forEach { event ->
            val entry = PlaybackHistoryBackupEntry(
                songId = event.songId,
                timestamp = event.timestamp,
                durationMs = event.durationMs,
                startTimestamp = event.startTimestamp,
                endTimestamp = event.endTimestamp
            )
            gson.toJson(entry, PlaybackHistoryBackupEntry::class.java, json)
        }
        json.endArray()
        json.flush()
    }

    override suspend fun songIds(): Set<String> = playbackStatsRepository.loadPlayedSongIds()

    override suspend fun snapshot(out: Writer) = export(out)

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val entries = readEntries(payload)
            val songIds = HashMap<String, String>()
            waitingSongs.restore(
                entries.mapTo(LinkedHashSet()) { it.songId }.iterator(),
                songResolver.matcher(songMetadata)
            ) { matched ->
                matched.forEach { (songId, backupSongId) ->
                    // Left without a song by an earlier restore. Here it would stand for a song of
                    // this backup, so it gets a new restored id below.
                    if (!isRestoredSongId(backupSongId)) songIds[backupSongId] = songId
                }
            }
            replaceHistory(entries) { backupSongId -> songIds[backupSongId] ?: restoredSongId(backupSongId) }
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        replaceHistory(readEntries(snapshot)) { it }
    }

    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        waitingSongs.applyPending(waiting, songResolver) { matched ->
            playbackStatsRepository.moveSongs(
                matched.associate { (songId, backupSongId) -> playsId(backupSongId, waiting.generation) to songId }
            )
        }
    }

    /**
     * The id that plays of [backupSongId] wait under. Each backup that took them along had them
     * under a restored id already, and restoring it marked that once more.
     */
    private fun playsId(backupSongId: String, generation: Int): String =
        (0..generation).fold(backupSongId) { id, _ -> restoredSongId(id) }

    private fun readEntries(payload: Reader): List<PlaybackHistoryBackupEntry> {
        val type = TypeToken.getParameterized(List::class.java, PlaybackHistoryBackupEntry::class.java).type
        return gson.fromJson(payload, type)
    }

    private suspend fun replaceHistory(entries: List<PlaybackHistoryBackupEntry>, songIdOf: (String) -> String) {
        playbackStatsRepository.importEventsFromBackup(
            entries.map { entry ->
                PlaybackStatsRepository.PlaybackEvent(
                    songId = songIdOf(entry.songId),
                    timestamp = entry.timestamp,
                    durationMs = entry.durationMs,
                    startTimestamp = entry.startTimestamp,
                    endTimestamp = entry.endTimestamp
                )
            }
        )
    }
}
