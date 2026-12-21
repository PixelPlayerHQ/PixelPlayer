package com.lostf1sh.pixelplayeross.data.navidrome.model

/**
 * How credentials are sent to a Subsonic-compatible server.
 *
 * Token auth is the modern default, but some servers cannot support it because they
 * never store a recoverable copy of the password (Nextcloud/ownCloud Music rejects
 * `t`/`s` outright with Subsonic error 41). Those servers accept only the older
 * password parameter, so we fall back to it when the server says token auth is
 * unsupported (error 41/42; also LDAP users on Airsonic).
 *
 * OpenSubsonic servers listing `apiKeyAuthentication` (LMS requires it) also accept
 * [API_KEY], where the credential's password field holds the key and no username is sent.
 */
enum class NavidromeAuthMethod {
    /** Salted MD5 token: `u` + `t=md5(password + salt)&s=salt`. */
    TOKEN,

    /** Hex-encoded password: `u` + `p=enc:<hex>`. */
    PASSWORD,

    /** OpenSubsonic API key: `apiKey=<key>` only; sending `u` as well is error 43. */
    API_KEY;

    companion object {
        /** Reads a persisted value, defaulting to [TOKEN] for unknown or missing input. */
        fun fromStorageKey(value: String?): NavidromeAuthMethod =
            entries.firstOrNull { it.name == value } ?: TOKEN
    }
}
