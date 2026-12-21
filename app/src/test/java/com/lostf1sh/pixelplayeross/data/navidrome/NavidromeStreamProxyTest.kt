package com.lostf1sh.pixelplayeross.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamProfileSelector
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import dagger.Lazy
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

class NavidromeStreamProxyTest {

    private var authMethod = NavidromeAuthMethod.TOKEN
    private var serverHost = "https://server-a.example"

    private val api = mockk<NavidromeApiService> {
        every { activeAuthMethod } answers { authMethod }
        every { supports(any(), any()) } returns false
    }
    private val repository = mockk<NavidromeRepository> {
        every { isLoggedIn } returns true
        every { this@mockk.api } returns this@NavidromeStreamProxyTest.api
        every { getStreamUrl(any(), any()) } answers {
            val id = firstArg<String>()
            "$serverHost/rest/stream.view?id=$id&auth=${authMethod.name}"
        }
    }
    private val accounts = mockk<NavidromeAccounts>().also {
        every { it.get(ACCOUNT) } returns repository
    }
    private val profileSelector = mockk<NavidromeStreamProfileSelector> {
        coEvery { streamProfile(api) } returns NavidromeTranscodeProfile.ORIGINAL
    }

    private val proxy = NavidromeStreamProxy(
        accounts = Lazy { accounts },
        profileSelector = profileSelector,
        okHttpClient = OkHttpClient()
    )

    @Test
    fun `invalidateAccount clears cached stream URLs for the same song id`() = runTest {
        val key = NavidromeStreamKey(ACCOUNT, "42")
        val urlA = proxy.resolveStreamUrlForTest(key)
        assertThat(urlA).contains("server-a.example")
        assertThat(proxy.urlCacheSize()).isEqualTo(1)

        // Credential/server change: invalidateAccount must purge cache so the same song resolves fresh.
        serverHost = "https://server-b.example"
        proxy.invalidateAccount(ACCOUNT)
        assertThat(proxy.urlCacheSize()).isEqualTo(0)

        val urlB = proxy.resolveStreamUrlForTest(key)

        assertThat(urlB).contains("server-b.example")
        assertThat(urlB).isNotEqualTo(urlA)
        assertThat(proxy.urlCacheSize()).isEqualTo(1)
    }

    @Test
    fun `auth method fallback misses stale cached stream URLs`() = runTest {
        val key = NavidromeStreamKey(ACCOUNT, "42")
        val tokenUrl = proxy.resolveStreamUrlForTest(key)
        assertThat(tokenUrl).contains("auth=TOKEN")

        authMethod = NavidromeAuthMethod.PASSWORD
        val passwordUrl = proxy.resolveStreamUrlForTest(key)

        assertThat(passwordUrl).contains("auth=PASSWORD")
        assertThat(passwordUrl).isNotEqualTo(tokenUrl)
    }

    @Test
    fun `urlCache is bounded and evicts oldest entries when over capacity`() = runTest {
        repeat(300) { i ->
            proxy.resolveStreamUrlForTest(NavidromeStreamKey(ACCOUNT, "song-$i"))
        }

        assertThat(proxy.urlCacheSize()).isAtMost(256)
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
