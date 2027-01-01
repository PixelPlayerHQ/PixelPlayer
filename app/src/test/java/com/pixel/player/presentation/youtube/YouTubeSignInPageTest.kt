package com.pixel.player.presentation.youtube

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.youtube.account.YouTubeLogin
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class YouTubeSignInPageTest {

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://accounts.google.com/v3/signin/identifier?continue=https%3A%2F%2Fmusic.youtube.com",
            "https://accounts.youtube.com/accounts/SetSID?ssdc=1",
            "https://consent.youtube.com/m?continue=https%3A%2F%2Fmusic.youtube.com%2F",
            "https://music.youtube.com/",
            "https://login.university.example/sso?SAMLRequest=a|b",
            "https://play.google.com/about/terms",
        ]
    )
    fun `pages over https open`(address: String) {
        assertThat(signInNavigationOf(address)).isEqualTo(SignInNavigation.OPEN)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "intent://music.youtube.com/#Intent;scheme=https;package=com.google.android.apps.youtube.music;end",
            "market://details?id=com.google.android.apps.youtube.music",
            "https://play.google.com/store/apps/details?id=com.google.android.apps.youtube.music",
        ]
    )
    fun `the way to the YouTube Music app leads to its desktop page instead`(address: String) {
        assertThat(signInNavigationOf(address)).isEqualTo(SignInNavigation.OPEN_AS_DESKTOP)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://accounts.google.com/",
            "https://www.youtube.com/",
            "https://m.youtube.com/watch?v=abc",
            "https://studio.youtube.com/",
            "https://youtube.com/",
            "https://accounts.google.com:8443/",
            "https://accounts.google.com@evil.example/",
            "intent://scan/#Intent;scheme=zxing;package=com.example.other;end",
            "market://details?id=com.example.other",
            "https://play.google.com/store/apps/details?id=com.example.other",
            "file:///data/data/com.pixel.player/shared_prefs/a.xml",
            "content://media/external",
            "javascript:alert(1)",
            "tel:123",
            "",
        ]
    )
    fun `everything else stays closed`(address: String) {
        assertThat(signInNavigationOf(address)).isEqualTo(SignInNavigation.IGNORE)
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "http://music.youtube.com/",
            "https://music.youtube.com:8443/",
            "https://music.youtube.com.evil.example/",
            "https://music.youtube.com@evil.example/",
            "https://accounts.google.com/?continue=https://music.youtube.com/",
            "https://www.youtube.com/",
        ]
    )
    fun `a page that only looks like YouTube Music is not read`(address: String) {
        assertThat(isYouTubeMusicPage(address)).isFalse()
    }

    @Test
    fun `any page of YouTube Music is read`() {
        assertThat(isYouTubeMusicPage("https://music.youtube.com/?cbrd=1")).isTrue()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://music.youtube.com/youtubei/v1/like/like",
            "https://music.youtube.com/s/desktop/abc/jsbin/app.js",
            "https://www.youtube.com/api/stats/playback",
        ]
    )
    fun `nothing that the page of YouTube Music asks for is sent`(address: String) {
        assertThat(maySendFromSignIn(address, isPage = false)).isFalse()
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "https://accounts.google.com/_/signin/batchexecute",
            "https://accounts.youtube.com/accounts/CheckConnection",
            "https://www.gstatic.com/_/mss/boq-identity/a.js",
            "https://notyoutube.com/a.js",
            "data:image/gif;base64,AAAA",
        ]
    )
    fun `what the sign-in pages ask for is sent`(address: String) {
        assertThat(maySendFromSignIn(address, isPage = false)).isTrue()
    }

    @Test
    fun `any cookie that proves an account counts as signed in`() {
        assertThat(YouTubeLogin.canSign("YSC=a; SAPISID=b; PREF=c")).isTrue()
        assertThat(YouTubeLogin.canSign("YSC=a; __Secure-3PAPISID=b")).isTrue()
        assertThat(YouTubeLogin.canSign("YSC=a; PREF=c")).isFalse()
        assertThat(YouTubeLogin.canSign("")).isFalse()
    }

    @Test
    fun `the session is read from the page's answer`() {
        val session = youTubeSessionOf("SAPISID=b", """["visitor","page||user","1"]""")

        assertThat(session?.cookies).isEqualTo("SAPISID=b")
        assertThat(session?.visitorData).isEqualTo("visitor")
        assertThat(session?.dataSyncId).isEqualTo("page||user")
        assertThat(session?.sessionIndex).isEqualTo("1")
    }

    @Test
    fun `a page that is not ready has no session`() {
        assertThat(youTubeSessionOf("SAPISID=b", "null")).isNull()
        assertThat(youTubeSessionOf("SAPISID=b", """[null,"user||","0"]""")).isNull()
    }

    @Test
    fun `what the page does not say is left out`() {
        val session = youTubeSessionOf("SAPISID=b", """["visitor",null,null]""")

        assertThat(session?.dataSyncId).isNull()
        assertThat(session?.sessionIndex).isNull()
    }

    @Test
    fun `the desktop browser has the same version and no trace of the phone`() {
        val phone = "Mozilla/5.0 (Linux; Android 16; Pixel 10 Build/BP2A.250605.031; wv) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Version/4.0 Chrome/140.0.7339.51 Mobile Safari/537.36"

        assertThat(desktopUserAgent(phone)).isEqualTo(
            "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/140.0.7339.51 Safari/537.36"
        )
    }
}
