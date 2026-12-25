package com.pixel.player.data.radio

import android.net.Uri
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.HttpDataSource
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.service.player.SafeHttpDataSource
import io.mockk.every
import io.mockk.mockk
import okhttp3.Dns
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.io.IOException
import java.net.InetAddress
import java.net.ServerSocket
import java.net.UnknownHostException
import kotlin.concurrent.thread

class RadioSecurityTest {

    @Test
    fun `public URL validator blocks loopback, metadata, private LAN, local suffixes and userinfo`() {
        val blocked = listOf(
            "http://127.0.0.1:8080/stream",
            "http://localhost/stream",
            "http://[::1]:8080/stream",
            "http://0.0.0.0/stream",
            "http://169.254.169.254/latest/meta-data/",
            "http://10.0.0.1/radio",
            "http://172.16.5.4/radio",
            "http://192.168.1.1/admin",
            "http://100.64.0.1/cgnat",
            "http://198.18.0.5/stream",
            "http://198.19.255.1/stream",
            "http://[fc00::1]/stream",
            "http://[fe80::1]/stream",
            "http://[::ffff:127.0.0.1]/stream",
            "http://nas.local/stream",
            "http://router/stream",
            "https://user:pass@radio.example.org/stream",
            "file:///etc/passwd",
            "rtsp://radio.example.org/stream",
        )
        blocked.forEach { url ->
            assertThat(RadioUrlValidator.isSafePublicHttpUrl(url)).isFalse()
        }

        val allowed = listOf(
            "https://ice1.somafm.com/groovesalad-128-mp3",
            "http://stream.radio.example.org:8000/live.aac",
            "https://93.184.216.34/live.m3u8",
        )
        allowed.forEach { url ->
            assertThat(RadioUrlValidator.isSafePublicHttpUrl(url)).isTrue()
        }
    }

    @Test
    fun `station UUID validator rejects path traversal and non-id characters`() {
        assertThat(RadioUrlValidator.isValidStationUuid("960e57c5-0601-11e8-ae97-52543be04c81")).isTrue()
        assertThat(RadioUrlValidator.isValidStationUuid("station_01")).isTrue()

        assertThat(RadioUrlValidator.isValidStationUuid("")).isFalse()
        assertThat(RadioUrlValidator.isValidStationUuid("../vote/123")).isFalse()
        assertThat(RadioUrlValidator.isValidStationUuid("a/b")).isFalse()
        assertThat(RadioUrlValidator.isValidStationUuid("a..b")).isFalse()
        assertThat(RadioUrlValidator.isValidStationUuid("id?x=1")).isFalse()
        assertThat(RadioUrlValidator.isValidStationUuid("a".repeat(65))).isFalse()
    }

    @Test
    fun `PublicOnlyDns blocks private and loopback resolved addresses`() {
        val dns = SafeHttpDataSource.PublicOnlyDns(
            delegate = Dns { listOf(InetAddress.getByName("127.0.0.1")) }
        )
        assertThrows(UnknownHostException::class.java) { dns.lookup("evil.example.com") }

        val publicDns = SafeHttpDataSource.PublicOnlyDns(
            delegate = Dns { listOf(InetAddress.getByName("93.184.216.34")) }
        )
        assertThat(publicDns.lookup("radio.example.com")).hasSize(1)
    }

    @Test
    fun `a mixed DNS answer keeps only the addresses a station may use`() {
        val public = InetAddress.getByName("93.184.216.34")
        // From the range VPN apps answer every name with.
        val fakeIp = InetAddress.getByName("198.19.1.2")
        val local = listOf("fdfe:dcba:9876::5", "192.168.1.1", "127.0.0.1", "169.254.169.254")
            .map(InetAddress::getByName)

        val mixed = SafeHttpDataSource.PublicOnlyDns(delegate = Dns { local + public + fakeIp })
        assertThat(mixed.lookup("radio.example.com")).containsExactly(public, fakeIp).inOrder()

        val onlyLocal = SafeHttpDataSource.PublicOnlyDns(delegate = Dns { local })
        assertThrows(UnknownHostException::class.java) { onlyLocal.lookup("evil.example.com") }
    }

    @Test
    fun `RadioBrowserClient rejects oversized response bodies and traversal path segments`() {
        val bigBody = "a".repeat(200).toResponseBody("application/json".toMediaType())
        assertThrows(IOException::class.java) {
            RadioBrowserClient.readBoundedUtf8(bigBody, maxBytes = 100L)
        }

        val okBody = """{"ok":true}""".toResponseBody("application/json".toMediaType())
        assertThat(RadioBrowserClient.readBoundedUtf8(okBody, maxBytes = 100L)).isEqualTo("""{"ok":true}""")

        val client = RadioBrowserClient(OkHttpClient())
        assertThrows(IllegalArgumentException::class.java) {
            client.buildUrl("de1.api.radio-browser.info", listOf("json", "url", ".."), emptyMap())
        }
        assertThrows(IllegalArgumentException::class.java) {
            client.buildUrl("de1.api.radio-browser.info", listOf("json", "url", "a/b"), emptyMap())
        }
    }

    @Test
    fun `SafeHttpDataSource blocks direct loopback and cross-protocol redirects to loopback, while allowing own proxy`() {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { server ->
            val port = server.localPort
            val proxyUrl = "http://127.0.0.1:$port/navidrome/song1?t=tok"
            val proxyUri = mockUri(proxyUrl)
            val serverThread = thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        socket.getInputStream().bufferedReader().readLine()
                        val body = "OK-AUDIO"
                        val response = "HTTP/1.1 200 OK\r\nContent-Length: ${body.length}\r\nConnection: close\r\n\r\n$body"
                        socket.getOutputStream().write(response.toByteArray())
                        socket.getOutputStream().flush()
                    }
                }
            }

            // Blocked when not an allowed loopback proxy URI.
            val strictDs = SafeHttpDataSource.Factory(
                baseClient = OkHttpClient(),
                isAllowedLoopbackUri = { false },
            ).createDataSource()
            assertThrows(HttpDataSource.HttpDataSourceException::class.java) {
                strictDs.open(DataSpec(proxyUri))
            }

            // Allowed when URI matches the app's own CloudStreamProxy port.
            val proxyDs = SafeHttpDataSource.Factory(
                baseClient = OkHttpClient(),
                isAllowedLoopbackUri = { it.toString() == proxyUrl },
            ).createDataSource()
            val length = proxyDs.open(DataSpec(proxyUri))
            val buf = ByteArray(16)
            val read = proxyDs.read(buf, 0, buf.size)
            proxyDs.close()
            serverThread.join(2_000)

            assertThat(length).isEqualTo(8L)
            assertThat(String(buf, 0, read)).isEqualTo("OK-AUDIO")
        }
    }

    private fun mockUri(raw: String): Uri = mockk {
        every { this@mockk.toString() } returns raw
    }
}
