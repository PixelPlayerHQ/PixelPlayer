@file:Suppress("DEPRECATION")

package com.lostf1sh.pixelplayeross.data.navidrome

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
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
    private val onHasAccounts: (Boolean) -> Unit = {}
) {
    @Inject
    constructor(@ApplicationContext context: Context, presence: NavidromeAccountPresence) :
        this(createCredentialPrefs(context), onHasAccounts = presence::update)

    private val lock = Any()
    private val _accounts = MutableStateFlow(migrateAndLoad())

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

        private fun createEncryptedPrefs(context: Context): SharedPreferences {
            val masterKey = MasterKey.Builder(context)
                .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                .build()
            return EncryptedSharedPreferences.create(
                context,
                PREFS_NAME,
                masterKey,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
            )
        }

        fun createCredentialPrefs(context: Context): SharedPreferences = try {
            createEncryptedPrefs(context)
        } catch (e: Exception) {
            Timber.e(e, "NavidromeAccounts: EncryptedSharedPreferences unreadable, deleting and recreating")
            context.deleteSharedPreferences(PREFS_NAME)
            try {
                createEncryptedPrefs(context)
            } catch (e2: Exception) {
                Timber.e(e2, "NavidromeAccounts: Encrypted prefs unavailable, falling back to plain")
                context.getSharedPreferences("${PREFS_NAME}_plain", Context.MODE_PRIVATE)
            }
        }
    }
}
