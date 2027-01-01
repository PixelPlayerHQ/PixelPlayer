package com.pixel.player.data.youtube.account

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.YouTubeWebSession
import org.junit.jupiter.api.Test

class YouTubeLoginTest {

    @Test
    fun `every proof cookie is signed with the time and the site`() {
        val login = login("SID=a; SAPISID=sap/1; __Secure-1PAPISID=first/1; __Secure-3PAPISID=third/1")

        val headers = checkNotNull(login.sign(NOW)).headers

        // sha1("1800000000 <cookie> https://music.youtube.com")
        assertThat(headers["Authorization"]).isEqualTo(
            "SAPISIDHASH 1800000000_$SAP_HASH " +
                "SAPISID1PHASH 1800000000_$FIRST_HASH " +
                "SAPISID3PHASH 1800000000_$THIRD_HASH",
        )
        assertThat(headers["Cookie"])
            .isEqualTo("SID=a; SAPISID=sap/1; __Secure-1PAPISID=first/1; __Secure-3PAPISID=third/1")
        assertThat(headers["X-Origin"]).isEqualTo("https://music.youtube.com")
        assertThat(headers["X-Goog-AuthUser"]).isEqualTo("1")
        assertThat(headers).doesNotContainKey("X-Goog-PageId")
    }

    @Test
    fun `the third-party cookie stands in for a missing one`() {
        val headers = checkNotNull(login("__Secure-3PAPISID=third/1").sign(NOW)).headers

        assertThat(headers["Authorization"])
            .isEqualTo("SAPISIDHASH 1800000000_$THIRD_HASH SAPISID3PHASH 1800000000_$THIRD_HASH")
    }

    @Test
    fun `without a proof cookie nothing can be signed`() {
        assertThat(login("SID=a; LOGIN_INFO=b").sign(NOW)).isNull()
    }

    @Test
    fun `a further channel is named in header and body`() {
        val signed = checkNotNull(login("SAPISID=sap/1", pageId = "112233").sign(NOW))

        assertThat(signed.headers["X-Goog-PageId"]).isEqualTo("112233")
        assertThat(signed.onBehalfOfUser).isEqualTo("112233")
    }

    @Test
    fun `the page tells a further channel from the account's own`() {
        assertThat(DataSyncId.parse("112233||445566").pageId).isEqualTo("112233")
        assertThat(DataSyncId.parse("112233||445566").userId).isEqualTo("445566")
        for (own in listOf("445566||", "||445566", "445566")) {
            assertThat(DataSyncId.parse(own).pageId).isNull()
            assertThat(DataSyncId.parse(own).userId).isEqualTo("445566")
        }
        assertThat(DataSyncId.parse(null).userId).isNull()
    }

    @Test
    fun `new cookies replace old ones and expired ones go`() {
        val cookies = YouTubeCookies.parse("SAPISID=sap; SIDCC=old; YSC=x")

        val merged = cookies.merge(
            listOf(
                "SIDCC=new; expires=Fri, 01-Jan-2100 00:00:00 GMT; path=/; domain=.youtube.com; Secure; HttpOnly",
                "YSC=; expires=Mon, 21-Jun-1971 23:59:59 GMT; path=/; domain=.youtube.com",
                "ADDED=1; Domain=.youtube.com; Path=/",
            ),
            NOW,
        )

        assertThat(merged.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=new; ADDED=1")
    }

    @Test
    fun `a late answer leaves the cookies that were replaced since its request`() {
        val sent = YouTubeCookies.parse("SAPISID=sap; SIDCC=old; YSC=x")
        val current = sent.merge(listOf("SIDCC=newer; Path=/", "ADDED=1; Path=/", "YSC=; Max-Age=0; Path=/"), NOW)

        val merged = current.merge(
            listOf("SIDCC=late; Path=/", "ADDED=late; Path=/", "YSC=late; Path=/", "SAPISID=sap2; Path=/"),
            NOW,
            sent,
        )

        assertThat(merged.header(NOW)).isEqualTo("SAPISID=sap2; SIDCC=newer; ADDED=1")
    }

    @Test
    fun `the last of several lines for one cookie counts`() {
        val merged = YouTubeCookies.parse("SAPISID=sap; SIDCC=old")
            .merge(listOf("SIDCC=first; Path=/", "SIDCC=second; Path=/"), NOW)

        assertThat(merged.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=second")
    }

    @Test
    fun `cookies of other sites and for other paths are refused`() {
        val cookies = YouTubeCookies.parse("SAPISID=sap")

        val merged = cookies.merge(
            listOf(
                "SAPISID=evil; Domain=.example.com; Path=/",
                "SAPISID=other; Domain=.google.com; Path=/",
                "SAPISID=narrow; Domain=.youtube.com; Path=/watch",
                "SAPISID=lookalike; Domain=notyoutube.com; Path=/",
                "SAPISID=sibling; Domain=www.youtube.com; Path=/",
                "SAPISID=suffix; Domain=com; Path=/",
                "SAPISID=both; Domain=.youtube.com; Domain=.example.com; Path=/",
            ),
            NOW,
        )

        assertThat(merged).isSameInstanceAs(cookies)
    }

    @Test
    fun `cookies of the site are taken however it is written`() {
        for (domain in listOf("", "; Domain=", "; domain=youtube.com", "; DOMAIN=.YouTube.com", "; Domain = music.youtube.com")) {
            val merged = YouTubeCookies.parse("SAPISID=sap").merge(listOf("SIDCC=new$domain; Path=/"), NOW)

            assertThat(merged.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=new")
        }
    }

    @Test
    fun `a broken line is skipped and the next one still counts`() {
        val merged = YouTubeCookies.parse("SAPISID=sap").merge(
            listOf("", ";", "=", "no-value", "=x; Path=/", "; Domain=.youtube.com", "\u0000=\u0000", "SIDCC=new; Path=/; Max-Age=soon; Expires=never"),
            NOW,
        )

        assertThat(merged.header(NOW)).isEqualTo("SAPISID=sap; SIDCC=new")
    }

    @Test
    fun `an answer that only repeats the cookies changes nothing`() {
        val line = "SIDCC=new; expires=Fri, 01-Jan-2100 00:00:00 GMT; path=/; domain=.youtube.com"
        val cookies = YouTubeCookies.parse("SAPISID=sap").merge(listOf(line), NOW)

        assertThat(cookies.merge(listOf(line.replace("00:00:00", "00:00:05")), NOW)).isSameInstanceAs(cookies)
    }

    @Test
    fun `a cookie is not sent after its time`() {
        val cookies = YouTubeCookies(listOf(YouTubeCookie("SAPISID", "sap"), YouTubeCookie("SHORT", "1", NOW + 1_000)))

        assertThat(cookies.header(NOW)).isEqualTo("SAPISID=sap; SHORT=1")
        assertThat(cookies.header(NOW + 1_000)).isEqualTo("SAPISID=sap")
    }

    @Test
    fun `nothing that holds a cookie shows it as text`() {
        val login = login("SAPISID=secret")
        val account = StoredYouTubeAccount("id", "Ada", null, null, login)

        val texts = listOf(login, login.cookies, checkNotNull(login.sign(NOW)), account, YouTubeCookie("a", "secret"), session("SAPISID=secret"))

        texts.forEach { assertThat(it.toString()).doesNotContain("secret") }
    }

    private fun session(cookies: String) = YouTubeWebSession(cookies, "visitor", "445566||", "1")

    private fun login(cookies: String, pageId: String? = null) = YouTubeLogin.of(session(cookies), pageId)

    private companion object {
        const val NOW = 1_800_000_000_123L
        const val SAP_HASH = "cb54ca6e19da162c64897253883d653b8806ae12"
        const val FIRST_HASH = "be1108381e2fd23b51bf547b55d8ae9d7b09902d"
        const val THIRD_HASH = "5d8e0bf47623fa0d7306cacafb7583937aafb8cb"
    }
}
