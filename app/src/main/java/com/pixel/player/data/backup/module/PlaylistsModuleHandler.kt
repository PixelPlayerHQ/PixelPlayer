package com.pixel.player.data.backup.module

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonElement
import com.google.gson.JsonParseException
import com.google.gson.JsonParser
import com.google.gson.reflect.TypeToken
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SmartPlaylistRule
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.fromPlaylistSource
import com.pixel.player.data.model.isAppPlaylistSource
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.PreferenceBackupEntry
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.di.BackupGson
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import timber.log.Timber
import java.io.File
import java.io.Reader
import java.io.Writer
import java.util.Base64
import java.util.concurrent.TimeUnit
import java.util.zip.CRC32
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The playlists made in the app, with their covers, and the playlist ordering preferences. The
 * copies of server playlists come from their server: they are neither backed up nor touched by a
 * restore.
 *
 * Song ids are matched against the current library on restore (see [BackupSongResolver]). Server
 * songs are kept by id whether or not their account is signed in here yet. Local songs that match
 * nothing yet, because the restore was made before the library scan has indexed them, are kept in
 * the [PendingRestoreStore] and added to the restored playlists as later library syncs find them.
 */
@Singleton
class PlaylistsModuleHandler @Inject constructor(
    @ApplicationContext private val context: Context,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val songResolver: BackupSongResolver,
    private val pendingStore: PendingRestoreStore,
    @BackupGson private val gson: Gson
) : BackupModuleHandler {

    override val section = BackupSection.PLAYLISTS

    override suspend fun export(out: Writer) = withContext(Dispatchers.IO) {
        val playlists = playlistPreferencesRepository.getPlaylistsOnce().filter { isAppPlaylistSource(it.source) }
        write(
            out,
            playlists,
            songMetadata = songResolver.metadataFor(playlists.flatMap { it.songIds }),
            covers = playlists.mapNotNull { playlist ->
                val cover = File(playlist.coverImageUri ?: return@mapNotNull null)
                if (cover.length() > 0L) playlist.id to cover else null
            }
        )
    }

    override suspend fun snapshot(out: Writer) = withContext(Dispatchers.IO) {
        write(out, playlistPreferencesRepository.getPlaylistsOnce(), songMetadata = emptyMap(), covers = emptyList())
    }

    private suspend fun write(
        out: Writer,
        playlists: List<Playlist>,
        songMetadata: Map<String, BackupSongMetadata>,
        covers: List<Pair<String, File>>
    ) {
        val json = gson.newJsonWriter(out)
        json.beginObject()
        json.name(PLAYLISTS)
        gson.toJson(playlists, PLAYLISTS_TYPE, json)
        json.name(ORDER_MODES)
        gson.toJson(playlistPreferencesRepository.playlistSongOrderModesFlow.first(), ORDER_MODES_TYPE, json)
        json.name(SORT_OPTION).value(playlistPreferencesRepository.playlistsSortOptionFlow.first())
        if (songMetadata.isNotEmpty()) {
            json.name(SONG_METADATA)
            gson.toJson(songMetadata, SONG_METADATA_TYPE, json)
        }
        if (covers.isNotEmpty()) {
            json.name(COVER_IMAGES).beginObject()
            covers.forEach { (playlistId, file) ->
                json.name(playlistId).value(Base64.getEncoder().encodeToString(file.readBytes()))
            }
            json.endObject()
        }
        json.endObject()
        json.flush()
    }

    override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) =
        withContext(Dispatchers.IO) {
            val json = JsonReader(payload)
            val backup = if (json.peek() == JsonToken.BEGIN_ARRAY) {
                readLegacyPreferences(json)
            } else {
                deleteUnusedCovers()
                readPayload(json, saveCover = ::saveCover)
            }
            val songs = backup.songMetadata ?: songMetadata
            val matcher = songResolver.matcher(songs)

            val pending = pendingRestoreOf(
                backup.playlists,
                songs,
                unresolvedSongIds = backup.playlists.flatMapTo(LinkedHashSet()) { it.songIds }
                    .filter { matcher.match(it) == null },
                matcher
            )
            if (pending == null) {
                pendingStore.clear(section)
            } else {
                pendingStore.replace(section) { out -> writePending(pending, out) }
            }

            // Unmatched songs are left out rather than kept under their backup ids, which may name
            // other songs here.
            replaceAppPlaylists(
                backup.playlists.map { playlist ->
                    playlist.copy(
                        songIds = playlist.songIds.mapNotNull(matcher::match),
                        coverImageUri = backup.coverPaths[playlist.id] ?: playlist.coverImageUri
                    )
                },
                backup.orderModes
            )
            playlistPreferencesRepository.setPlaylistsSortOption(
                backup.sortOption ?: SortOption.PlaylistNameAZ.storageKey
            )
            userPreferencesRepository.clearLegacyUserPlaylists()
        }

    /** Server playlists stay, and so does the song order set for them. */
    private suspend fun replaceAppPlaylists(playlists: List<Playlist>, orderModes: Map<String, String>) {
        val serverPlaylistIds = playlistPreferencesRepository.getPlaylistsOnce()
            .filterNot { isAppPlaylistSource(it.source) }
            .mapTo(HashSet()) { it.id }
        playlistPreferencesRepository.replaceAppPlaylists(playlists)
        val currentModes = playlistPreferencesRepository.playlistSongOrderModesFlow.first()
        playlistPreferencesRepository.setPlaylistSongOrderModes(
            orderModes.filterKeys { it !in serverPlaylistIds } + currentModes.filterKeys { it in serverPlaylistIds }
        )
    }

    override suspend fun rollback(snapshot: Reader) = withContext(Dispatchers.IO) {
        val saved = readPayload(JsonReader(snapshot), saveCover = { _, _ -> null })
        playlistPreferencesRepository.replaceAllPlaylists(saved.playlists)
        playlistPreferencesRepository.setPlaylistSongOrderModes(saved.orderModes)
        playlistPreferencesRepository.setPlaylistsSortOption(
            saved.sortOption ?: SortOption.PlaylistNameAZ.storageKey
        )
    }

    private fun writePending(pending: PendingPlaylistRestore, out: Writer): Boolean {
        gson.toJson(pending, out)
        return true
    }

    /**
     * What a restore of [playlists] still has to fill in once the library has the
     * [unresolvedSongIds], or null when no playlist is missing a song that can still resolve.
     */
    private fun pendingRestoreOf(
        playlists: List<Playlist>,
        songMetadata: Map<String, BackupSongMetadata>,
        unresolvedSongIds: Collection<String>,
        matcher: BackupSongResolver.Matcher
    ): PendingPlaylistRestore? {
        val resolvable = unresolvedSongIds.filterTo(LinkedHashSet(), matcher::canMatchLater)
        val waiting = playlists.filter { playlist -> playlist.songIds.any { it in resolvable } }
        if (waiting.isEmpty()) return null
        val waitingSongIds = waiting.flatMapTo(HashSet()) { it.songIds }
        return PendingPlaylistRestore(
            playlists = waiting,
            songMetadata = songMetadata,
            unresolvedSongIds = resolvable.filter { it in waitingSongIds }
        )
    }

    /**
     * Matches the waiting songs against the library again and adds the ones it has gained to their
     * restored playlists. Songs already in a playlist are left alone, so songs the user removed,
     * moved or added since the restore stay that way. The waiting songs are dropped once every one
     * that can resolve has, or the playlists missing them are gone.
     */
    override suspend fun applyPending(waiting: PendingRestoreStore.Records) = withContext(Dispatchers.IO) {
        val pending = waiting.read { reader ->
            try {
                gson.fromJson(reader, PendingPlaylistRestore::class.java)
            } catch (e: JsonParseException) {
                Timber.tag(TAG).w(e, "Dropping an unreadable pending playlist restore")
                null
            }
        }
        val unresolvedSongIds = pending?.unresolvedSongIds.orEmpty()
        if (pending == null || unresolvedSongIds.isEmpty()) {
            waiting.clear()
            return@withContext
        }

        val backupPlaylists = pending.playlists.orEmpty()
        val songMetadata = pending.songMetadata.orEmpty()
        val matcher = songResolver.matcher(songMetadata)
        val resolvedSongIds = backupPlaylists.flatMapTo(HashSet()) { it.songIds }.associateWith(matcher::match)
        val newlyResolved = unresolvedSongIds.filterTo(HashSet()) { resolvedSongIds[it] != null }

        val currentById = playlistPreferencesRepository.getPlaylistsOnce().associateBy { it.id }
        // Playlists deleted since the restore are left out, and so are smart playlists with a
        // rule, which rebuild their songs from it.
        val waitingPlaylists = backupPlaylists.filter { backup ->
            val current = currentById[backup.id]
            current != null && SmartPlaylistRule.fromPlaylistSource(current.source) == null
        }
        var grownCount = 0
        if (newlyResolved.isNotEmpty()) {
            waitingPlaylists.forEach { backup ->
                val edit = playlistPreferencesRepository.editPlaylist(backup.id, keepDate = true) { stored ->
                    stored.copy(
                        songIds = insertNewlyResolvedSongs(
                            stored.songIds, backup.songIds, newlyResolved, resolvedSongIds
                        )
                    )
                }
                if (edit != null && edit.after.songIds != edit.before.songIds) grownCount++
            }
        }

        val stillPending = pendingRestoreOf(waitingPlaylists, songMetadata, unresolvedSongIds - newlyResolved, matcher)
        if (grownCount > 0) {
            Timber.tag(TAG).i(
                "Pending playlist restore: $grownCount playlists grew, " +
                    "${stillPending?.unresolvedSongIds.orEmpty().size} songs still unresolved"
            )
        }
        // When this fails, the next retry reads the earlier file again, and counts the songs this
        // one added as the backup's copies instead of adding them twice.
        when (stillPending) {
            pending -> Unit
            null -> waiting.clear()
            else -> waiting.update { out -> writePending(stillPending, out) }
        }
    }

    /**
     * [current] plus a copy of its song for each [newlyResolved] position of [backupSongIds], so
     * a song the backup repeats is repeated here too. Each goes right after the copy that the
     * nearest earlier backup position put in the playlist, or first when there is none. Copies
     * the user added before the song resolved count as backup copies instead of getting another.
     * An unedited playlist ends up in backup order; songs the user removed, moved or added
     * stay as they are.
     */
    private fun insertNewlyResolvedSongs(
        current: List<String>,
        backupSongIds: List<String>,
        newlyResolved: Set<String>,
        resolvedSongIds: Map<String, String?>
    ): List<String> {
        val resolved = backupSongIds.map { resolvedSongIds[it] }
        // The copies of each song beyond the ones the backup's earlier resolved positions put
        // there were added by the user.
        val userCopies = HashMap<String, Int>()
        current.forEach { userCopies.merge(it, 1, Int::plus) }
        backupSongIds.forEachIndexed { index, backupId ->
            val songId = resolved[index]
            if (songId != null && backupId !in newlyResolved) userCopies.merge(songId, -1, Int::plus)
        }

        val songIds = current.toMutableList()
        // Which copy of its song each backup position stands for: 1 for the first, and so on.
        val copyNumbers = IntArray(backupSongIds.size)
        val copiesSoFar = HashMap<String, Int>()
        backupSongIds.forEachIndexed { index, backupId ->
            val songId = resolved[index] ?: return@forEachIndexed
            copyNumbers[index] = copiesSoFar.merge(songId, 1, Int::plus) ?: 1
            if (backupId !in newlyResolved) return@forEachIndexed
            val spare = userCopies[songId] ?: 0
            if (spare > 0) {
                userCopies[songId] = spare - 1
                return@forEachIndexed
            }
            val anchor = (index - 1 downTo 0).asSequence()
                .mapNotNull { previous ->
                    resolved[previous]?.let { songIds.indexOfCopy(it, copyNumbers[previous]) }
                }
                .firstOrNull { it >= 0 }
            songIds.add(anchor?.plus(1) ?: 0, songId)
        }
        return songIds
    }

    /** The index of copy [copy] of [songId], of its last copy when there are fewer, or -1. */
    private fun List<String>.indexOfCopy(songId: String, copy: Int): Int {
        var lastIndex = -1
        var seen = 0
        forEachIndexed { index, id ->
            if (id != songId) return@forEachIndexed
            lastIndex = index
            if (++seen == copy) return index
        }
        return lastIndex
    }

    /** The path of the saved cover, or null when [base64] isn't an image that can be saved. */
    private fun saveCover(playlistId: String, base64: String): String? = try {
        val bytes = Base64.getDecoder().decode(base64)
        // Named after its content: a cover the playlist has now stays whole for a rollback.
        val checksum = CRC32().apply { update(bytes) }.value.toString(16)
        val file = File(context.filesDir, "$COVER_FILE_PREFIX${playlistId}_$checksum.jpg")
        file.writeBytes(bytes)
        file.absolutePath
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Failed to restore cover image for playlist $playlistId")
        null
    }

    /** Covers of playlists an earlier restore replaced. A new one may not be in its playlist yet. */
    private suspend fun deleteUnusedCovers() {
        val used = playlistPreferencesRepository.getPlaylistsOnce()
            .mapNotNullTo(HashSet()) { playlist -> playlist.coverImageUri?.substringAfterLast('/') }
        val newestUnused = System.currentTimeMillis() - TimeUnit.HOURS.toMillis(1)
        context.filesDir.listFiles().orEmpty()
            .filter { it.name.startsWith(COVER_FILE_PREFIX) && it.name !in used && it.lastModified() < newestUnused }
            .forEach { it.delete() }
    }

    private fun readPayload(
        json: JsonReader,
        saveCover: (playlistId: String, base64: String) -> String?
    ): PlaylistsPayload {
        var playlists = emptyList<Playlist>()
        var orderModes = emptyMap<String, String>()
        var sortOption: String? = null
        var songMetadata: Map<String, BackupSongMetadata>? = null
        val coverPaths = HashMap<String, String>()

        json.beginObject()
        while (json.hasNext()) {
            val name = json.nextName()
            if (json.peek() == JsonToken.NULL) {
                json.nextNull()
                continue
            }
            when (name) {
                PLAYLISTS -> playlists = decodePlaylists(JsonParser.parseReader(json))
                ORDER_MODES -> orderModes = gson.fromJson(json, ORDER_MODES_TYPE)
                SORT_OPTION -> sortOption = json.nextString()
                SONG_METADATA -> songMetadata = gson.fromJson(json, SONG_METADATA_TYPE)
                COVER_IMAGES -> {
                    json.beginObject()
                    while (json.hasNext()) {
                        val playlistId = json.nextName()
                        saveCover(playlistId, json.nextString())?.let { coverPaths[playlistId] = it }
                    }
                    json.endObject()
                }
                else -> json.skipValue()
            }
        }
        json.endObject()
        return PlaylistsPayload(playlists, orderModes, sortOption, songMetadata, coverPaths)
    }

    /** Playlists as v1 and v2 backups have them: the preferences they were once stored in. */
    private fun readLegacyPreferences(json: JsonReader): PlaylistsPayload {
        val type = TypeToken.getParameterized(List::class.java, PreferenceBackupEntry::class.java).type
        val values = gson.fromJson<List<PreferenceBackupEntry>>(json, type).associate { it.key to it.stringValue }
        return PlaylistsPayload(
            playlists = values[LEGACY_USER_PLAYLISTS_KEY]?.let { decodePlaylists(JsonParser.parseString(it)) }.orEmpty(),
            orderModes = values[LEGACY_PLAYLIST_ORDER_MODES_KEY]
                ?.let { gson.fromJson<Map<String, String>>(it, ORDER_MODES_TYPE) }
                .orEmpty(),
            sortOption = values[LEGACY_PLAYLIST_SORT_OPTION_KEY],
            songMetadata = null,
            coverPaths = emptyMap()
        )
    }

    /** Gson would leave fields that an older backup lacks null instead of giving them their default. */
    private fun decodePlaylists(playlists: JsonElement): List<Playlist> = playlists.asJsonArray.mapNotNull { playlist ->
        try {
            PLAYLIST_JSON.decodeFromString<Playlist>(playlist.toString())
        } catch (e: SerializationException) {
            Timber.tag(TAG).w(e, "Skipping an invalid playlist in the backup")
            null
        }
    }

    private class PlaylistsPayload(
        val playlists: List<Playlist>,
        val orderModes: Map<String, String>,
        val sortOption: String?,
        /** Metadata for matching songs across devices, by backup song id. Null in older backups. */
        val songMetadata: Map<String, BackupSongMetadata>?,
        /** Where the backup's cover images were saved, by playlist id. */
        val coverPaths: Map<String, String>
    )

    /** The part of a restore kept in the [PendingRestoreStore] until its songs resolve. */
    private data class PendingPlaylistRestore(
        /** The backed-up playlists still missing songs, with their backup song ids. */
        val playlists: List<Playlist>? = null,
        val songMetadata: Map<String, BackupSongMetadata>? = null,
        /** Backup song ids that no library song has matched yet, but one still can. */
        val unresolvedSongIds: List<String>? = null
    )

    companion object {
        private const val TAG = "PlaylistsModuleHandler"
        private const val COVER_FILE_PREFIX = "playlist_cover_"

        private const val PLAYLISTS = "playlists"
        private const val ORDER_MODES = "playlistSongOrderModes"
        private const val SORT_OPTION = "playlistsSortOption"
        private const val SONG_METADATA = "songMetadata"
        private const val COVER_IMAGES = "coverImages"

        private val PLAYLIST_JSON = Json {
            ignoreUnknownKeys = true
            coerceInputValues = true
        }
        private val PLAYLISTS_TYPE = TypeToken.getParameterized(List::class.java, Playlist::class.java).type
        private val ORDER_MODES_TYPE =
            TypeToken.getParameterized(Map::class.java, String::class.java, String::class.java).type
        private val SONG_METADATA_TYPE =
            TypeToken.getParameterized(Map::class.java, String::class.java, BackupSongMetadata::class.java).type

        const val LEGACY_USER_PLAYLISTS_KEY = "user_playlists_json_v1"
        const val LEGACY_PLAYLIST_ORDER_MODES_KEY = "playlist_song_order_modes"
        const val LEGACY_PLAYLIST_SORT_OPTION_KEY = "playlists_sort_option"
        val PLAYLIST_KEYS = setOf(
            LEGACY_USER_PLAYLISTS_KEY,
            LEGACY_PLAYLIST_ORDER_MODES_KEY,
            LEGACY_PLAYLIST_SORT_OPTION_KEY
        )
    }
}
