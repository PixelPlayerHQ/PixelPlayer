package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * Identifies one account on one Subsonic-compatible server. Per-account state (credentials,
 * sync markers, pending changes) is stored behind this key.
 *
 * Derived from the normalized server URL and the username. API-key accounts whose server
 * doesn't report the key's owner (`tokenInfo`) have a blank username.
 */
@JvmInline
value class NavidromeAccountKey(val value: String) {

    /**
     * The account's short id: 16 lowercase hex characters of the key's SHA-256. It goes into song
     * and cover URIs, unified ids and cache names, and is the same on every device for the same
     * server and user, so backups and covers carry over.
     */
    val accountId: String
        get() = MessageDigest.getInstance("SHA-256")
            .digest(value.toByteArray(Charsets.UTF_8))
            .take(ACCOUNT_ID_BYTES)
            .joinToString("") { "%02x".format(it) }

    companion object {
        private const val ACCOUNT_ID_BYTES = 8

        fun of(serverUrl: String, username: String): NavidromeAccountKey {
            val url = NavidromeCredentials(serverUrl, username, "").normalizedServerUrl
            return NavidromeAccountKey("$url|${username.trim()}")
        }

        /** Whether [value] has the shape of an [accountId]. */
        fun isAccountId(value: String): Boolean =
            value.length == ACCOUNT_ID_BYTES * 2 && value.all { it in '0'..'9' || it in 'a'..'f' }
    }
}

/**
 * What the user entered on the login screen.
 *
 * @property secret The password, or the API key for [NavidromeAuthMethod.API_KEY].
 * @property probedCapabilities Capabilities read by `probeServer` for this URL, reused so
 *   login doesn't have to read them again.
 */
data class NavidromeLoginRequest(
    val serverUrl: String,
    val username: String,
    val secret: String,
    val authMethod: NavidromeAuthMethod,
    val probedCapabilities: ServerCapabilities? = null
) {
    val credentials: NavidromeCredentials
        get() = NavidromeCredentials(serverUrl.trim(), username.trim(), secret)

    /** Whether the Connect action can run: API keys need no username. */
    val isComplete: Boolean
        get() = credentials.isValidFor(authMethod)
}

/** A signed-in account as shown on the accounts and dashboard screens. */
data class NavidromeAccountSummary(
    val id: String,
    val serverUrl: String,
    val username: String,
    val authMethod: NavidromeAuthMethod,
    val capabilities: ServerCapabilities?,
    /** The name the user gave the account; null shows [defaultName]. */
    val customName: String? = null,
    val enabled: Boolean = true
) {
    val key: NavidromeAccountKey
        get() = NavidromeAccountKey.of(serverUrl, username)

    /** The username, or the server host for API-key accounts without one. */
    val defaultName: String
        get() = username.ifBlank { serverHost }

    val displayName: String
        get() = customName?.takeIf { it.isNotBlank() } ?: defaultName

    val serverHost: String
        get() = NavidromeCredentials(serverUrl, "", "").normalizedHttpUrlOrNull?.host ?: serverUrl
}

/** Saved credentials of one account, restored on startup with the auth method they were saved with. */
data class NavidromeStoredAccount(
    val credentials: NavidromeCredentials,
    val authMethod: NavidromeAuthMethod,
    val capabilities: ServerCapabilities?
) {
    companion object {
        /**
         * Rebuilds a saved account from its stored fields. Returns null when a field the stored
         * auth method needs is missing (API keys need no username) or the URL is no longer
         * allowed, e.g. plain HTTP to a remote host.
         */
        fun restore(
            serverUrl: String?,
            username: String?,
            secret: String?,
            authMethodKey: String?,
            capabilitiesJson: String?
        ): NavidromeStoredAccount? {
            val authMethod = NavidromeAuthMethod.fromStorageKey(authMethodKey)
            val credentials = NavidromeCredentials(serverUrl.orEmpty(), username.orEmpty(), secret.orEmpty())
            if (!credentials.isValidFor(authMethod)) return null
            if (credentials.connectionValidationError() != null) return null
            return NavidromeStoredAccount(
                credentials = credentials,
                authMethod = authMethod,
                capabilities = ServerCapabilities.fromJson(capabilitiesJson)
            )
        }
    }
}

/**
 * One saved account: credentials and everything the app remembers about it that isn't sync state.
 *
 * @property legacyIds The account migrated from the single-server version. It keeps the unified
 *   song and album ids, app playlist ids and covers it had, so likes, playlists, play history and
 *   downloads that point at them stay valid; every other account derives 64-bit ids.
 * @property musicFolderIds The music folders to sync; empty for all of them.
 */
data class NavidromeAccountRecord(
    val credentials: NavidromeCredentials,
    val authMethod: NavidromeAuthMethod,
    val capabilities: ServerCapabilities?,
    val customName: String? = null,
    val enabled: Boolean = true,
    val legacyIds: Boolean = false,
    val lastFullSyncTime: Long = 0L,
    val musicFolderIds: Set<String> = emptySet(),
    val addedAt: Long = 0L
) {
    val key: NavidromeAccountKey
        get() = NavidromeAccountKey.of(credentials.normalizedServerUrl, credentials.username)

    val id: String
        get() = key.accountId

    fun toSummary(): NavidromeAccountSummary = NavidromeAccountSummary(
        id = id,
        serverUrl = credentials.normalizedServerUrl,
        username = credentials.username,
        authMethod = authMethod,
        capabilities = capabilities,
        customName = customName,
        enabled = enabled
    )
}

/** JSON form of the saved accounts. Entries that no longer restore (see [NavidromeStoredAccount.restore]) are dropped. */
internal object NavidromeAccountCodec {
    private const val KEY_SERVER_URL = "serverUrl"
    private const val KEY_USERNAME = "username"
    private const val KEY_SECRET = "secret"
    private const val KEY_AUTH_METHOD = "authMethod"
    private const val KEY_CAPABILITIES = "capabilities"
    private const val KEY_NAME = "name"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_LEGACY_IDS = "legacyIds"
    private const val KEY_LAST_FULL_SYNC = "lastFullSync"
    private const val KEY_MUSIC_FOLDERS = "musicFolders"
    private const val KEY_ADDED_AT = "addedAt"

    fun encode(accounts: List<NavidromeAccountRecord>): String = JSONArray().apply {
        accounts.forEach { account ->
            put(
                JSONObject().apply {
                    put(KEY_SERVER_URL, account.credentials.normalizedServerUrl)
                    put(KEY_USERNAME, account.credentials.username)
                    put(KEY_SECRET, account.credentials.password)
                    put(KEY_AUTH_METHOD, account.authMethod.name)
                    account.capabilities?.let { put(KEY_CAPABILITIES, it.toJson()) }
                    account.customName?.let { put(KEY_NAME, it) }
                    put(KEY_ENABLED, account.enabled)
                    put(KEY_LEGACY_IDS, account.legacyIds)
                    put(KEY_LAST_FULL_SYNC, account.lastFullSyncTime)
                    put(KEY_MUSIC_FOLDERS, JSONArray(account.musicFolderIds.sorted()))
                    put(KEY_ADDED_AT, account.addedAt)
                }
            )
        }
    }.toString()

    fun decode(json: String?): List<NavidromeAccountRecord> {
        if (json.isNullOrBlank()) return emptyList()
        val array = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val seen = HashSet<String>()
        return (0 until array.length()).mapNotNull { index ->
            val obj = array.optJSONObject(index) ?: return@mapNotNull null
            val stored = NavidromeStoredAccount.restore(
                serverUrl = obj.optString(KEY_SERVER_URL),
                username = obj.optString(KEY_USERNAME),
                secret = obj.optString(KEY_SECRET),
                authMethodKey = obj.optString(KEY_AUTH_METHOD),
                capabilitiesJson = obj.optString(KEY_CAPABILITIES).ifEmpty { null }
            ) ?: return@mapNotNull null
            val folders = obj.optJSONArray(KEY_MUSIC_FOLDERS)
            NavidromeAccountRecord(
                credentials = stored.credentials.copy(serverUrl = stored.credentials.normalizedServerUrl),
                authMethod = stored.authMethod,
                capabilities = stored.capabilities,
                customName = obj.optString(KEY_NAME).ifBlank { null },
                enabled = obj.optBoolean(KEY_ENABLED, true),
                legacyIds = obj.optBoolean(KEY_LEGACY_IDS, false),
                lastFullSyncTime = obj.optLong(KEY_LAST_FULL_SYNC, 0L),
                musicFolderIds = folders?.let { list ->
                    (0 until list.length()).mapNotNullTo(LinkedHashSet()) { list.optString(it).ifBlank { null } }
                }.orEmpty(),
                addedAt = obj.optLong(KEY_ADDED_AT, 0L)
            ).takeIf { seen.add(it.id) }
        }
    }
}
