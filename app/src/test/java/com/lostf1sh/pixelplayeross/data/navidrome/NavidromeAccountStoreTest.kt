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
        assertThat(store.pendingLegacyDataMigration).isEqualTo(account.id)
        assertThat(map.keys).containsNoneOf("server_url", "username", "password", "auth_method")
        // Per-account state stored under the account key stays.
        assertThat(map).containsKey("favorite_sync_choice|https://music.example|alice")

        // A second start reads the list and migrates nothing again.
        val again = NavidromeAccountStore(mapBackedPrefs(map))
        assertThat(again.accounts.value).containsExactly(account)
    }

    @Test
    fun `without a saved account the list starts empty and only leftovers are cleaned up`() {
        val store = NavidromeAccountStore(mapBackedPrefs(mutableMapOf()))

        assertThat(store.accounts.value).isEmpty()
        assertThat(store.pendingLegacyDataMigration).isEmpty()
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
    fun `legacy uris are rewritten to the migrated account keeping their size`() {
        val account = "0123456789abcdef"

        assertThat(NavidromeLegacyDataMigration.canonicalSongUri("navidrome://s%3A1", account))
            .isEqualTo("navidrome://$account/s%3A1")
        assertThat(NavidromeLegacyDataMigration.canonicalSongUri("navidrome://$account/s1", account))
            .isEqualTo("navidrome://$account/s1")
        assertThat(NavidromeLegacyDataMigration.canonicalCoverUri("navidrome_cover://al-1?size=300", account))
            .isEqualTo("navidrome_cover://$account/al-1?size=300")
        assertThat(NavidromeLegacyDataMigration.canonicalCoverUri("content://x", account)).isEqualTo("content://x")
    }
}
