package com.pixel.player.data.navidrome.sync

import android.content.Context
import com.pixel.player.data.stream.CloudArtistCredit
import com.pixel.player.data.stream.CloudArtistCreditCodec
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.IOException
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Identifies one account on one server: the normalized server URL plus the trimmed username (the
 * same value as [com.pixel.player.data.navidrome.NavidromeAccountKey]). Everything a
 * sync remembers is stored under this key.
 */
internal fun navidromeServerKey(normalizedServerUrl: String, username: String?): String =
    com.pixel.player.data.navidrome.NavidromeAccountKey.of(normalizedServerUrl, username.orEmpty()).value

/** A short, file-name-safe digest of a [navidromeServerKey]: the account's id. */
internal fun navidromeServerKeyDigest(serverKey: String): String =
    com.pixel.player.data.navidrome.NavidromeAccountKey(serverKey).accountId

/**
 * What a sync remembers about one server between runs.
 *
 * @property libraryFingerprint The change-check reading taken before the last committed catalog pass.
 * @property catalogComplete Whether the cached library songs are the server's complete catalog. Turns
 *   false when a catalog pass fails or runs while the server scans its files; until one succeeds the
 *   unified library only adds songs and never deletes them (with their favourites, lyrics and
 *   playlist entries).
 * @property scanningSince When the server was first seen scanning while it listed the songs it listed
 *   last, 0 when the last pass saw no scan. See [NavidromeLibrarySync].
 * @property songsListedWhileScanning A digest of those songs. The cached library can hold more.
 * @property librarySongCount Cached library rows written by that pass. A different row count means the
 *   cache was cleared or replaced since, so the change check can't skip the next pass.
 * @property playlistFingerprints Playlist id to the `changed|songCount` of the copy that is cached.
 * @property songCacheRevision Counts writes to the cached songs; part of [unifiedLibraryState].
 * @property unifiedLibraryState What the last unified-library rebuild was built from.
 * @property lastError The last failed sync's message, cleared by a successful one.
 */
data class NavidromeSyncState(
    val libraryFingerprint: NavidromeLibraryFingerprint? = null,
    val catalogComplete: Boolean = false,
    val scanningSince: Long = 0L,
    val songsListedWhileScanning: String? = null,
    val librarySongCount: Int = 0,
    val playlistFingerprints: Map<String, String> = emptyMap(),
    val songCacheRevision: Long = 0L,
    val unifiedLibraryState: String? = null,
    val lastError: String? = null
) {
    /** Whether the last pass ran into a server scan, so another one should follow soon. */
    val isWaitingForScan: Boolean
        get() = scanningSince > 0L && !catalogComplete

    /** Whether the server's "scanning" answer is known to be stuck and means nothing. */
    val ignoresScanFlag: Boolean
        get() = scanningSince > 0L && catalogComplete

    internal fun toJson(): String = JSONObject().apply {
        libraryFingerprint?.let { put(KEY_LIBRARY_FINGERPRINT, it.toJson()) }
        put(KEY_CATALOG_COMPLETE, catalogComplete)
        put(KEY_SCANNING_SINCE, scanningSince)
        songsListedWhileScanning?.let { put(KEY_SCANNED_SONGS, it) }
        put(KEY_LIBRARY_SONG_COUNT, librarySongCount)
        put(KEY_PLAYLISTS, JSONObject(playlistFingerprints))
        put(KEY_SONG_CACHE_REVISION, songCacheRevision)
        unifiedLibraryState?.let { put(KEY_UNIFIED_STATE, it) }
        lastError?.let { put(KEY_LAST_ERROR, it) }
    }.toString()

    internal companion object {
        private const val KEY_LIBRARY_FINGERPRINT = "libraryFingerprint"
        private const val KEY_CATALOG_COMPLETE = "catalogComplete"
        private const val KEY_SCANNING_SINCE = "scanningSince"
        private const val KEY_SCANNED_SONGS = "songsListedWhileScanning"
        private const val KEY_LIBRARY_SONG_COUNT = "librarySongCount"
        private const val KEY_PLAYLISTS = "playlists"
        private const val KEY_SONG_CACHE_REVISION = "songCacheRevision"
        private const val KEY_UNIFIED_STATE = "unifiedState"
        private const val KEY_LAST_ERROR = "lastError"

        fun fromJson(json: String): NavidromeSyncState {
            val obj = JSONObject(json)
            val playlists = obj.optJSONObject(KEY_PLAYLISTS)
            return NavidromeSyncState(
                libraryFingerprint = obj.optJSONObject(KEY_LIBRARY_FINGERPRINT)
                    ?.let(NavidromeLibraryFingerprint::fromJson),
                catalogComplete = obj.optBoolean(KEY_CATALOG_COMPLETE, false),
                scanningSince = obj.optLong(KEY_SCANNING_SINCE, 0L),
                songsListedWhileScanning = obj.optString(KEY_SCANNED_SONGS).ifEmpty { null },
                librarySongCount = obj.optInt(KEY_LIBRARY_SONG_COUNT, 0),
                playlistFingerprints = playlists?.keys()?.asSequence()
                    ?.associateWith { playlists.getString(it) }
                    .orEmpty(),
                songCacheRevision = obj.optLong(KEY_SONG_CACHE_REVISION, 0L),
                unifiedLibraryState = obj.optString(KEY_UNIFIED_STATE).ifEmpty { null },
                lastError = obj.optString(KEY_LAST_ERROR).ifEmpty { null }
            )
        }
    }
}

/**
 * Per-server sync state, one small JSON file per server, plus each server's album cover map and
 * song artist lists.
 *
 * Kept out of Room (no schema change) and in `noBackupFilesDir`: a restored backup must never claim
 * a complete library the device doesn't have. Writes are synchronous so a recorded revision is on
 * disk before the write it describes starts.
 */
@Singleton
class NavidromeSyncStateStore internal constructor(private val directory: File) {

    @Inject
    constructor(@ApplicationContext context: Context) : this(File(context.noBackupFilesDir, DIRECTORY))

    private val lock = Any()
    private val states = HashMap<String, NavidromeSyncState>()

    fun read(serverKey: String): NavidromeSyncState = synchronized(lock) {
        states.getOrPut(serverKey) {
            readText(stateFile(serverKey))
                ?.let { json -> runCatching { NavidromeSyncState.fromJson(json) }.getOrNull() }
                ?: NavidromeSyncState()
        }
    }

    fun update(serverKey: String, transform: (NavidromeSyncState) -> NavidromeSyncState): NavidromeSyncState =
        synchronized(lock) {
            val updated = transform(read(serverKey))
            states[serverKey] = updated
            writeText(stateFile(serverKey), updated.toJson())
            updated
        }

    /** Album id to the album's own `coverArt` id, from the last committed catalog pass. */
    fun readAlbumCoverArt(serverKey: String): Map<String, String> {
        val json = synchronized(lock) { readText(albumCoverFile(serverKey)) } ?: return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            obj.keys().asSequence().associateWith { obj.getString(it) }
        }.getOrDefault(emptyMap())
    }

    fun writeAlbumCoverArt(serverKey: String, coverArtByAlbumId: Map<String, String>) {
        val json = JSONObject(coverArtByAlbumId).toString()
        synchronized(lock) { writeText(albumCoverFile(serverKey), json) }
    }

    /**
     * Song id to the song's OpenSubsonic artist lists, for the library songs of the last committed
     * catalog pass whose lists say more than their credit strings.
     */
    fun readArtistCredits(serverKey: String): Map<String, CloudArtistCredit> {
        val json = synchronized(lock) { readText(artistCreditsFile(serverKey)) } ?: return emptyMap()
        return CloudArtistCreditCodec.decode(json)
    }

    /** Whether a catalog pass has recorded artist lists since this was added; older caches lack them. */
    fun hasArtistCredits(serverKey: String): Boolean = synchronized(lock) { artistCreditsFile(serverKey).isFile }

    fun writeArtistCredits(serverKey: String, credits: Map<String, CloudArtistCredit>) {
        val json = CloudArtistCreditCodec.encode(credits)
        synchronized(lock) { writeText(artistCreditsFile(serverKey), json) }
    }

    /** Forgets [serverKey]'s state, as removing its account does. */
    fun clear(serverKey: String) = synchronized(lock) {
        states.remove(serverKey)
        listOf(stateFile(serverKey), albumCoverFile(serverKey), artistCreditsFile(serverKey)).forEach { it.delete() }
    }

    private fun stateFile(serverKey: String) = File(directory, "${navidromeServerKeyDigest(serverKey)}.json")

    private fun albumCoverFile(serverKey: String) =
        File(directory, "${navidromeServerKeyDigest(serverKey)}.album_covers.json")

    private fun artistCreditsFile(serverKey: String) =
        File(directory, "${navidromeServerKeyDigest(serverKey)}.artist_credits.json")

    private fun readText(file: File): String? = try {
        if (file.isFile) file.readText() else null
    } catch (e: IOException) {
        Timber.w(e, "$TAG: Could not read ${file.name}")
        null
    }

    private fun writeText(file: File, text: String) {
        try {
            directory.mkdirs()
            val temp = File(directory, "${file.name}.tmp")
            temp.writeText(text)
            if (!temp.renameTo(file)) {
                file.delete()
                if (!temp.renameTo(file)) throw IOException("Could not replace ${file.name}")
            }
        } catch (e: IOException) {
            Timber.w(e, "$TAG: Could not write ${file.name}")
        }
    }

    private companion object {
        const val TAG = "NavidromeSyncState"
        const val DIRECTORY = "navidrome_sync"
    }
}
