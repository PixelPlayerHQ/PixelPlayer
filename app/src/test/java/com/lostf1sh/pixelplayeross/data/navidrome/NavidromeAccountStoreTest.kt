package com.lostf1sh.pixelplayeross.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.favorites.mapBackedPrefs
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import org.junit.jupiter.api.Test

class NavidromeAccountStoreTest {

    private fun record(url: String, user: String) = NavidromeAccountRecord(
        credentials = NavidromeCredentials(url, user, "secret"),
        authMethod = NavidromeAuthMethod.TOKEN,
        capabilities = null
    )

    @Test
    fun `the single saved account moves into the list and keeps its ids`() {
        val map = mutableMapOf<String, Any?>(
            "server_url" to "https://music.example",
            "username" to "alice",
            "password" to "sesame",
            "auth_method" to "PASSWORD",
            "favorite_sync_choice|https://music.example|alice" to "MERGE"
        )

        val store = NavidromeAccountStore(mapBackedPrefs(map), clock = { 5L })

        val account = store.accounts.value.single()
        assertThat(account.credentials).isEqualTo(NavidromeCredentials("https://music.example", "alice", "sesame"))
        assertThat(account.authMethod).isEqualTo(NavidromeAuthMethod.PASSWORD)
        assertThat(account.legacyIds).isTrue()
        assertThat(store.legacyAccountId).isEqualTo(account.id)
        assertThat(map.keys).containsNoneOf("server_url", "username", "password", "auth_method")
        // Per-account state stored under the account key stays.
        assertThat(map).containsKey("favorite_sync_choice|https://music.example|alice")

        // A second start reads the list and migrates nothing again.
        val again = NavidromeAccountStore(mapBackedPrefs(map))
        assertThat(again.accounts.value).containsExactly(account)
    }

    @Test
    fun `without a saved account the list starts empty`() {
        val store = NavidromeAccountStore(mapBackedPrefs(mutableMapOf()))

        assertThat(store.accounts.value).isEmpty()
        assertThat(store.legacyAccountId).isNull()
    }

    @Test
    fun `accounts are added, updated and removed with only their own state`() {
        val map = mutableMapOf<String, Any?>()
        val store = NavidromeAccountStore(mapBackedPrefs(map))
        val a = store.upsert(record("https://a.example", "alice"))
        val b = store.upsert(record("https://b.example", "bob"))
        map["favorite_sync|${a.key.value}|baseline"] = "x"
        map["favorite_sync|${b.key.value}|baseline"] = "y"

        store.update(a.id) { it.copy(customName = "Home", enabled = false) }
        store.upsert(record("https://a.example", "alice").copy(credentials = NavidromeCredentials("https://a.example", "alice", "new")))
        store.remove(b.id, b.key)

        val saved = NavidromeAccountStore(mapBackedPrefs(map)).accounts.value
        assertThat(saved.map { it.id }).containsExactly(a.id)
        assertThat(saved.single().credentials.password).isEqualTo("new")
        assertThat(map).containsKey("favorite_sync|${a.key.value}|baseline")
        assertThat(map).doesNotContainKey("favorite_sync|${b.key.value}|baseline")
    }

    @Test
    fun `legacy uris resolve to the sole enabled account when no legacyIds account exists`() {
        val store = NavidromeAccountStore(mapBackedPrefs(mutableMapOf()))
        val a = store.upsert(record("https://a.example", "alice"))
        assertThat(store.legacyAccountId).isEqualTo(a.id)

        // Once two accounts are enabled, legacy URIs are ambiguous and do not guess.
        store.upsert(record("https://b.example", "bob"))
        assertThat(store.legacyAccountId).isNull()
    }
}
