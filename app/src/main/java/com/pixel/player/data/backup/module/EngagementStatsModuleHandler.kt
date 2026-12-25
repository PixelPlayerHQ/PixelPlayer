package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Play counts, as an array of [SongEngagementEntity]. Several old field names are still read, and
 * unusable entries are skipped.
 */
@Singleton
class EngagementStatsModuleHandler @Inject constructor(
    private val engagementDao: EngagementDao,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.ENGAGEMENT_STATS

    private val rows = SongRowRestorer(
        section, SongEngagementEntity::class.java, pendingStore, gson, songIdOf = { it.songId }
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(engagementDao.getAllEngagements(), out)
    }

    override suspend fun songIds(): Set<String> = withContext(Dispatchers.IO) {
        engagementDao.getAllEngagements().mapTo(HashSet()) { it.songId }
    }

    override suspend fun snapshot(out: Writer) = export(out)

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val stats = readStats(payload)
            val restored = LinkedHashMap<String, SongEngagementEntity>()
            rows.restore(stats.iterator(), songResolver.matcher(songMetadata)) { matched ->
                restored.addPlays(matched)
            }
            engagementDao.replaceAll(restored.values.toList())
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        engagementDao.replaceAll(readStats(snapshot))
    }

    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        // Kept for the whole pass, because two songs that are one here can come in different batches.
        val restored = HashMap<String, SongEngagementEntity>()
        rows.applyPending(waiting, songResolver) { matched ->
            restored.addPlays(matched)
            engagementDao.upsertEngagements(
                matched.mapTo(LinkedHashSet()) { it.songId }.map { songId ->
                    val stats = restored.getValue(songId)
                    // Not the sum: that would count the plays again if they are applied again.
                    engagementDao.getEngagement(songId)?.let { mergeEntries(it, stats) } ?: stats
                }
            )
        }
    }

    /** Two songs of the backup can be the same one here; its plays are those of both. */
    private fun MutableMap<String, SongEngagementEntity>.addPlays(rows: List<RestoredRow<SongEngagementEntity>>) {
        rows.forEach { (songId, stats) ->
            merge(songId, stats.copy(songId = songId)) { existing, added ->
                existing.copy(
                    playCount = existing.playCount + added.playCount,
                    totalPlayDurationMs = existing.totalPlayDurationMs + added.totalPlayDurationMs,
                    lastPlayedTimestamp = maxOf(existing.lastPlayedTimestamp, added.lastPlayedTimestamp)
                )
            }
        }
    }

    private fun readStats(payload: Reader): List<SongEngagementEntity> {
        val parsed = JsonParser.parseReader(payload)
        require(parsed.isJsonArray) { "Engagement stats payload must be a JSON array." }
        val stats = parseEntries(parsed.asJsonArray)
        require(stats.isNotEmpty() || parsed.asJsonArray.size() == 0) {
            "Engagement stats backup does not contain any valid entries."
        }
        return stats
    }

    private fun parseEntries(array: JsonArray): List<SongEngagementEntity> {
        val merged = linkedMapOf<String, SongEngagementEntity>()
        array.forEach { element ->
            val entry = parseEntry(element) ?: return@forEach
            merged.merge(entry.songId, entry, ::mergeEntries)
        }
        return merged.values.toList()
    }

    private fun parseEntry(element: JsonElement): SongEngagementEntity? {
        if (!element.isJsonObject) return null

        val obj = element.asJsonObject
        val songId = readString(obj, "songId", "song_id")
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: return null

        return SongEngagementEntity(
            songId = songId,
            playCount = (readInt(obj, "playCount", "play_count", "score", "plays") ?: 0).coerceAtLeast(0),
            totalPlayDurationMs = (
                readLong(
                    obj,
                    "totalPlayDurationMs",
                    "total_play_duration_ms",
                    "totalDuration",
                    "total_duration",
                    "durationMs",
                    "duration_ms"
                ) ?: 0L
            ).coerceAtLeast(0L),
            lastPlayedTimestamp = (
                readLong(
                    obj,
                    "lastPlayedTimestamp",
                    "last_played_timestamp",
                    "lastPlayedAt",
                    "last_played_at",
                    "timestamp"
                ) ?: 0L
            ).coerceAtLeast(0L)
        )
    }

    private fun mergeEntries(
        existing: SongEngagementEntity,
        incoming: SongEngagementEntity
    ): SongEngagementEntity {
        return SongEngagementEntity(
            songId = existing.songId,
            playCount = maxOf(existing.playCount, incoming.playCount),
            totalPlayDurationMs = maxOf(existing.totalPlayDurationMs, incoming.totalPlayDurationMs),
            lastPlayedTimestamp = maxOf(existing.lastPlayedTimestamp, incoming.lastPlayedTimestamp)
        )
    }

    private fun readString(obj: JsonObject, vararg keys: String): String? {
        return keys.asSequence()
            .mapNotNull { key ->
                obj.get(key)
                    ?.takeIf { it.isJsonPrimitive }
                    ?.asString
            }
            .firstOrNull()
    }

    private fun readInt(obj: JsonObject, vararg keys: String): Int? {
        return keys.asSequence()
            .mapNotNull { key -> readLongValue(obj.get(key))?.toInt() }
            .firstOrNull()
    }

    private fun readLong(obj: JsonObject, vararg keys: String): Long? {
        return keys.asSequence()
            .mapNotNull { key -> readLongValue(obj.get(key)) }
            .firstOrNull()
    }

    private fun readLongValue(element: JsonElement?): Long? {
        val primitive = element?.takeIf { it.isJsonPrimitive }?.asJsonPrimitive ?: return null
        return when {
            primitive.isNumber -> primitive.asNumber.toLong()
            primitive.isString -> primitive.asString.toLongOrNull()
            else -> null
        }
    }
}
