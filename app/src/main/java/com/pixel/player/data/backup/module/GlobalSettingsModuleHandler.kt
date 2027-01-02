package com.pixel.player.data.backup.module

import com.pixel.player.data.youtube.YouTubeMusicPreferences

import com.google.gson.Gson
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.data.preferences.PreferenceBackupEntry
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.di.BackupGson
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.Reader
import java.io.Writer
import javax.inject.Inject
import javax.inject.Singleton

/** The app's preferences, except those a section of their own holds, as [PreferenceBackupEntry]s. */
@Singleton
class GlobalSettingsModuleHandler @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val equalizerPreferencesRepository: EqualizerPreferencesRepository,
    private val songResolver: BackupSongResolver,
    pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.GLOBAL_SETTINGS

    /** The lyrics sync offsets are the only setting that names songs. */
    private val offsetRows = SongRowRestorer(
        section, JsonObject::class.java, pendingStore, gson, songIdOf = { it.get(SONG_ID).asString }
    )

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(exportEntries(), out)
    }

    override suspend fun songIds(): Set<String> = userPreferencesRepository.getLyricsSyncOffsets().keys

    /** Also holds the equalizer settings, which restoring an older backup can overwrite. */
    override suspend fun snapshot(out: Writer) = withContext(Dispatchers.IO) {
        gson.toJson(
            exportEntries() + equalizerPreferencesRepository.exportPreferencesForBackup(EqualizerModuleHandler.SOUND_KEYS),
            out
        )
    }

    private suspend fun exportEntries(): List<PreferenceBackupEntry> =
        userPreferencesRepository.exportPreferencesForBackup().filter { it.key !in EXCLUDED_KEYS }

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val entries = readEntries(payload)
            val offsets = entries.find { it.key == LYRICS_SYNC_OFFSETS_KEY }?.stringValue
            val restoredOffsets = restoreLyricsSyncOffsets(offsets, songMetadata)
            val artistSettings = userPreferencesRepository.getArtistSettings()
            replaceSettings(
                entries.map { entry ->
                    if (entry.key == LYRICS_SYNC_OFFSETS_KEY) entry.copy(stringValue = restoredOffsets) else entry
                },
                resetEqualizer = false
            )
            userPreferencesRepository.requestRescanIfArtistSettingsChanged(artistSettings)
        }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        replaceSettings(readEntries(snapshot), resetEqualizer = true)
    }

    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        offsetRows.applyPending(waiting, songResolver) { matched ->
            userPreferencesRepository.addLyricsSyncOffsets(
                matched.associate { (songId, row) -> songId to row.get(OFFSET_MS).asInt }
            )
        }
    }

    private suspend fun replaceSettings(entries: List<PreferenceBackupEntry>, resetEqualizer: Boolean) {
        userPreferencesRepository.importPreferencesFromBackup(
            entries.filter { it.key !in EXCLUDED_KEYS },
            clearExisting = true,
            keptKeyNames = EXCLUDED_KEYS
        )

        // Backups from before the equalizer had its own store keep its settings in this section.
        val equalizerEntries = entries.filter { it.key in EqualizerModuleHandler.SOUND_KEYS }
        if (equalizerEntries.isNotEmpty() || resetEqualizer) {
            equalizerPreferencesRepository.clearPreferencesByKeys(EqualizerModuleHandler.SOUND_KEYS)
            equalizerPreferencesRepository.importPreferencesFromBackup(equalizerEntries)
        }
    }

    /** [offsets], a JSON map by backup song id, for this library's songs. The others wait. */
    private suspend fun restoreLyricsSyncOffsets(
        offsets: String?,
        songMetadata: Map<String, BackupSongMetadata>
    ): String {
        val rows = try {
            offsets?.let(JsonParser::parseString)?.asJsonObject?.entrySet().orEmpty().map { (songId, offsetMs) ->
                JsonObject().apply {
                    addProperty(SONG_ID, songId)
                    addProperty(OFFSET_MS, offsetMs.asInt)
                }
            }
        } catch (e: RuntimeException) {
            Timber.tag(TAG).w(e, "Skipping unreadable lyrics sync offsets")
            emptyList()
        }
        val restored = JsonObject()
        offsetRows.restore(rows.iterator(), songResolver.matcher(songMetadata)) { matched ->
            matched.forEach { (songId, row) -> restored.add(songId, row.get(OFFSET_MS)) }
        }
        return restored.toString()
    }

    private fun readEntries(payload: Reader): List<PreferenceBackupEntry> {
        val type = TypeToken.getParameterized(List::class.java, PreferenceBackupEntry::class.java).type
        return gson.fromJson(payload, type)
    }

    companion object {
        private const val TAG = "GlobalSettingsBackup"
        private const val LYRICS_SYNC_OFFSETS_KEY = "lyrics_sync_offsets_json"
        private const val SONG_ID = "songId"
        private const val OFFSET_MS = "offsetMs"

        /** Names playlists of this device by ids no other one has. */
        private const val MOVED_PLAYLIST_IDS_KEY = "moved_playlist_ids"

        /** A sleep timer that waits for music on this device, for half an hour at most. */
        private val SLEEP_TIMER_REQUEST_KEYS =
            setOf("sleep_timer_request_minutes", "sleep_timer_request_expires_at")

        /** Keys that stay on this device or are managed by dedicated module handlers. */
        val EXCLUDED_KEYS = setOf(MOVED_PLAYLIST_IDS_KEY) + SLEEP_TIMER_REQUEST_KEYS +
            PlaylistsModuleHandler.PLAYLIST_KEYS +
            QuickFillModuleHandler.QUICK_FILL_KEYS +
            EqualizerModuleHandler.EQUALIZER_KEYS +
            YouTubeMusicPreferences.USAGE_KEYS
    }
}
