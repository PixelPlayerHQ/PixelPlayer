package com.pixel.player.data.service.player

import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.atomic.AtomicReference
import kotlin.concurrent.thread

class SafeHttpDataSourceTest {

    private fun dataSource(code: Int, body: String, vararg headers: Pair<String, String>): HttpDataSource {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            Response.Builder()
                .request(chain.request())
                .protocol(Protocol.HTTP_1_1)
                .code(code)
                .message("")
                .apply { headers.forEach { (name, value) -> header(name, value) } }
                .body(body.toResponseBody())
                .build()
        }.build()
        return SafeHttpDataSource.Factory(client, isAllowedLoopbackUri = { true }).createDataSource()
    }

    private fun spec(position: Long, url: String = "http://127.0.0.1:4000/song"): DataSpec {
        val uri = mockk<Uri> { every { this@mockk.toString() } returns url }
        return DataSpec.Builder().setUri(uri).setPosition(position).build()
    }

    @Test
    fun `a load that goes on right at the end of the stream finds it empty`() {
        val source = dataSource(416, "", "Content-Range" to "bytes */500")

        assertThat(source.open(spec(position = 500))).isEqualTo(0L)
        assertThat(source.read(ByteArray(8), 0, 8)).isEqualTo(C.RESULT_END_OF_INPUT)
        source.close()
    }

    @Test
    fun `a position past the end is reported as such`() {
        val refused = assertThrows<HttpDataSource.InvalidResponseCodeException> {
            dataSource(416, "", "Content-Range" to "bytes */500").open(spec(position = 501))
        }
        assertThat(refused.responseCode).isEqualTo(416)

        val tooShort = assertThrows<HttpDataSource.HttpDataSourceException> {
            dataSource(200, "0123456789").open(spec(position = 11))
        }
        assertThat(tooShort.reason).isEqualTo(PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE)
    }

    @Test
    fun `seeking again does not wait for the answer to the previous request`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { silentServer ->
            val source = SafeHttpDataSource.Factory(OkHttpClient(), isAllowedLoopbackUri = { true }).createDataSource()
            val failure = AtomicReference<Throwable>()
            val loading = thread {
                try {
                    source.open(spec(position = 0, url = "http://127.0.0.1:${silentServer.localPort}/song"))
                } catch (e: IOException) {
                    failure.set(e)
                }
            }
            silentServer.accept().use {
                // What the player does to a load it cancels.
                loading.interrupt()
                loading.join(5_000)
            }

            assertThat(loading.isAlive).isFalse()
            assertThat(failure.get()).isInstanceOf(HttpDataSource.HttpDataSourceException::class.java)
        }
    }
}
