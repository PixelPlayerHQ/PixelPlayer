package com.pixel.player.desktop.server

import com.google.common.truth.Truth.assertThat
import com.google.common.truth.Truth.assertWithMessage
import com.sun.management.OperatingSystemMXBean
import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpsConfigurator
import com.sun.net.httpserver.HttpsServer
import java.lang.management.ManagementFactory
import java.net.InetSocketAddress
import java.nio.file.Path
import java.security.KeyStore
import javax.net.ssl.KeyManagerFactory
import javax.net.ssl.SSLContext
import kotlin.io.path.inputStream
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class SystemHttpTest {
    /** Says what it was asked, sends on to itself from /moved, to its query from /302 and /307, and never answers at /silence. */
    private class EchoServer : FakeFileServer() {
        override fun handle(exchange: HttpExchange) = when (exchange.requestURI.path) {
            "/302", "/307" -> {
                exchange.responseHeaders["Location"] = exchange.requestURI.rawQuery
                exchange.send(exchange.requestURI.path.drop(1).toInt(), "text/plain", ByteArray(0))
            }
            "/moved" -> {
                exchange.responseHeaders["Location"] = "$url/echo"
                exchange.send(302, "text/plain", ByteArray(0))
            }
            "/silence" -> Thread.sleep(60_000)
            else -> {
                val body = exchange.requestBody.readAllBytes().decodeToString()
                val login = exchange.requestHeaders.getFirst("Authorization")
                exchange.send(200, "text/plain", "${exchange.requestMethod} ${exchange.requestURI} $login $body".encodeToByteArray())
            }
        }
    }

    private val server = EchoServer()
    /** On another port of the same host. */
    private val other = EchoServer()

    @AfterEach
    fun close() {
        server.close()
        other.close()
    }

    private fun problemOf(url: String, timeoutSeconds: Int = 20): HttpProblem = runBlocking {
        val failure = assertThrows<HttpFailure> { runBlocking { SystemHttp.send(HttpRequest(url, timeoutSeconds = timeoutSeconds)) } }
        assertWithMessage("no address in the message").that(failure.message).doesNotContain("secret")
        failure.problem
    }

    @Test
    fun `sends what it is given and reads the answer, also of an error`() = runBlocking<Unit> {
        val request = HttpRequest("${server.url}/echo?a=%C5%9F", "POST", mapOf("Authorization" to "Token é"), "ş 1".encodeToByteArray())
        val answer = SystemHttp.send(request)
        assertThat(answer.status).isEqualTo(200)
        assertThat(answer.headers["content-type"]).isEqualTo("text/plain")
        assertThat(answer.text()).startsWith("POST /echo?a=%C5%9F Token")
        assertThat(answer.text()).endsWith("ş 1")

        server.status = 503
        assertThat(SystemHttp.send(HttpRequest(server.url)).status).isEqualTo(503)
    }

    @Test
    fun `a login that is sent on keeps its method, body and headers`() = runBlocking<Unit> {
        val request = HttpRequest("${server.url}/moved", "POST", mapOf("Authorization" to "Token"), "secret".encodeToByteArray())
        assertThat(SystemHttp.send(request).text()).isEqualTo("POST /echo Token secret")
    }

    @Test
    fun `a login never goes to another server`() = runBlocking<Unit> {
        for (status in listOf(302, 307)) {
            val hop = "${server.url}/$status?${other.url}"
            // The second step stays on the other server, which is no reason to trust it.
            for (path in listOf("echo", "$status?${other.url}/echo")) {
                val answer = SystemHttp.send(HttpRequest("$hop/$path", headers = mapOf("Authorization" to "Token", "Accept" to "a/b")))
                assertWithMessage("$status to $path").that(answer.text()).isEqualTo("GET /echo null ")
            }
            other.requests.clear()
            val login = HttpRequest("$hop/echo", "POST", mapOf("Authorization" to "Token"), "secret".encodeToByteArray())
            assertThat(SystemHttp.send(login).status).isEqualTo(status)
            assertThat(other.requests).isEmpty()
        }
    }

    @Test
    fun `a header can't smuggle in another one`() {
        val request = HttpRequest("${server.url}/echo", headers = mapOf("X-Token" to "a\u0000Authorization\u0000b"))
        assertThrows<HttpFailure> { runBlocking { SystemHttp.send(request) } }
        assertThat(server.requests).isEmpty()
    }

    @Test
    fun `a request that is cancelled before it begins is not kept`() = runBlocking<Unit> {
        fun memoryMb() = if (OS.WINDOWS.isCurrentOs) {
            (ManagementFactory.getOperatingSystemMXBean() as OperatingSystemMXBean).committedVirtualMemorySize shr 20
        } else {
            ProcessBuilder("ps", "-o", "rss=", "-p", "${ProcessHandle.current().pid()}").start()
                .inputStream.readAllBytes().decodeToString().trim().toLong() / 1024
        }
        val request = HttpRequest(server.url, "POST", body = ByteArray(64 shl 20) { it.toByte() })
        val before = memoryMb()
        repeat(16) {
            launch {
                cancel()
                SystemHttp.send(request)
            }.join()
        }
        assertThat(memoryMb() - before).isLessThan(512)
        assertThat(server.requests).isEmpty()
    }

    @Test
    fun `tells why there is no answer`() {
        val gone = FakeFileServer().apply { close() }
        assertThat(problemOf("${gone.url}/?password=secret")).isEqualTo(HttpProblem.NoConnection)
        assertThat(problemOf("https://secret.invalid/")).isAnyOf(HttpProblem.NoHost, HttpProblem.Offline)
        assertThat(problemOf("not a url, secret")).isEqualTo(HttpProblem.InvalidUrl)
        assertThat(problemOf("${server.url}/silence?secret", timeoutSeconds = 1)).isEqualTo(HttpProblem.Timeout)
    }

    @Test
    fun `cancelling ends the request at once`() = runBlocking<Unit> {
        val request = launch { SystemHttp.send(HttpRequest("${server.url}/silence")) }
        delay(200)
        val start = TimeSource.Monotonic.markNow()
        request.cancelAndJoin()
        assertThat(start.elapsedNow()).isLessThan(2.seconds)
    }

    @Test
    fun `a certificate that nobody vouches for is refused`(@TempDir folder: Path) {
        val store = folder.resolve("keys.p12")
        val password = "changeit"
        val keytool = ProcessBuilder(
            Path.of(System.getProperty("java.home"), "bin", "keytool").toString(), "-genkeypair", "-alias", "a", "-keyalg", "EC",
            "-dname", "CN=localhost", "-ext", "san=dns:localhost,ip:127.0.0.1", "-storetype", "PKCS12", "-keystore", store.toString(),
            "-storepass", password,
        ).redirectErrorStream(true).start()
        keytool.inputStream.readAllBytes()
        check(keytool.waitFor() == 0)
        val keys = KeyStore.getInstance("PKCS12").apply { store.inputStream().use { load(it, password.toCharArray()) } }
        val managers = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm()).apply { init(keys, password.toCharArray()) }
        val context = SSLContext.getInstance("TLS").apply { init(managers.keyManagers, null, null) }
        val secure = HttpsServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        secure.httpsConfigurator = HttpsConfigurator(context)
        secure.start()
        try {
            assertThat(problemOf("https://127.0.0.1:${secure.address.port}/?secret")).isEqualTo(HttpProblem.Untrusted)
        } finally {
            secure.stop(0)
        }
    }
}
