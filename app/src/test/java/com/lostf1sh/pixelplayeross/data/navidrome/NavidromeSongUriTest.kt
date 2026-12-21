package com.lostf1sh.pixelplayeross.data.navidrome

import com.lostf1sh.pixelplayeross.data.stream.CloudStreamSecurity
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class NavidromeSongUriTest {

    private val account = NavidromeAccountKey.of("https://music.example", "alice").accountId

    @Test
    fun `song uris carry the account and round trip`() {
        val uri = NavidromeSongUri.build(account, "song-1_A")

        assertEquals("navidrome://$account/song-1_A", uri)
        assertEquals(NavidromeSongRef(account, "song-1_A"), NavidromeSongUri.parse(uri))
        assertTrue(uri.startsWith(NavidromeSongUri.accountPrefix(account)))
    }

    @Test
    fun `legacy uris without an account belong to the migrated account`() {
        val ref = NavidromeSongUri.parse("navidrome://song-1_A")

        assertEquals(NavidromeSongRef(null, "song-1_A"), ref)
        assertEquals("legacy", ref?.resolveAccountId(legacyAccountId = "legacy"))
        assertNull(ref?.resolveAccountId(legacyAccountId = null))
    }

    @Test
    fun `aurral style ids round trip and are playable`() {
        listOf("song:abc%20def", "song:a/b?c#d", "a+b c", "song:Björk & Co.")
            .forEach { id ->
                val uri = NavidromeSongUri.build(account, id)
                assertTrue(uri.removePrefix("navidrome://$account/").matches(Regex("[A-Za-z0-9%._*-]+")), uri)
                assertEquals(NavidromeSongRef(account, id), NavidromeSongUri.parse(uri))
                assertTrue(CloudStreamSecurity.validateNavidromeSongId(id), id)
            }
        assertEquals("navidrome://$account/song%3Aabc%2520def", NavidromeSongUri.build(account, "song:abc%20def"))
    }

    @Test
    fun `legacy uris stored with raw ids before encoding keep their id`() {
        listOf("song:a%20b", "song:a?b#c", "a+b c", "100%", "song:abc", "folder/track")
            .forEach { id -> assertEquals(NavidromeSongRef(null, id), NavidromeSongUri.parse("navidrome://$id")) }
    }

    @Test
    fun `non navidrome or empty uris are rejected`() {
        assertNull(NavidromeSongUri.parseId("jellyfin://abc"))
        assertNull(NavidromeSongUri.parseId("navidrome://"))
        assertNull(NavidromeSongUri.parseId("navidrome://$account/"))
        assertNull(NavidromeSongUri.parseId(null))
    }

    @Test
    fun `cover uris carry the account, keep a size and read legacy covers`() {
        val uri = NavidromeCoverUri.build(account, "al-1")

        assertEquals("navidrome_cover://$account/al-1", uri)
        assertEquals(NavidromeCoverRef(account, "al-1"), NavidromeCoverUri.parse("$uri?size=300"))
        assertEquals(NavidromeCoverRef(null, "mf-2"), NavidromeCoverUri.parse("navidrome_cover://mf-2?size=0"))
        assertNull(NavidromeCoverUri.parse("jellyfin_cover://x"))
    }

    @Test
    fun `account ids are stable, short and differ per server and user`() {
        val again = NavidromeAccountKey.of("music.example/", " alice ").accountId
        val otherUser = NavidromeAccountKey.of("https://music.example", "bob").accountId
        val otherServer = NavidromeAccountKey.of("https://music2.example", "alice").accountId

        assertEquals(account, again)
        assertTrue(NavidromeAccountKey.isAccountId(account))
        assertTrue(setOf(account, otherUser, otherServer).size == 3)
    }
}
