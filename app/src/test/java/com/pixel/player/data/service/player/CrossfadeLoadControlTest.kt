package com.pixel.player.data.service.player

import androidx.media3.common.C
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.analytics.PlayerId
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CrossfadeLoadControlTest {

    private var crossfadeArmed = false
    private val playerId = PlayerId("test")
    private val loadControl = CrossfadeLoadControl(minBufferMs = 30_000, maxBufferMs = 60_000) { crossfadeArmed }
        .apply { onPrepared(playerId) }

    @Test
    fun `the next song is not buffered until the crossfade into it is called off`() {
        crossfadeArmed = true
        assertThat(loads(item = 0, positionMs = 20_000)).isTrue()
        assertThat(loads(item = 1, positionMs = -20_000)).isFalse()

        crossfadeArmed = false
        assertThat(loads(item = 1, positionMs = -20_000)).isTrue()
    }

    /** Whether [item] goes on loading, with playback [positionMs] into it, or that far before it. */
    private fun loads(item: Int, positionMs: Long): Boolean = loadControl.shouldContinueLoading(
        LoadControl.Parameters(
            playerId,
            QueueTimeline(songs(2), ShuffleOrder.DefaultShuffleOrder(2, 0L)),
            MediaPeriodId(item),
            /* playbackPositionUs = */ positionMs * 1_000,
            /* bufferedDurationUs = */ 5_000_000,
            /* playbackSpeed = */ 1f,
            /* playWhenReady = */ true,
            /* rebuffering = */ false,
            /* targetLiveOffsetUs = */ C.TIME_UNSET,
            /* lastRebufferRealtimeMs = */ C.TIME_UNSET,
        )
    )
}
