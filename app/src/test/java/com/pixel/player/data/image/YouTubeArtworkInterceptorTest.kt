package com.pixel.player.data.image

import coil.intercept.Interceptor
import coil.request.CachePolicy
import coil.request.ImageRequest
import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class YouTubeArtworkInterceptorTest {

    private val cover = "https://lh3.googleusercontent.com/abc=w544-h544-l90-rj"
    private val isEnabled = MutableStateFlow(false)

    private val offlineRequest = mockk<ImageRequest>()
    private fun requestFor(address: Any) = mockk<ImageRequest>(relaxed = true) {
        every { data } returns address
        every { newBuilder(any()) } returns mockk {
            every { networkCachePolicy(CachePolicy.DISABLED) } returns this
            every { build() } returns offlineRequest
        }
    }

    private suspend fun YouTubeArtworkInterceptor.isAskedFromNetwork(address: Any): Boolean {
        val original = requestFor(address)
        var proceeded: ImageRequest? = null
        intercept(
            mockk<Interceptor.Chain> {
                every { request } returns original
                coEvery { proceed(any()) } answers {
                    proceeded = firstArg()
                    mockk()
                }
            }
        )
        return proceeded === original
    }

    @Test
    fun `covers of YouTube Music only come from the cache while it is off`() = runTest(UnconfinedTestDispatcher()) {
        var reads = 0
        val preferences = mockk<YouTubeMusicPreferences> { every { enabled } answers { reads++; isEnabled } }
        val interceptor = YouTubeArtworkInterceptor({ preferences }, backgroundScope)

        assertThat(interceptor.isAskedFromNetwork("https://example.com/cover.jpg")).isTrue()
        assertThat(interceptor.isAskedFromNetwork(ByteArray(3))).isTrue()
        // Nothing is read for the covers of everyone else.
        assertThat(reads).isEqualTo(0)

        assertThat(interceptor.isAskedFromNetwork(cover)).isFalse()
        isEnabled.value = true
        assertThat(interceptor.isAskedFromNetwork(cover)).isTrue()
        isEnabled.value = false
        assertThat(interceptor.isAskedFromNetwork(cover)).isFalse()
        assertThat(reads).isEqualTo(1)
    }

    @Test
    fun `pictures of other sources on the same servers aren't taken for covers`() {
        listOf(
            cover to true,
            "https://yt3.ggpht.com/abc=s544-c-k" to true,
            "https://yt3.googleusercontent.com/abc=w544-h544" to true,
            "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg?sqp=-oaymwEW" to true,
            "https://play-lh.googleusercontent.com/radio=w240-h480-rw" to false,
            "https://lh3.googleusercontent.com/radio=s5440" to false,
            "https://notytimg.com/a.jpg" to false,
            "https://example.com/i.ytimg.com/a=w544-h544" to false,
            "content://media/external/audio/albumart/1" to false,
            "jellyfin_cover://ytimg.com/1" to false,
        ).forEach { (address, isCover) ->
            assertWithMessage(address).that(YouTubeArtworkInterceptor.isYouTubeArtwork(address)).isEqualTo(isCover)
        }
    }
}
