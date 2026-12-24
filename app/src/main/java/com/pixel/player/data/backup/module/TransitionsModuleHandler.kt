package com.pixel.player.data.backup.module

import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.backup.restore.toSongMetadata
import com.pixel.player.data.database.TransitionDao
import com.pixel.player.data.database.TransitionRuleEntity
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Transition rules, as an array of [TransitionRuleEntity] (the shape every version reads).
 *
 * Each pair rule also carries its songs' metadata under [FROM_SONG]/[TO_SONG]: rules name songs
 * by MediaStore id, which differs on another device. Older versions ignore the extra fields, and
 * backups without them restore their ids unchanged. A rule whose songs aren't in the library yet
 * waits in the [PendingRestoreStore], in the same shape.
 */
@Singleton
class TransitionsModuleHandler @Inject constructor(
    private val transitionDao: TransitionDao,
    private val songResolver: BackupSongResolver,
    private val pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    /** A rule with its backup song ids, and what the backup knows about those songs. */
    private class BackupRule(val rule: TransitionRuleEntity, val songs: Map<String, BackupSongMetadata>) {
        val songIds: List<String> get() = listOfNotNull(rule.fromTrackId, rule.toTrackId)
    }

    override val section = BackupSection.TRANSITIONS

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val rules = transitionDao.getAllRulesOnce()
        val songs = songResolver.metadataFor(rules.flatMap { listOfNotNull(it.fromTrackId, it.toTrackId) })
        writeRules(rules.map { BackupRule(it, songs) }, out)
    }

    // Rollback restores this device's own rules, so its ids need no matching.
    override suspend fun snapshot(out: Writer) = withContext(Dispatchers.IO) {
        writeRules(transitionDao.getAllRulesOnce().map { BackupRule(it, emptyMap()) }, out)
    }

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val rules = readRules(payload, songMetadata)
            val songs = songsOf(rules)
            if (songs.isEmpty()) {
                pendingStore.clear(section)
                transitionDao.replaceAllRules(distinctRules(rules.map { it.rule }))
                return@withContext
            }
            val matcher = songResolver.matcher(songs)
            savePending(rules.filter { isWaiting(it, matcher) })
            transitionDao.replaceAllRules(distinctRules(rules.mapNotNull { match(it, matcher) }))
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        transitionDao.replaceAllRules(readRules(snapshot, emptyMap()).map { it.rule })
    }

    override suspend fun applyPending() = withContext(Dispatchers.IO) {
        val waiting = pendingStore.read(section) { readRules(it, emptyMap()) } ?: return@withContext
        val matcher = songResolver.matcher(songsOf(waiting))
        val matched = waiting.mapNotNull { match(it, matcher) }
        if (matched.isNotEmpty()) {
            // A rule set for the same songs since the restore is the user's latest choice.
            val present = transitionDao.getAllRulesOnce().mapTo(HashSet(), ::pairOf)
            val added = distinctRules(matched).filter { pairOf(it) !in present }.map { it.copy(id = 0) }
            if (added.isNotEmpty()) transitionDao.setRules(added)
        }
        val stillWaiting = waiting.filter { isWaiting(it, matcher) }
        if (stillWaiting.size != waiting.size) savePending(stillWaiting)
    }

    private suspend fun savePending(rules: List<BackupRule>) {
        if (rules.isEmpty()) {
            pendingStore.clear(section)
        } else {
            pendingStore.replace(section) { out ->
                writeRules(rules, out)
                true
            }
        }
    }

    /** [rule] with this library's song ids, or null when a song of it isn't here. */
    private fun match(rule: BackupRule, matcher: BackupSongResolver.Matcher): TransitionRuleEntity? {
        val entity = rule.rule
        return entity.copy(
            fromTrackId = entity.fromTrackId?.let { matcher.match(it) ?: return null },
            toTrackId = entity.toTrackId?.let { matcher.match(it) ?: return null }
        )
    }

    private fun isWaiting(rule: BackupRule, matcher: BackupSongResolver.Matcher): Boolean {
        val missing = rule.songIds.filter { matcher.match(it) == null }
        return missing.isNotEmpty() && missing.all(matcher::canMatchLater)
    }

    /** Matching can fold two songs into one, or two rules onto the same pair. */
    private fun distinctRules(rules: List<TransitionRuleEntity>): List<TransitionRuleEntity> = rules
        .filter { it.fromTrackId == null || it.fromTrackId != it.toTrackId }
        .distinctBy(::pairOf)

    private fun pairOf(rule: TransitionRuleEntity) = Triple(rule.playlistId, rule.fromTrackId, rule.toTrackId)

    private fun songsOf(rules: List<BackupRule>): Map<String, BackupSongMetadata> =
        buildMap { rules.forEach { putAll(it.songs) } }

    private fun readRules(payload: Reader, songMetadata: Map<String, BackupSongMetadata>): List<BackupRule> =
        JsonParser.parseReader(payload).asJsonArray
            .filter { it.isJsonObject }
            .map { element ->
                val obj = element.asJsonObject
                val fromSong = obj.remove(FROM_SONG)?.toSongMetadata()
                val toSong = obj.remove(TO_SONG)?.toSongMetadata()
                val rule = gson.fromJson(obj, TransitionRuleEntity::class.java)
                val songs = buildMap<String, BackupSongMetadata> {
                    describe(rule.fromTrackId, fromSong, songMetadata)
                    describe(rule.toTrackId, toSong, songMetadata)
                }
                BackupRule(rule, songs)
            }

    private fun MutableMap<String, BackupSongMetadata>.describe(
        songId: String?,
        song: BackupSongMetadata?,
        songMetadata: Map<String, BackupSongMetadata>
    ) {
        if (songId == null) return
        (song ?: songMetadata[songId])?.let { put(songId, it) }
    }

    private fun writeRules(rules: List<BackupRule>, out: Writer) {
        val array = JsonArray()
        rules.forEach { rule ->
            val obj: JsonObject = gson.toJsonTree(rule.rule).asJsonObject
            rule.rule.fromTrackId?.let(rule.songs::get)?.let { obj.add(FROM_SONG, gson.toJsonTree(it)) }
            rule.rule.toTrackId?.let(rule.songs::get)?.let { obj.add(TO_SONG, gson.toJsonTree(it)) }
            array.add(obj)
        }
        gson.toJson(array, out)
    }

    private companion object {
        const val FROM_SONG = "fromSong"
        const val TO_SONG = "toSong"
    }
}
