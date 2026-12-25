package com.pixel.player.data.stream

import kotlinx.coroutines.runBlocking
import okhttp3.Dns
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.net.InetAddress
import java.net.UnknownHostException

class CloudStreamSecurityTest {

    @Test
    fun `validateRangeHeader accepts standard ranges`() {
        val validation = CloudStreamSecurity.validateRangeHeader("bytes=0-1023")

        assertTrue(validation.isValid)
        assertTrue(validation.normalizedHeader == "bytes=0-1023")
        assertTrue(validation.startInclusive == 0L)
        assertTrue(validation.endInclusive == 1023L)
        assertFalse(validation.isSuffixRange)
    }

    @Test
    fun `validateRangeHeader accepts suffix ranges`() {
        val validation = CloudStreamSecurity.validateRangeHeader("bytes=-4096")

        assertTrue(validation.isValid)
        assertTrue(validation.isSuffixRange)
        assertTrue(validation.startInclusive == null)
        assertTrue(validation.endInclusive == 4096L)
    }

    @Test
    fun `validateRangeHeader rejects invalid formats`() {
        assertFalse(CloudStreamSecurity.validateRangeHeader("bytes=1-2,4-5").isValid)
        assertFalse(CloudStreamSecurity.validateRangeHeader("bytes=10-2").isValid)
        assertFalse(CloudStreamSecurity.validateRangeHeader("bytes=-").isValid)
    }

    @Test
    fun `isSafeRemoteStreamUrl blocks localhost`() {
        assertFalse(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "http://127.0.0.1:8000/audio.mp3",
                allowedHostSuffixes = setOf("127.0.0.1"),
                allowHttpForAllowedHosts = true
            )
        )
    }

    @Test
    fun `isSafeRemoteStreamUrl enforces host allowlist and scheme rules`() {
        assertTrue(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "https://m7.music.example.com/file.mp3",
                allowedHostSuffixes = setOf("music.example.com")
            )
        )
        assertFalse(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "https://evil.example.org/file.mp3",
                allowedHostSuffixes = setOf("music.example.com"),
                allowHttpForAllowedHosts = true
            )
        )
        assertFalse(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "https://music.example.com/file.mp3",
                allowedHostSuffixes = emptySet()
            )
        )
    }

    @Test
    fun `isSafeRemoteStreamUrl allows http for lan and vpn servers but not public hosts`() {
        listOf(
            "http://192.168.1.20:4533/rest/stream.view?id=1",
            "http://100.101.102.103:8096/Audio/item1/universal",
            "http://box.tailnet.ts.net:4533/rest/stream.view?id=1",
            "http://nas.local:8096/Audio/item1/universal",
            "http://[fd00::1]:4533/rest/stream.view?id=1",
        ).forEach { url ->
            val host = url.toHttpUrl().host
            assertTrue(
                CloudStreamSecurity.isSafeRemoteStreamUrl(url, setOf(host), allowHttpForAllowedHosts = true),
                "$url should be allowed"
            )
        }
        assertFalse(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "http://music.example.com/rest/stream.view?id=1",
                allowedHostSuffixes = setOf("music.example.com"),
                allowHttpForAllowedHosts = true
            )
        )
        assertFalse(
            CloudStreamSecurity.isSafeRemoteStreamUrl(
                "http://192.168.1.20:4533/rest/stream.view?id=1",
                allowedHostSuffixes = setOf("192.168.1.20"),
                allowHttpForAllowedHosts = false
            )
        )
    }

    @Test
    fun `isSafeRemoteStreamUrl never allows loopback unspecified or metadata hosts`() {
        listOf(
            "http://169.254.169.254/latest/meta-data/",
            "https://169.254.169.254/latest/meta-data/",
            "http://[fd00:ec2::254]/latest/meta-data/",
            "http://0.0.0.0:4533/rest/stream.view",
            "http://[::]:4533/rest/stream.view",
            "http://127.0.0.2:4533/rest/stream.view",
            "http://[::1]:4533/rest/stream.view",
        ).forEach { url ->
            val host = url.toHttpUrl().host
            assertFalse(
                CloudStreamSecurity.isSafeRemoteStreamUrl(url, setOf(host), allowHttpForAllowedHosts = true),
                "$url should be rejected"
            )
        }
    }

    @Test
    fun `resolveSafeRedirectRequest blocks https to http downgrade even on lan hosts`() {
        listOf("music.example.com", "192.168.1.20").forEach { host ->
            val initial = Request.Builder().url("https://$host/rest/stream.view?id=1").build()
            assertNull(
                CloudStreamSecurity.resolveSafeRedirectRequest(
                    originalRequest = initial,
                    locationHeader = "http://$host/rest/stream.view?id=1",
                    allowedHostSuffixes = setOf(host),
                    allowHttpForAllowedHosts = true
                ),
                "downgrade on $host should be rejected"
            )
        }
    }

    @Test
    fun `resolveSafeRedirectRequest strips credentials across hosts and keeps them on the same origin`() {
        val initial = Request.Builder()
            .url("https://music.example.com/Audio/item1/universal")
            .header("Authorization", "MediaBrowser Token=\"secret\"")
            .header("X-Emby-Token", "secret")
            .header("Cookie", "session=secret")
            .header("Range", "bytes=0-1023")
            .build()

        val crossHost = CloudStreamSecurity.resolveSafeRedirectRequest(
            originalRequest = initial,
            locationHeader = "https://cdn.music.example.com/stream/item1",
            allowedHostSuffixes = setOf("music.example.com")
        )
        assertNotNull(crossHost)
        assertNull(crossHost!!.header("Authorization"))
        assertNull(crossHost.header("X-Emby-Token"))
        assertNull(crossHost.header("Cookie"))
        assertEquals("bytes=0-1023", crossHost.header("Range"))

        val sameOrigin = CloudStreamSecurity.resolveSafeRedirectRequest(
            originalRequest = initial,
            locationHeader = "/Audio/item1/stream",
            allowedHostSuffixes = setOf("music.example.com")
        )
        assertNotNull(sameOrigin)
        assertEquals("https://music.example.com/Audio/item1/stream", sameOrigin!!.url.toString())
        assertEquals("MediaBrowser Token=\"secret\"", sameOrigin.header("Authorization"))
    }

    @Test
    fun `resolveSafeRedirectRequest rejects metadata loopback and off-allowlist targets`() {
        val initial = Request.Builder().url("http://192.168.1.20:4533/rest/stream.view?id=1").build()
        listOf(
            "http://169.254.169.254/latest/meta-data/",
            "http://127.0.0.1:8080/navidrome/1",
            "https://evil.example.org/audio.mp3",
            "",
        ).forEach { location ->
            assertNull(
                CloudStreamSecurity.resolveSafeRedirectRequest(
                    originalRequest = initial,
                    locationHeader = location,
                    allowedHostSuffixes = setOf("192.168.1.20", "169.254.169.254", "127.0.0.1"),
                    allowHttpForAllowedHosts = true
                ),
                "'$location' should be rejected"
            )
        }
    }

    @Test
    fun `executeSafeStreamCall follows validated hops and sends no credentials after leaving the origin`() {
        val seen = mutableListOf<Request>()
        val client = fakeUpstream(seen) { request ->
            when (request.url.encodedPath) {
                "/start" -> redirect(request, "https://cdn.music.example.com/hop")
                "/hop" -> redirect(request, "https://music.example.com/final")
                else -> ok(request)
            }
        }
        val initial = Request.Builder()
            .url("https://music.example.com/start")
            .header("Authorization", "secret")
            .build()

        val status = runBlocking {
            CloudStreamSecurity.executeSafeStreamCall(client, initial, setOf("music.example.com")) { it.code }
        }
        assertEquals(200, status)

        assertEquals(
            listOf("/start", "/hop", "/final"),
            seen.map { it.url.encodedPath }
        )
        assertEquals("secret", seen[0].header("Authorization"))
        assertNull(seen[1].header("Authorization"))
        assertNull(seen[2].header("Authorization"))
    }

    @Test
    fun `executeSafeStreamCall fails on an unsafe redirect without requesting it`() {
        val seen = mutableListOf<Request>()
        val client = fakeUpstream(seen) { request ->
            redirect(request, "http://169.254.169.254/latest/meta-data/")
        }
        val initial = Request.Builder().url("http://192.168.1.20:4533/rest/stream.view?id=1").build()

        assertThrows(UnsafeStreamException::class.java) {
            runBlocking {
                CloudStreamSecurity.executeSafeStreamCall(
                    client,
                    initial,
                    setOf("192.168.1.20", "169.254.169.254"),
                    allowHttpForAllowedHosts = true
                ) { it.code }
            }
        }
        assertEquals(1, seen.size)
    }

    @Test
    fun `executeSafeStreamCall stops after the redirect hop limit`() {
        val seen = mutableListOf<Request>()
        val client = fakeUpstream(seen) { request ->
            redirect(request, "/hop${seen.size}")
        }
        val initial = Request.Builder().url("https://music.example.com/start").build()

        assertThrows(UnsafeStreamException::class.java) {
            runBlocking {
                CloudStreamSecurity.executeSafeStreamCall(client, initial, setOf("music.example.com")) { it.code }
            }
        }
        assertEquals(CloudStreamSecurity.MAX_REDIRECT_HOPS + 1, seen.size)
    }

    @Test
    fun `isSupportedAudioContentType only accepts audio-safe types`() {
        assertTrue(CloudStreamSecurity.isSupportedAudioContentType("audio/mpeg"))
        assertTrue(CloudStreamSecurity.isSupportedAudioContentType("application/octet-stream"))
        assertFalse(CloudStreamSecurity.isSupportedAudioContentType("text/html"))
        listOf("application/json", "text/plain", "video/quicktime").forEach { type ->
            assertFalse(CloudStreamSecurity.isSupportedAudioContentType(type), "$type should be rejected")
        }
    }

    @Test
    fun `isSupportedAudioContentType accepts audio-only containers reported under video or application types`() {
        listOf(
            "application/ogg",
            "video/ogg",
            "video/webm",
            "video/x-matroska",
            "video/3gpp",
            "application/x-flac",
            "video/webm; codecs=opus",
            "Video/WebM",
        ).forEach { type ->
            assertTrue(CloudStreamSecurity.isSupportedAudioContentType(type), "$type should be accepted")
        }
    }

    @Test
    fun `isLocalServerHost accepts local network and vpn hosts`() {
        listOf(
            "localhost",
            "127.0.0.1",
            "192.168.1.20",
            "10.0.0.5",
            "172.20.0.3",
            "100.101.102.103",
            "mynas",
            "nas.local",
            "nas.lan",
            "nas.home",
            "nas.internal",
            "nas.home.arpa",
            "box.tailnet.ts.net",
            "::1",
            "[::1]",
            "fd00::1",
            "fc12:3456::1",
            "fe80::abcd",
        ).forEach { host ->
            assertTrue(CloudStreamSecurity.isLocalServerHost(host), "$host should be local")
        }
    }

    @Test
    fun `isLocalServerHost rejects public hosts including public ipv6 literals`() {
        listOf(
            "music.example.com",
            "notlocal.example.org",
            "8.8.8.8",
            "100.32.1.2",
            "2001:db8::1",
            "[2001:db8::1]",
            "2606:4700::1111",
            "fc::1",
            "",
        ).forEach { host ->
            assertFalse(CloudStreamSecurity.isLocalServerHost(host), "'$host' should not be local")
        }
    }

    @Test
    fun `isSafeRemoteStreamUrl blocks alternate loopback metadata and ip suffix spoofing`() {
        listOf(
            "http://localhost.:4533/stream" to setOf("localhost."),
            "http://sub.localhost:4533/stream" to setOf("localhost"),
            "http://0.0.0.1:4533/stream" to setOf("0.0.0.1"),
            "http://169.254.170.2/v2/credentials" to setOf("169.254.170.2"),
            "http://metadata.google.internal/computeMetadata/v1/" to setOf("metadata.google.internal"),
            "http://2130706433/stream" to setOf("2130706433"),
            "http://0177.0.0.1/stream" to setOf("0177.0.0.1"),
            "http://0x7f000001/stream" to setOf("0x7f000001"),
            "https://[::ffff:0:7f00:1]/stream" to setOf("::ffff:0:7f00:1"),
            "https://[64:ff9b::127.0.0.1]/stream" to setOf("64:ff9b::127.0.0.1"),
            "https://evil.192.168.1.20/stream" to setOf("192.168.1.20"),
        ).forEach { (url, allowed) ->
            assertFalse(
                CloudStreamSecurity.isSafeRemoteStreamUrl(url, allowed, allowHttpForAllowedHosts = true),
                "$url should be rejected"
            )
        }
    }

    @Test
    fun `createSafeStreamDns blocks dns rebinding to loopback metadata and embedded ipv6 addresses`() {
        val forbiddenIps = listOf(
            "127.0.0.1",
            "127.0.0.2",
            "0.0.0.0",
            "0.0.0.1",
            "169.254.169.254",
            "169.254.170.2",
            "224.0.0.1",
            "::1",
            "::",
            "fe80::1",
            "fd00:ec2::254",
            "::ffff:0:7f00:1",
            "64:ff9b::127.0.0.1",
        )
        for (ip in forbiddenIps) {
            val safeDns = CloudStreamSecurity.createSafeStreamDns(
                delegate = Dns { listOf(InetAddress.getByName(ip)) }
            )
            assertThrows(UnknownHostException::class.java, {
                safeDns.lookup("rebind.music.example.com")
            }, "Resolved IP $ip should be blocked")
        }

        // Mixed result containing both a public IP and a loopback IP must still be rejected.
        val mixedDns = CloudStreamSecurity.createSafeStreamDns(
            delegate = Dns {
                listOf(
                    InetAddress.getByName("93.184.216.34"),
                    InetAddress.getByName("127.0.0.1")
                )
            }
        )
        assertThrows(UnknownHostException::class.java) {
            mixedDns.lookup("rebind.music.example.com")
        }

        // Two link-local addresses leave nothing to connect to.
        val linkLocalOnly = CloudStreamSecurity.createSafeStreamDns(
            delegate = Dns { listOf(InetAddress.getByName("fe80::1"), InetAddress.getByName("169.254.7.7")) }
        )
        assertThrows(UnknownHostException::class.java) { linkLocalOnly.lookup("nas.local") }

        // Public IP and LAN IP (with allowPrivateNetwork = true) are allowed.
        val publicAddr = InetAddress.getByName("93.184.216.34")
        val lanAddr = InetAddress.getByName("192.168.1.20")
        assertEquals(
            listOf(publicAddr),
            CloudStreamSecurity.createSafeStreamDns(delegate = Dns { listOf(publicAddr) }).lookup("music.example.com")
        )
        assertEquals(
            listOf(lanAddr),
            CloudStreamSecurity.createSafeStreamDns(
                delegate = Dns { listOf(lanAddr) },
                allowPrivateNetwork = true
            ).lookup("music.example.com")
        )
        assertThrows(UnknownHostException::class.java) {
            CloudStreamSecurity.createSafeStreamDns(
                delegate = Dns { listOf(lanAddr) },
                allowPrivateNetwork = false
            ).lookup("music.example.com")
        }
    }

    @Test
    fun `a home server that also announces link-local addresses is reached at its real one`() {
        val lan = InetAddress.getByName("192.168.1.20")
        val uniqueLocal = InetAddress.getByName("fd12:3456::20")
        val dns = CloudStreamSecurity.createSafeStreamDns(
            delegate = Dns {
                listOf(InetAddress.getByName("fe80::1c2b:3aff:fe4d:5e6f"), lan, InetAddress.getByName("169.254.12.3"), uniqueLocal)
            }
        )

        assertEquals(listOf(lan, uniqueLocal), dns.lookup("macmini.local"))
    }

    @Test
    fun `isLocalNetworkHost leaves out vpn addresses and the device itself`() {
        listOf(
            "192.168.1.20", "10.0.0.5", "172.20.0.3", "169.254.7.7", "mynas", "nas.local", "nas.lan", "nas.home.arpa",
            "fd00::1", "[fe80::abcd]",
        ).forEach { host -> assertTrue(CloudStreamSecurity.isLocalNetworkHost(host), "$host is on the local network") }

        listOf(
            "localhost", "127.0.0.1", "::1", "100.101.102.103", "box.tailnet.ts.net", "music.example.com", "8.8.8.8",
            "fd7a:115c:a1e0::6a01:203",
            "2606:4700::1111", "",
        ).forEach { host -> assertFalse(CloudStreamSecurity.isLocalNetworkHost(host), "'$host' is not on the local network") }
    }

    @Test
    fun `executeSafeStreamCall rejects unsafe initial request and ssl-redirecting clients`() {
        val seen = mutableListOf<Request>()
        val client = fakeUpstream(seen) { ok(it) }
        val unsafeInitial = Request.Builder().url("https://evil.example.org/audio.mp3").build()

        assertThrows(UnsafeStreamException::class.java) {
            runBlocking {
                CloudStreamSecurity.executeSafeStreamCall(client, unsafeInitial, setOf("music.example.com")) { it.code }
            }
        }
        assertEquals(0, seen.size)

        val sslRedirectClient = OkHttpClient.Builder()
            .followRedirects(false)
            .followSslRedirects(true)
            .build()
        val safeInitial = Request.Builder().url("https://music.example.com/audio.mp3").build()
        assertThrows(IllegalArgumentException::class.java) {
            runBlocking {
                CloudStreamSecurity.executeSafeStreamCall(sslRedirectClient, safeInitial, setOf("music.example.com")) { it.code }
            }
        }
    }

    private fun fakeUpstream(
        seen: MutableList<Request>,
        respond: (Request) -> Response
    ): OkHttpClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .addInterceptor { chain ->
            val request = chain.request()
            seen += request
            respond(request)
        }
        .build()

    private fun redirect(request: Request, location: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(302)
            .message("Found")
            .header("Location", location)
            .body("".toResponseBody())
            .build()

    private fun ok(request: Request): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(200)
            .message("OK")
            .header("Content-Type", "audio/mpeg")
            .body("audio".toResponseBody())
            .build()
}
