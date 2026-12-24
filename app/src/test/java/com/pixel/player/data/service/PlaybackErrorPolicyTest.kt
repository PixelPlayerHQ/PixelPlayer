package com.pixel.player.data.service

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Timeline
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.MediaSource.MediaPeriodId
import androidx.media3.exoplayer.source.ShuffleOrder
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.QueueTimeline
import io.mockk.every
import io.mockk.mockk
import java.io.FileNotFoundException
import java.io.IOException
import org.junit.jupiter.api.Test

class PlaybackErrorPolicyTest {
    private val spec = DataSpec(mockk<Uri>(relaxed = true))

    private fun http(code: Int) =
        IOException(HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0)))

    private fun connectionLost() = IOException(
        HttpDataSource.HttpDataSourceException(
            IOException("reset"),
            spec,
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
            HttpDataSource.HttpDataSourceException.TYPE_READ
        )
    )

    private fun step(error: Throwable, isCloudSong: Boolean = true, hasNext: Boolean = true, errors: Int = 0) =
        playbackErrorStep(error, isCloudSong, hasNext, errors)

    @Test
    fun `a lost server keeps the song, also when the proxy reports it as 502`() {
        assertThat(step(connectionLost())).isEqualTo(PlaybackErrorStep.STAY)
        assertThat(step(http(502))).isEqualTo(PlaybackErrorStep.STAY)
        assertThat(step(http(502), hasNext = false, errors = 5)).isEqualTo(PlaybackErrorStep.STAY)
    }

    @Test
    fun `a song the server refuses or no longer has is skipped`() {
        listOf(401, 403, 404, 415).forEach { code ->
            assertThat(step(http(code))).isEqualTo(PlaybackErrorStep.SKIP)
        }
    }

    @Test
    fun `playback stops without a next song and after too many errors`() {
        assertThat(step(FileNotFoundException(), isCloudSong = false)).isEqualTo(PlaybackErrorStep.SKIP)
        assertThat(step(FileNotFoundException(), isCloudSong = false, hasNext = false)).isEqualTo(PlaybackErrorStep.STOP)
        assertThat(step(http(404), errors = MAX_CONSECUTIVE_PLAYBACK_ERRORS)).isEqualTo(PlaybackErrorStep.STOP)
    }

    @Test
    fun `a cloud song whose download was deleted is loaded again`() {
        assertThat(step(IOException(FileNotFoundException()), hasNext = false)).isEqualTo(PlaybackErrorStep.RELOAD)
    }

    @Test
    fun `an error of a queue that was replaced is not one of the new queue`() {
        val newQueue = mockk<Timeline> {
            every { getIndexOfPeriod(any()) } returns C.INDEX_UNSET
            every { getIndexOfPeriod("new song") } returns 0
        }

        assertThat(newQueue.noLongerHas(MediaPeriodId("old song"))).isTrue()
        assertThat(newQueue.noLongerHas(MediaPeriodId("new song"))).isFalse()
        // An error without a song, such as one of the output, is the current one's.
        assertThat(newQueue.noLongerHas(null)).isFalse()
    }

    @Test
    fun `only the songs ahead can follow, up to the first local one`() {
        val queue = queueOf(
            "content://media/1", "navidrome://current", "navidrome://a", "https://radio.example.com/live",
            "jellyfin://b", "content://media/2", "navidrome://c"
        )

        assertThat(offlineCandidatesAfter(1, queue, shuffled = false)).containsExactly(
            OfflineCandidate(2, "navidrome://a", isCloudSong = true),
            OfflineCandidate(4, "jellyfin://b", isCloudSong = true),
            OfflineCandidate(5, "content://media/2", isCloudSong = false)
        ).inOrder()
        assertThat(offlineCandidatesAfter(6, queue, shuffled = false)).isEmpty()
    }

    private fun queueOf(vararg uris: String): QueueTimeline {
        val items = uris.map { address ->
            val uri = mockk<Uri> { every { this@mockk.toString() } returns address }
            MediaItem.Builder().setUri(uri).build()
        }
        return QueueTimeline(items, ShuffleOrder.DefaultShuffleOrder(items.size, 0L))
    }
}
