package com.lostf1sh.pixelplayeross.data.navidrome.playback

import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.navidrome.model.NavidromeCredentials
import com.lostf1sh.pixelplayeross.data.network.navidrome.FakeSubsonicServer
import com.lostf1sh.pixelplayeross.data.network.navidrome.NavidromeApiService
import com.lostf1sh.pixelplayeross.data.network.navidrome.OpenSubsonicExtension
import com.lostf1sh.pixelplayeross.data.network.navidrome.ServerCapabilities
import com.lostf1sh.pixelplayeross.data.preferences.NavidromeStreamingPreferencesRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.Test

class NavidromeTranscodingTest {

    private val opus128 = NavidromeTranscodeProfile(NavidromeStreamFormat.OPUS, 128)
    private val settings = NavidromeTranscodeSettings(
        unmetered = NavidromeTranscodeProfile.ORIGINAL,
        metered = opus128,
        download = NavidromeTranscodeProfile(NavidromeStreamFormat.MP3, 320)
    )

    private fun capabilities(type: String?, openSubsonic: Boolean = true, vararg extensions: String) =
        ServerCapabilities(openSubsonic = openSubsonic, type = type, extensions = extensions.associateWith { listOf(1) })

    @Test
    fun `metered networks get the metered profile and unmetered ones the other`() = runTest {
        val preferences = mockk<NavidromeStreamingPreferencesRepository> { every { settingsFlow } returns flowOf(settings) }
        val api = mockk<NavidromeApiService> { every { cachedCapabilities } returns capabilities("navidrome") }
        var metered = true
        val network = mockk<ActiveNetworkMeteredState> { every { isMetered() } answers { metered } }
        val selector = NavidromeStreamProfileSelector(preferences, network)

        assertThat(selector.streamProfile(api)).isEqualTo(opus128)
        metered = false
        assertThat(selector.streamProfile(api)).isEqualTo(NavidromeTranscodeProfile.ORIGINAL)
        assertThat(selector.downloadProfile(api)).isEqualTo(settings.download)
    }

    @Test
    fun `a format the server can't produce falls back to one it can`() {
        val aac = NavidromeTranscodeProfile(NavidromeStreamFormat.AAC, 192)

        assertThat(aac.resolveFor(capabilities("navidrome"))).isEqualTo(aac)
        assertThat(aac.resolveFor(capabilities("gonic"))).isEqualTo(aac.copy(format = NavidromeStreamFormat.OPUS))
        assertThat(opus128.resolveFor(capabilities(null, openSubsonic = false)))
            .isEqualTo(opus128.copy(format = NavidromeStreamFormat.MP3))
        assertThat(opus128.resolveFor(capabilities("nextcloud music"))).isEqualTo(NavidromeTranscodeProfile.ORIGINAL)
        assertThat(opus128.resolveFor(null)).isEqualTo(opus128)
    }

    @Test
    fun `stream urls carry the profile's transcoding parameters`() {
        val api = NavidromeApiService(FakeSubsonicServer().client).apply {
            setCredentials(
                NavidromeCredentials("https://music.example", "alice", "sesame"),
                capabilities = capabilities("navidrome", true, OpenSubsonicExtension.TRANSCODE_OFFSET)
            )
        }
        fun url(params: SubsonicStreamParams) = api.getStreamUrl(
            "s1", params.maxBitRate, params.format, params.estimateContentLength, params.timeOffsetSeconds
        ).toHttpUrl()

        val original = url(NavidromeTranscodeProfile.ORIGINAL.streamParams())
        assertThat(original.queryParameterNames).containsNoneOf("maxBitRate", "format", "estimateContentLength", "timeOffset")

        val transcoded = url(opus128.streamParams())
        assertThat(transcoded.queryParameter("maxBitRate")).isEqualTo("128")
        assertThat(transcoded.queryParameter("format")).isEqualTo("opus")
        assertThat(transcoded.queryParameter("estimateContentLength")).isEqualTo("true")
        assertThat(transcoded.queryParameter("timeOffset")).isNull()

        assertThat(url(opus128.streamParams(timeOffsetSeconds = 42)).queryParameter("timeOffset")).isEqualTo("42")

        val download = url(opus128.downloadParams())
        assertThat(download.queryParameter("format")).isEqualTo("opus")
        assertThat(download.queryParameter("estimateContentLength")).isNull()
    }

    @Test
    fun `cache keys tell every profile apart`() {
        val keys = listOf(
            NavidromeTranscodeProfile.ORIGINAL,
            NavidromeTranscodeProfile.ORIGINAL.copy(bitRateKbps = 320),
            opus128,
            opus128.copy(bitRateKbps = 96),
            opus128.copy(format = NavidromeStreamFormat.MP3)
        ).map { it.cacheKey }

        // Original ignores the bitrate, so its two entries share one key.
        assertThat(keys.toSet()).hasSize(4)
        assertThat(keys[0]).isEqualTo(keys[1])
    }

    @Test
    fun `stored values outside the offered choices read as defaults`() {
        assertThat(NavidromeTranscodeProfile.of("flac", 1000)).isEqualTo(NavidromeTranscodeProfile.ORIGINAL)
        assertThat(NavidromeTranscodeProfile.of("opus", 96)).isEqualTo(opus128.copy(bitRateKbps = 96))
    }
}
