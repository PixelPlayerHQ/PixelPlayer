package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities

/**
 * Identifies one account on one Subsonic-compatible server. Per-account state (credentials,
 * sync markers, pending changes) belongs behind this key so a second account can be added
 * without migrating global keys.
 *
 * Derived from the normalized server URL and the username. API-key accounts whose server
 * doesn't report the key's owner (`tokenInfo`) have a blank username.
 */
@JvmInline
value class NavidromeAccountKey(val value: String) {
    companion object {
        fun of(serverUrl: String, username: String): NavidromeAccountKey {
            val url = NavidromeCredentials(serverUrl, username, "").normalizedServerUrl
            return NavidromeAccountKey("$url|${username.trim()}")
        }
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
    val serverUrl: String,
    val username: String,
    val authMethod: NavidromeAuthMethod,
    val capabilities: ServerCapabilities?
) {
    val key: NavidromeAccountKey
        get() = NavidromeAccountKey.of(serverUrl, username)

    /** The username, or the server host for API-key accounts without one. */
    val displayName: String
        get() = username.ifBlank {
            NavidromeCredentials(serverUrl, "", "").normalizedHttpUrlOrNull?.host ?: serverUrl
        }
}

/** Saved credentials of one account, restored on startup with the auth method they were saved with. */
data class NavidromeStoredAccount(
    val credentials: NavidromeCredentials,
    val authMethod: NavidromeAuthMethod,
    val capabilities: ServerCapabilities?
) {
    fun toSummary(activeAuthMethod: NavidromeAuthMethod = authMethod, currentCapabilities: ServerCapabilities? = capabilities) =
        NavidromeAccountSummary(
            serverUrl = credentials.normalizedServerUrl,
            username = credentials.username,
            authMethod = activeAuthMethod,
            capabilities = currentCapabilities
        )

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
