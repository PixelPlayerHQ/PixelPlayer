package com.pixel.player.data.service.player

import androidx.media3.exoplayer.LoadingInfo
import androidx.media3.exoplayer.source.MediaPeriod
import com.google.common.truth.Truth.assertThat
import io.mockk.mockk
import io.mockk.verify
import org.junit.jupiter.api.Test

class HeldBackMediaPeriodTest {

    private val stream = mockk<MediaPeriod>(relaxed = true)
    private val callback = mockk<MediaPeriod.Callback>(relaxed = true)
    private val loadingInfo = LoadingInfo.Builder().setPlaybackPositionUs(0L).build()

    @Test
    fun `a song the other player fades in is opened only once it may load`() {
        val period = HeldBackMediaPeriod(stream) { true }

        period.prepare(callback, 5L)
        verify(exactly = 0) { stream.prepare(any(), any()) }
        // Without this the player could wait for a song it believes to be loading.
        verify(exactly = 1) { callback.onContinueLoadingRequested(period) }

        assertThat(period.continueLoading(loadingInfo)).isTrue()
        period.continueLoading(loadingInfo)
        verify(exactly = 1) { stream.prepare(callback, 5L) }
        verify(exactly = 1) { stream.continueLoading(loadingInfo) }
    }

    @Test
    fun `any other song is opened at once`() {
        HeldBackMediaPeriod(stream) { false }.prepare(callback, 5L)

        verify(exactly = 1) { stream.prepare(callback, 5L) }
    }
}
