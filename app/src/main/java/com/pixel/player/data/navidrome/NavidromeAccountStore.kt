@file:Suppress("DEPRECATION")

package com.pixel.player.data.navidrome

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import com.pixel.player.data.preferences.CredentialPreferences
import com.pixel.player.data.preferences.openCredentialPreferences
import com.pixel.player.data.preferences.plainCredentialPreferences
import com.pixel.player.data.preferences.putAll
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The saved Navidrome / Subsonic accounts, in the encrypted `navidrome_prefs` file (excluded from
 * Android backups and from the app's settings backup, so secrets never leave the device).
 *
 * The same file holds per-account favourite sync state under account-key-prefixed keys ([prefs]).
 */
@Singleton
class NavidromeAccountStore internal constructor(
    /** Encrypted preferences shared with per-account state such as favourite sync. */
    val prefs: SharedPreferences,
    private val clock: () -> Long = System::currentTimeMillis,
    /** Told whether any account is saved: once the store is open, and before the first account is written. */
    private val onHasAccounts: (Boolean) -> Unit = {},
    /** What took the place of [prefs] while the encrypted file couldn't be opened; it is moved into [prefs]. */
    plainPrefs: SharedPreferences? = null
) {
    @Inject
    constructor(@ApplicationContext context: Context, presence: NavidromeAccountPresence) : this(
        openCredentialPreferences(context, PREFS_NAME),
        plainCredentialPreferences(context, PREFS_NAME),
        presence
    )

    private constructor(
        opened: CredentialPreferences,
        plainPrefs: SharedPreferences,
        presence: NavidromeAccountPresence
    ) : this(
        opened.prefs,
        onHasAccounts = { hasAccounts -> if (hasAccounts || !opened.isFallback) presence.update(hasAccounts) },
        plainPrefs = plainPrefs.takeUnless { opened.isFallback }
    )

    private val lock = Any()
    private val _accounts = MutableStateFlow(takeOver(plainPrefs, migrateAndLoad()))

    init {
        onHasAccounts(_accounts.value.isNotEmpty())
    }

    /** Every saved account, enabled or not, in the order they were added. */
    val accounts: StateFlow<List<NavidromeAccountRecord>> = _accounts.asStateFlow()

    /** The account legacy `navidrome://<id>` URIs (e.g. from restored OSS backups) resolve to. */
    val legacyAccountId: String?
        get() = _accounts.value.firstOrNull { it.legacyIds }?.id
            ?: _accounts.value.singleOrNull { it.enabled }?.id

    fun get(accountId: String): NavidromeAccountRecord? = _accounts.value.firstOrNull { it.id == accountId }

    /** Adds [record], or replaces the saved account with the same id. */
    fun upsert(record: NavidromeAccountRecord): NavidromeAccountRecord = synchronized(lock) {
        val current = _accounts.value
        val index = current.indexOfFirst { it.id == record.id }
        val saved = if (index >= 0) {
            record
        } else {
            record.copy(addedAt = record.addedAt.takeIf { it > 0L } ?: clock())
        }
        write(if (index >= 0) current.toMutableList().apply { set(index, saved) } else current + saved)
        saved
    }

    /** Applies [transform] to the saved account [accountId]; null when there is none. */
    fun update(accountId: String, transform: (NavidromeAccountRecord) -> NavidromeAccountRecord): NavidromeAccountRecord? =
        synchronized(lock) {
            val current = _accounts.value
            val index = current.indexOfFirst { it.id == accountId }
            if (index < 0) return@synchronized null
            val updated = transform(current[index])
            check(updated.id == accountId) { "An update must not change the account" }
            if (updated != current[index]) write(current.toMutableList().apply { set(index, updated) })
            updated
        }

    /** Forgets [accountId] and the per-account state other parts keep in [prefs] under [key]. */
    fun remove(accountId: String, key: NavidromeAccountKey) = synchronized(lock) {
        val remaining = _accounts.value.filterNot { it.id == accountId }
        prefs.edit {
            prefs.all.keys.filter { stored -> stored.contains("|${key.value}|") || stored.endsWith("|${key.value}") }
                .forEach(::remove)
        }
        write(remaining)
    }

    private fun write(accounts: List<NavidromeAccountRecord>) {
        // Before the account itself: a process death in between must not leave a saved account unseen.
        if (_accounts.value.isEmpty() && accounts.isNotEmpty()) onHasAccounts(true)
        prefs.edit { putString(KEY_ACCOUNTS, NavidromeAccountCodec.encode(accounts)) }
        _accounts.value = accounts
    }

    private fun migrateAndLoad(): List<NavidromeAccountRecord> {
        prefs.getString(KEY_ACCOUNTS, null)?.let { return NavidromeAccountCodec.decode(it) }
        val legacy = legacyAccount()
        val accounts = listOfNotNull(legacy)
        prefs.edit {
            putString(KEY_ACCOUNTS, NavidromeAccountCodec.encode(accounts))
            LEGACY_KEYS.forEach(::remove)
        }
        if (legacy != null) Timber.i("NavidromeAccounts: migrated the saved account to the account list")
        return accounts
    }

    /**
     * Adds the accounts in [plainPrefs] to [accounts], with their sync state, and empties that file.
     * An account in both was signed in to again because it seemed to be gone: the new sign-in
     * counts, and the ids, name and folders it had before stay.
     */
    private fun takeOver(
        plainPrefs: SharedPreferences?,
        accounts: List<NavidromeAccountRecord>
    ): List<NavidromeAccountRecord> {
        val saved = plainPrefs?.all.orEmpty()
        if (plainPrefs == null || saved.isEmpty()) return accounts
        val merged = accounts.associateByTo(LinkedHashMap()) { it.id }
        NavidromeAccountCodec.decode(saved[KEY_ACCOUNTS] as? String).forEach { added ->
            merged[added.id] = merged[added.id]?.let { known ->
                known.copy(
                    credentials = added.credentials,
                    authMethod = added.authMethod,
                    capabilities = added.capabilities ?: known.capabilities,
                    enabled = added.enabled,
                    // Synced under other ids meanwhile: the library needs a full sync to get these back.
                    lastFullSyncTime = if (known.legacyIds == added.legacyIds) added.lastFullSyncTime else 0L
                )
            } ?: added
        }
        val result = merged.values.toList()
        val isMoved = prefs.edit()
            .putAll(saved - KEY_ACCOUNTS)
            .putString(KEY_ACCOUNTS, NavidromeAccountCodec.encode(result))
            .commit()
        if (isMoved) plainPrefs.edit(commit = true) { clear() }
        return result
    }

    private fun legacyAccount(): NavidromeAccountRecord? {
        val serverUrl = prefs.getString(LEGACY_SERVER_URL, null)?.takeIf { it.isNotBlank() } ?: return null
        val stored = NavidromeStoredAccount.restore(
            serverUrl = serverUrl,
            username = prefs.getString(LEGACY_USERNAME, null),
            secret = prefs.getString(LEGACY_PASSWORD, null),
            authMethodKey = prefs.getString(LEGACY_AUTH_METHOD, null),
            capabilitiesJson = prefs.getString(LEGACY_CAPABILITIES, null)
        ) ?: return null
        return NavidromeAccountRecord(
            credentials = stored.credentials.copy(serverUrl = stored.credentials.normalizedServerUrl),
            authMethod = stored.authMethod,
            capabilities = stored.capabilities,
            legacyIds = true,
            lastFullSyncTime = prefs.getLong(LEGACY_LAST_FULL_SYNC, 0L),
            addedAt = clock()
        )
    }

    internal companion object {
        private const val PREFS_NAME = "navidrome_prefs"
        private const val KEY_ACCOUNTS = "accounts_v1"

        internal const val LEGACY_SERVER_URL = "server_url"
        internal const val LEGACY_USERNAME = "username"
        internal const val LEGACY_PASSWORD = "password"
        internal const val LEGACY_AUTH_METHOD = "auth_method"
        internal const val LEGACY_CAPABILITIES = "server_capabilities"
        internal const val LEGACY_LAST_FULL_SYNC = "last_full_sync"
        private val LEGACY_KEYS = listOf(
            LEGACY_SERVER_URL, LEGACY_USERNAME, LEGACY_PASSWORD, LEGACY_AUTH_METHOD,
            LEGACY_CAPABILITIES, LEGACY_LAST_FULL_SYNC
        )
    }
}
