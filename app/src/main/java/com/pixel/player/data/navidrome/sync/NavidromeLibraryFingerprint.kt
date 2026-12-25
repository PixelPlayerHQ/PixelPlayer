package com.pixel.player.data.navidrome.sync

import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.SubsonicException
import com.pixel.player.data.network.navidrome.SubsonicScanStatus
import com.pixel.player.data.network.navidrome.isUnsupportedEndpointError
import org.json.JSONArray
import org.json.JSONObject

/**
 * A cheap reading of "has the server's library changed?", taken before each catalog pass.
 *
 * @property lastScan `getScanStatus.lastScan` (Navidrome and other OpenSubsonic servers).
 * @property songCount `getScanStatus.count`; on its own it misses tag edits, so it never proves
 *   "unchanged" by itself.
 * @property folderLastModified `getIndexes.lastModified` per synced music folder (`""` for the whole
 *   library). Navidrome and Airsonic set it to the last scan time; gonic and LMS report 0.
 * @property folderIds The music folders the catalog pass covers, so a new selection always syncs.
 */
data class NavidromeLibraryFingerprint(
    val serverType: String?,
    val serverVersion: String?,
    val lastScan: Long?,
    val songCount: Long?,
    val folderLastModified: Map<String, Long>,
    val folderIds: List<String>
) {
    /** Whether a rescan on the server would change this; without that, equal readings prove nothing. */
    val canDetectChanges: Boolean
        get() = (lastScan ?: 0L) > 0L || folderLastModified.values.any { it > 0L }

    internal fun toJson(): JSONObject = JSONObject().apply {
        serverType?.let { put(KEY_TYPE, it) }
        serverVersion?.let { put(KEY_VERSION, it) }
        lastScan?.let { put(KEY_LAST_SCAN, it) }
        songCount?.let { put(KEY_COUNT, it) }
        put(KEY_FOLDER_LAST_MODIFIED, JSONObject(folderLastModified))
        put(KEY_FOLDERS, JSONArray(folderIds))
    }

    internal companion object {
        private const val KEY_TYPE = "type"
        private const val KEY_VERSION = "version"
        private const val KEY_LAST_SCAN = "lastScan"
        private const val KEY_COUNT = "count"
        private const val KEY_FOLDER_LAST_MODIFIED = "folderLastModified"
        private const val KEY_FOLDERS = "folders"

        fun fromJson(obj: JSONObject): NavidromeLibraryFingerprint {
            val lastModified = obj.optJSONObject(KEY_FOLDER_LAST_MODIFIED)
            val folders = obj.optJSONArray(KEY_FOLDERS)
            return NavidromeLibraryFingerprint(
                serverType = obj.optString(KEY_TYPE).ifEmpty { null },
                serverVersion = obj.optString(KEY_VERSION).ifEmpty { null },
                lastScan = if (obj.has(KEY_LAST_SCAN)) obj.getLong(KEY_LAST_SCAN) else null,
                songCount = if (obj.has(KEY_COUNT)) obj.getLong(KEY_COUNT) else null,
                folderLastModified = lastModified?.keys()?.asSequence()
                    ?.associateWith { lastModified.getLong(it) }
                    .orEmpty(),
                folderIds = folders?.let { array -> List(array.length()) { array.getString(it) } }.orEmpty()
            )
        }
    }
}

/** Key of the whole library (no `musicFolderId`) in [NavidromeLibraryFingerprint.folderLastModified]. */
internal const val ALL_FOLDERS_KEY = ""

/**
 * Reads the fingerprint for [folderIds] (`null` = whole library) around the server's [scanStatus].
 * Endpoints a server lacks or that fail only leave their part out; [previous] supplies
 * `ifModifiedSince` so an unchanged index comes back without its artists.
 */
internal suspend fun readNavidromeLibraryFingerprint(
    api: NavidromeApiService,
    capabilities: ServerCapabilities,
    folderIds: List<String?>,
    scanStatus: SubsonicScanStatus?,
    previous: NavidromeLibraryFingerprint?
): NavidromeLibraryFingerprint {
    val folderKeys = folderIds.map { it ?: ALL_FOLDERS_KEY }
    val lastModified = buildMap {
        folderIds.forEachIndexed { index, folderId ->
            val key = folderKeys[index]
            val since = previous?.folderLastModified?.get(key)?.takeIf { it > 0L }
            api.getIndexes(musicFolderId = folderId, ifModifiedSince = since).getOrNull()
                ?.lastModified
                ?.let { put(key, it) }
        }
    }
    return NavidromeLibraryFingerprint(
        serverType = capabilities.type,
        serverVersion = capabilities.serverVersion,
        lastScan = scanStatus?.lastScan,
        songCount = scanStatus?.count,
        folderLastModified = lastModified,
        folderIds = folderKeys
    )
}

/** Whether the server says it is scanning its files, or whether that is unknown because it didn't answer. */
internal fun mayBeScanning(status: Result<SubsonicScanStatus>): Boolean =
    status.fold(onSuccess = { it.scanning }, onFailure = { !isScanStatusUnavailable(it) })

/**
 * Whether the server may have scanned its files somewhere between the readings [before] and [after],
 * which makes what it listed in the meantime unreliable: Navidrome hides moved and renamed files
 * when a scan starts and brings them back under the same ids later on. Only two readings that say
 * the same prove there was none, or two refusals of a server without `getScanStatus`.
 */
internal fun mayHaveScannedBetween(before: Result<SubsonicScanStatus>, after: Result<SubsonicScanStatus>): Boolean =
    mayBeScanning(before) || mayBeScanning(after) || before.getOrNull() != after.getOrNull()

/** Whether [error] is the server's refusal of `getScanStatus`, and not a request that failed this once. */
private fun isScanStatusUnavailable(error: Throwable): Boolean =
    isUnsupportedEndpointError(error) || (error is SubsonicException && !error.isAuthenticationFailure)

/**
 * Whether the catalog pass can be skipped: the server reports the same library as when the cached
 * one was committed, that commit was complete, and the cache still holds what it wrote.
 */
internal fun isNavidromeLibraryUnchanged(
    state: NavidromeSyncState,
    current: NavidromeLibraryFingerprint,
    cachedLibrarySongCount: Int
): Boolean = current.canDetectChanges &&
    state.catalogComplete &&
    state.libraryFingerprint == current &&
    state.librarySongCount == cachedLibrarySongCount
