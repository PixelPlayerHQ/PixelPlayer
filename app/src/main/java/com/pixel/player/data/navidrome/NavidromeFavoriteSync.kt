package com.pixel.player.data.navidrome

import android.content.SharedPreferences
import androidx.core.content.edit
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.favorites.CloudFavoriteSync
import com.pixel.player.data.favorites.FavoriteFirstLinkMode
import com.pixel.player.data.favorites.FavoritePushOutcome
import com.pixel.player.data.favorites.FavoriteRemote
import com.pixel.player.data.navidrome.sync.mayBeScanning
import com.pixel.player.data.navidrome.sync.mayHaveScannedBetween
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.SubsonicErrorCode
import com.pixel.player.data.network.navidrome.SubsonicException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException

/** The user's answer to "how should liked songs and server stars be combined?", stored per server account. */
enum class NavidromeFavoriteSyncChoice(val firstLinkMode: FavoriteFirstLinkMode?) {
    MERGE(FavoriteFirstLinkMode.MERGE),
    SERVER(FavoriteFirstLinkMode.SERVER),
    APP(FavoriteFirstLinkMode.APP),
    OFF(null);

    companion object {
        fun fromStorageKey(value: String?): NavidromeFavoriteSyncChoice? = entries.firstOrNull { it.name == value }
    }
}

/**
 * Favourite sync settings of the signed-in account.
 *
 * @property choice Null until the user answers the first-link question.
 */
data class NavidromeFavoriteSyncState(
    val accountKey: String? = null,
    val choice: NavidromeFavoriteSyncChoice? = null
) {
    val isEnabled: Boolean get() = choice?.firstLinkMode != null
    val needsChoice: Boolean get() = accountKey != null && choice == null
}

/** What each first-link mode would change, counted over songs of this server in the app's library. */
data class NavidromeFavoriteLinkPreview(
    /** Liked in the app, not starred on the server. */
    val appOnly: Int,
    /** Starred on the server, not liked in the app. */
    val serverOnly: Int,
    val both: Int
)

/** Why a first-link option can't be picked. */
enum class FavoriteLinkUnavailableReason {
    /** No app likes of this server's songs: keeping app likes would only remove server stars. */
    NO_APP_LIKES,

    /** The changes couldn't be counted (still loading, server unreachable or library not synced yet). */
    COUNTS_UNKNOWN
}

/** Where a first-link option removes likes or stars. */
enum class FavoriteLinkRemovalSide { APP, SERVER }

data class FavoriteLinkRemoval(val count: Int, val side: FavoriteLinkRemovalSide)

/**
 * Why [choice] can't be picked given [preview] (null while the changes can't be counted), or null
 * when it can. Options that may remove anything need known counts, so nothing is removed unseen.
 */
fun firstLinkUnavailableReason(
    choice: NavidromeFavoriteSyncChoice,
    preview: NavidromeFavoriteLinkPreview?
): FavoriteLinkUnavailableReason? = when (choice) {
    NavidromeFavoriteSyncChoice.MERGE, NavidromeFavoriteSyncChoice.OFF -> null
    NavidromeFavoriteSyncChoice.SERVER -> if (preview == null) FavoriteLinkUnavailableReason.COUNTS_UNKNOWN else null
    NavidromeFavoriteSyncChoice.APP -> when {
        preview == null -> FavoriteLinkUnavailableReason.COUNTS_UNKNOWN
        preview.appOnly + preview.both == 0 -> FavoriteLinkUnavailableReason.NO_APP_LIKES
        else -> null
    }
}

/** What [choice] removes on its first sync, needing confirmation; null when it removes nothing. */
fun firstLinkRemoval(
    choice: NavidromeFavoriteSyncChoice,
    preview: NavidromeFavoriteLinkPreview
): FavoriteLinkRemoval? = when (choice) {
    NavidromeFavoriteSyncChoice.SERVER ->
        preview.appOnly.takeIf { it > 0 }?.let { FavoriteLinkRemoval(it, FavoriteLinkRemovalSide.APP) }
    NavidromeFavoriteSyncChoice.APP ->
        preview.serverOnly.takeIf { it > 0 }?.let { FavoriteLinkRemoval(it, FavoriteLinkRemovalSide.SERVER) }
    NavidromeFavoriteSyncChoice.MERGE, NavidromeFavoriteSyncChoice.OFF -> null
}

/**
 * Two-way sync of Liked songs with the stars of one Subsonic account (Navidrome, gonic, LMS,
 * Nextcloud Music, Airsonic, Subsonic): `star`/`unstar` with repeated ids and `getStarred2`,
 * both part of every Subsonic API version the app supports.
 *
 * Nothing syncs until the user picks a [NavidromeFavoriteSyncChoice]; that choice and all queue and
 * baseline state live in [prefs] under the account key, so every account has its own.
 */
class NavidromeFavoriteSync(
    api: NavidromeApiService,
    /** The account whose songs (`navidrome://<accountId>/…`) this sync covers. */
    private val accountId: String,
    private val musicDao: MusicDao,
    private val favoritesDao: FavoritesDao,
    private val prefs: SharedPreferences,
    private val currentAccountKey: () -> String?,
    isLoggedIn: () -> Boolean,
    /** Whether the server's "scanning" answer is known to be stuck and means nothing. */
    ignoresScanFlag: () -> Boolean
) {
    private val remote = SubsonicFavoriteRemote(api, ignoresScanFlag)

    val engine = CloudFavoriteSync(
        tag = TAG,
        prefs = prefs,
        favoritesDao = favoritesDao,
        remote = remote,
        currentAccountKey = currentAccountKey,
        isLoggedIn = isLoggedIn,
        activeMode = { accountKey -> choiceFor(accountKey)?.firstLinkMode },
        loadMappings = ::loadMappings,
        keyPrefix = { accountKey -> "$KEY_STATE_PREFIX$accountKey|" }
    )

    private val _state = MutableStateFlow(readState())
    val state: StateFlow<NavidromeFavoriteSyncState> = _state.asStateFlow()

    /** Call after the signed-in account changed (login or logout). */
    fun onAccountChanged() {
        engine.beginNewSession()
        _state.value = readState()
    }

    suspend fun setChoice(choice: NavidromeFavoriteSyncChoice) {
        val accountKey = currentAccountKey() ?: return
        // Every choice starts from scratch: the next sync is a first link in the chosen mode.
        engine.resetStoredState()
        prefs.edit { putString(choiceKey(accountKey), choice.name) }
        _state.value = readState()
    }

    suspend fun sync(): Result<Unit> = engine.sync()

    /** Counts for the first-link dialog, or null while the server's songs aren't in the library yet. */
    suspend fun previewFirstLink(): Result<NavidromeFavoriteLinkPreview?> = withContext(Dispatchers.IO) {
        val mappings = loadMappings()
        if (mappings.isEmpty()) return@withContext Result.success(null)
        remote.fetchFavorites { true }.map { starred ->
            val localIds = favoritesDao.getFavoriteSongIdsOnce().toHashSet()
            var appOnly = 0
            var serverOnly = 0
            var both = 0
            mappings.forEach { (remoteId, songId) ->
                val local = songId in localIds
                val server = remoteId in starred
                when {
                    local && server -> both++
                    local -> appOnly++
                    server -> serverOnly++
                }
            }
            NavidromeFavoriteLinkPreview(appOnly = appOnly, serverOnly = serverOnly, both = both)
        }
    }

    private fun readState(): NavidromeFavoriteSyncState {
        val accountKey = currentAccountKey() ?: return NavidromeFavoriteSyncState()
        return NavidromeFavoriteSyncState(accountKey = accountKey, choice = choiceFor(accountKey))
    }

    private fun choiceFor(accountKey: String): NavidromeFavoriteSyncChoice? =
        NavidromeFavoriteSyncChoice.fromStorageKey(prefs.getString(choiceKey(accountKey), null))

    private suspend fun loadMappings(): Map<String, Long> {
        val mappings = musicDao.getNavidromeSongUriMappingsWithUriPrefix(NavidromeSongUri.accountPrefix(accountId))
        val result = HashMap<String, Long>(mappings.size)
        mappings.forEach { mapping ->
            NavidromeSongUri.parseId(mapping.contentUriString)?.let { result[it] = mapping.id }
        }
        return result
    }

    private companion object {
        const val TAG = "NavidromeFavorites"
        const val KEY_STATE_PREFIX = "favorite_sync|"
        const val KEY_CHOICE_PREFIX = "favorite_sync_choice|"

        fun choiceKey(accountKey: String) = "$KEY_CHOICE_PREFIX$accountKey"
    }
}

/**
 * Subsonic `star`/`unstar` with up to [favoriteBatchSize] repeated `id`s per call, and `getStarred2`.
 *
 * A Subsonic error (`status="failed"`) is the server refusing the change: it is dropped, not
 * retried. Some servers fail a whole batch for one unknown id, so a refused batch is retried one id
 * at a time to find the culprits. Network, HTTP and authentication failures stop the push and keep
 * the remaining ids queued.
 *
 * A scan hides songs for a while, and a hidden starred song looks unstarred. So stars read while
 * the server may have been scanning are a failed read, unless [ignoresScanFlag].
 */
internal class SubsonicFavoriteRemote(
    private val api: NavidromeApiService,
    private val ignoresScanFlag: () -> Boolean
) : FavoriteRemote {

    override suspend fun setFavorite(
        ids: List<String>,
        favorite: Boolean,
        isCurrent: () -> Boolean
    ): FavoritePushOutcome {
        val applied = HashSet<String>()
        val refused = HashSet<String>()
        val retry = HashSet<String>()
        var lastError: Throwable? = null
        val queue = ArrayDeque(ids.chunked(favoriteBatchSize(api.cachedCapabilities)))

        while (queue.isNotEmpty() && isCurrent()) {
            val chunk = queue.removeFirst()
            val error = (if (favorite) api.star(ids = chunk) else api.unstar(ids = chunk)).exceptionOrNull()
            when {
                error == null -> applied.addAll(chunk)
                isRetryableFavoriteFailure(error) -> {
                    lastError = error
                    retry.addAll(chunk)
                    break
                }
                chunk.size > 1 -> chunk.asReversed().forEach { queue.addFirst(listOf(it)) }
                else -> {
                    lastError = error
                    refused.addAll(chunk)
                }
            }
        }
        queue.forEach(retry::addAll)
        return FavoritePushOutcome(applied = applied, refused = refused, retry = retry, lastError = lastError)
    }

    override suspend fun fetchFavorites(isCurrent: () -> Boolean): Result<Map<String, Long?>> {
        if (ignoresScanFlag()) return readStars()
        val scanBefore = api.getScanStatus()
        if (mayBeScanning(scanBefore)) return Result.failure(NavidromeScanInProgressException())
        val stars = readStars()
        return if (stars.isSuccess && mayHaveScannedBetween(scanBefore, api.getScanStatus())) {
            Result.failure(NavidromeScanInProgressException())
        } else {
            stars
        }
    }

    private suspend fun readStars(): Result<Map<String, Long?>> = api.getStarred2().map { starred ->
        val songs = HashMap<String, Long?>(starred.songs.size)
        starred.songs.forEach { song -> if (song.id.isNotBlank()) songs[song.id] = song.starred }
        songs
    }
}

/** The server may be scanning its files, so its stars can't be read reliably right now. */
internal class NavidromeScanInProgressException : IOException("The server may be scanning its library")

/** Ids per `star`/`unstar` call: form POST bodies are large; GET query strings stay well under 8 KB. */
internal fun favoriteBatchSize(capabilities: ServerCapabilities?): Int =
    if (capabilities?.usesFormPost == true) 500 else 100

/**
 * Whether a failed favourite push should stay queued. Only a Subsonic error about the request
 * itself is final; credential errors (40-44) say nothing about the song and are retried later.
 */
internal fun isRetryableFavoriteFailure(error: Throwable): Boolean =
    error !is SubsonicException || error.code in SubsonicErrorCode.WRONG_CREDENTIALS..SubsonicErrorCode.INVALID_API_KEY
