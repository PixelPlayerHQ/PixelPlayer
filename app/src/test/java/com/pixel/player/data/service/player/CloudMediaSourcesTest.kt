package com.pixel.player.data.service.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.source.LoadEventInfo
import androidx.media3.exoplayer.source.MediaLoadData
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy.LoadErrorInfo
import androidx.media3.extractor.ConstantBitrateSeekMap
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.SeekMap
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import java.io.IOException
import org.junit.jupiter.api.Test

class CloudMediaSourcesTest {
    private var now = 0L
    private val policy = CloudLoadErrorPolicy { now }

    private fun uri(address: String) = mockk<Uri> { every { this@mockk.toString() } returns address }
    private val song = uri("navidrome://song")
    private val spec = DataSpec(song)

    private val offline = HttpDataSource.HttpDataSourceException(
        IOException("unreachable"),
        spec,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        HttpDataSource.HttpDataSourceException.TYPE_OPEN
    )

    private fun answer(code: Int) =
        HttpDataSource.InvalidResponseCodeException(code, null, null, emptyMap(), spec, ByteArray(0))

    private fun retryDelay(error: IOException, count: Int, task: Long = 1L, bytesLoaded: Long = 0L) = policy.getRetryDelayMsFor(
        LoadErrorInfo(
            LoadEventInfo(task, spec, song, emptyMap(), now, 0L, bytesLoaded),
            MediaLoadData(C.DATA_TYPE_MEDIA),
            error,
            count
        )
    )

    /** What Media3 checks when the player has nothing left to play. */
    private fun givesUpAfter(errorCount: Int) = errorCount > policy.getMinimumLoadableRetryCount(C.DATA_TYPE_MEDIA)

    @Test
    fun `a song waits three minutes for its server and then gives up`() {
        listOf(offline, answer(502)).forEachIndexed { index, error ->
            val start = now
            for (count in 1..30) {
                assertThat(retryDelay(error, count, task = index.toLong())).isNotEqualTo(C.TIME_UNSET)
                assertThat(givesUpAfter(count)).isFalse()
                now += 5_000L
            }
            now = start + CloudLoadErrorPolicy.MAX_WAIT_MS
            assertThat(givesUpAfter(31)).isTrue()
            policy.onLoadTaskConcluded(index.toLong())
            assertThat(givesUpAfter(1)).isFalse()
        }
    }

    @Test
    fun `a second outage in the same song gets its own wait`() {
        // Media3 raises its count before it asks the policy, so progress never brings it back to 1 here.
        for (count in 1..4) retryDelay(offline, count, bytesLoaded = 1_000_000L)
        now += CloudLoadErrorPolicy.MAX_WAIT_MS
        retryDelay(offline, count = 5, bytesLoaded = 5_000_000L)

        assertThat(givesUpAfter(5)).isFalse()
    }

    @Test
    fun `receiving the same bytes on every try is no progress`() {
        var received = 0L
        for (count in 1..40) {
            received += 60_000L
            retryDelay(offline, count, bytesLoaded = received)
            now += 5_000L
        }

        assertThat(givesUpAfter(40)).isTrue()
    }

    @Test
    fun `a song the server refuses or doesn't have isn't tried again`() {
        listOf(400, 401, 403, 404, 410, 415, 500, 501).forEach { code ->
            assertThat(retryDelay(answer(code), count = 1)).isEqualTo(C.TIME_UNSET)
        }
    }

    @Test
    fun `the filling of a transcode doesn't make the song longer`() {
        // 123 s of 16 kB: the song's 120 s and the room the proxy leaves.
        val estimate = ConstantBitrateSeekMap(1_968_000L, 0L, 128_000, 1)
        val extractor = mockk<Extractor>(relaxed = true) {
            every { init(any()) } answers { firstArg<ExtractorOutput>().seekMap(estimate) }
        }
        val factory = SongLengthExtractorsFactory { arrayOf(extractor) }
        fun seekMapFor(headers: Map<String, List<String>>): SeekMap {
            val received = slot<SeekMap>()
            val output = mockk<ExtractorOutput> { every { seekMap(capture(received)) } returns Unit }
            factory.createExtractors(song, headers).single().init(output)
            return received.captured
        }

        val shortened = seekMapFor(mapOf("x-content-duration" to listOf("120.0")))
        assertThat(shortened.durationUs).isEqualTo(120_000_000L)
        assertThat(shortened.getSeekPoints(60_000_000L)).isEqualTo(estimate.getSeekPoints(60_000_000L))
        assertThat(seekMapFor(mapOf("x-content-duration" to listOf("130.0"))).durationUs).isEqualTo(123_000_000L)
        assertThat(seekMapFor(emptyMap()).durationUs).isEqualTo(123_000_000L)
    }

    @Test
    fun `a download that finishes during a play isn't used before the next play`() {
        val stream = uri("http://127.0.0.1/song")
        val file = uri("file:///song.opus")
        var download: Uri? = null
        fun resolver() = CloudSourceResolver(findDownload = { download }, resolveStream = { stream })

        val firstPlay = resolver()
        assertThat(firstPlay.resolveDataSpec(spec).uri).isSameInstanceAs(stream)
        download = file
        assertThat(firstPlay.resolveDataSpec(spec.subrange(1_000L)).uri).isSameInstanceAs(stream)
        assertThat(firstPlay.resolveDataSpec(spec).uri).isSameInstanceAs(stream)

        val secondPlay = resolver()
        assertThat(secondPlay.resolveDataSpec(spec).uri).isSameInstanceAs(file)
        download = null
        assertThat(secondPlay.resolveDataSpec(spec.subrange(1_000L)).uri).isSameInstanceAs(file)
    }
}
