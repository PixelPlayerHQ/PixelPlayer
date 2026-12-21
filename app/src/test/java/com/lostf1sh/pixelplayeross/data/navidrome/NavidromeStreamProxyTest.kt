package com.lostf1sh.pixelplayeross.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.database.NavidromeDao
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeAuthMethod
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeStreamProfileSelector
import com.lostf1sh.pixelplayeross.data.navidrome.playback.NavidromeTranscodeProfile
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.Test

class NavidromeStreamProxyTest {

    private var epoch = 1L
    private var authMethod = NavidromeAuthMethod.TOKEN
    private var serverHost = "https://server-a.example"

    private val repository = mockk<NavidromeRepository> {
        every { credentialEpoch } answers { epoch }
        every { getStreamUrl(any(), any()) } answers {
            val id = firstArg<String>()
            "$serverHost/rest/stream.view?id=$id&auth=${authMethod.name}&epoch=$epoch"
        }
    }
    private val api = mockk<NavidromeApiService> {
        every { activeAuthMethod } answers { authMethod }
        every { supports(any(), any()) } returns false
    }
    private val dao = mockk<NavidromeDao>(relaxed = true)
    private val profileSelector = mockk<NavidromeStreamProfileSelector> {
        coEvery { streamProfile() } returns NavidromeTranscodeProfile.ORIGINAL
    }

    private val proxy = NavidromeStreamProxy(
        repository = repository,
        api = api,
        navidromeDao = dao,
        profileSelector = profileSelector,
        okHttpClient = OkHttpClient()
    )

    @Test
    fun `credential epoch change clears cached stream URLs for the same song id`() = runTest {
        val urlA = proxy.resolveStreamUrlForTest("42")
        assertThat(urlA).contains("server-a.example")
        assertThat(proxy.urlCacheSize()).isEqualTo(1)

        // Switch account/server: same song id must resolve against the new server and purge cache.
        serverHost = "https://server-b.example"
        epoch = 2L
        val urlB = proxy.resolveStreamUrlForTest("42")

        assertThat(urlB).contains("server-b.example")
        assertThat(urlB).isNotEqualTo(urlA)
        assertThat(proxy.urlCacheSize()).isEqualTo(1)
    }

    @Test
    fun `auth method fallback misses stale cached stream URLs`() = runTest {
        val tokenUrl = proxy.resolveStreamUrlForTest("42")
        assertThat(tokenUrl).contains("auth=TOKEN")

        authMethod = NavidromeAuthMethod.PASSWORD
        val passwordUrl = proxy.resolveStreamUrlForTest("42")

        assertThat(passwordUrl).contains("auth=PASSWORD")
        assertThat(passwordUrl).isNotEqualTo(tokenUrl)
    }

    @Test
    fun `urlCache is bounded and evicts oldest entries when over capacity`() = runTest {
        repeat(300) { i ->
            proxy.resolveStreamUrlForTest("song-$i")
        }

        assertThat(proxy.urlCacheSize()).isAtMost(256)
    }
}
