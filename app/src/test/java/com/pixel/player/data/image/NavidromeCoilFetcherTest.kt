package com.pixel.player.data.image

import android.net.Uri
import coil.decode.DataSource
import coil.fetch.SourceResult
import coil.size.Dimension
import coil.size.Size
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody

class NavidromeCoilFetcherTest {

    @TempDir
    lateinit var cacheDir: File

    private val coverUri = coverUri("al-12")

    @BeforeEach
    fun resetReachability() {
        RemoteArtworkCache.resetServerReachability()
    }

    private fun coverUri(coverId: String, size: String? = null) = mockk<Uri>(relaxed = true) {
        every { this@mockk.toString() } returns "navidrome_cover://$ACCOUNT/$coverId" + (size?.let { "?size=$it" } ?: "")
        every { getQueryParameter("size") } returns size
    }

    private fun accountsWith(repository: NavidromeRepository) = mockk<NavidromeAccounts> {
        every { forCover(any()) } returns repository
    }

    private val repository = mockk<NavidromeRepository> {
        every { accountId } returns ACCOUNT
        every { isLoggedIn } returns true
        every { serverUrl } returns "https://gonic.example"
        every { getCoverArtUrl("al-12", 500) } returns "https://gonic.example/rest/getCoverArt.view?id=al-12&size=500"
    }

    @Test
    fun `cancelled fetch propagates the cancellation and aborts the cover download`() = runTest {
        val server = GatedCoverServer(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        var completedNormally = false

        // Coil runs fetchers on the ImageLoader's Default dispatcher.
        val fetch = launch(Dispatchers.Default) {
            NavidromeCoilFetcher(coverUri, accountsWith(repository), server.client, cacheDir).fetch()
            completedNormally = true
        }
        assertThat(server.firstRequestStarted.await(5, TimeUnit.SECONDS)).isTrue()

        fetch.cancel()
        fetch.join()

        assertThat(server.firstCallCancelled.await(5, TimeUnit.SECONDS)).isTrue()
        assertThat(completedNormally).isFalse()
        assertThat(cacheDir.listFiles()).isEmpty()
    }

    @Test
    fun `cached cover is served from disk without contacting the server`() = runTest {
        File(cacheDir, "navidrome_cover_${ACCOUNT}_al-12_500.jpg")
            .writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val unreachable = OkHttpClient.Builder()
            .addInterceptor { throw IOException("The server must not be contacted") }
            .build()

        val result = NavidromeCoilFetcher(coverUri, accountsWith(repository), unreachable, cacheDir).fetch()

        assertThat((result as SourceResult).dataSource).isEqualTo(DataSource.DISK)
    }

    @Test
    fun `now playing uses separate cached variants for requested sizes`() = runTest {
        val rawUri = "navidrome_cover://$ACCOUNT/al-12"
        val originalUri = rawUri.withNavidromeCoverSize(0)
        val highUri = rawUri.withNavidromeCoverSize(800)
        val highCache = RemoteArtworkCache.cacheFileFor(cacheDir, highUri)!!
        val originalCache = RemoteArtworkCache.cacheFileFor(cacheDir, originalUri)!!
        assertThat(highCache).isNotEqualTo(originalCache)
        assertThat(highCache).isNotEqualTo(RemoteArtworkCache.cacheFileFor(cacheDir, rawUri))

        highCache.writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47))
        val sizedCoverUri = coverUri("al-12", size = "800")
        val unavailable = OkHttpClient.Builder()
            .addInterceptor { throw IOException("The server must not be contacted") }
            .build()

        val result = NavidromeCoilFetcher(sizedCoverUri, accountsWith(repository), unavailable, cacheDir).fetch()
        assertThat((result as SourceResult).dataSource).isEqualTo(DataSource.DISK)
    }

    @Test
    fun `size override preserves other options and leaves non-cloud sources alone`() {
        val rawUri = "navidrome_cover://al-12?size=500&other=yes#fragment"
        assertThat(rawUri.withNavidromeCoverSize(800))
            .isEqualTo("navidrome_cover://al-12?other=yes&size=800#fragment")
        val jellyfinUri = "jellyfin_cover://al-12"
        assertThat(jellyfinUri.withNavidromeCoverSize(800))
            .isEqualTo("jellyfin_cover://al-12?size=800")
        val localUri = "content://media/external/audio/albumart/1"
        assertThat(localUri.withNavidromeCoverSize(800)).isEqualTo(localUri)
    }

    @Test
    fun `resolveCloudCoverSize honors Coil requested size buckets and explicit query params`() {
        assertThat(resolveCloudCoverSize(explicitSizeParam = 0, requestedSize = Size(256, 256))).isEqualTo(0)
        assertThat(resolveCloudCoverSize(explicitSizeParam = 800, requestedSize = Size(1200, 1200))).isEqualTo(800)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = null)).isEqualTo(500)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = Size(256, 256))).isEqualTo(300)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = Size(420, 420))).isEqualTo(500)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = Size(640, 640))).isEqualTo(800)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = Size(1200, 900))).isEqualTo(0)
        assertThat(resolveCloudCoverSize(explicitSizeParam = null, requestedSize = Size.ORIGINAL)).isEqualTo(0)
        assertThat(
            resolveCloudCoverSize(
                explicitSizeParam = null,
                requestedSize = Size(Dimension.Undefined, Dimension.Pixels(1080))
            )
        ).isEqualTo(0)
    }

    @Test
    fun `thumbnail request is served from a larger cached cover`() = runTest {
        File(cacheDir, "navidrome_cover_${ACCOUNT}_al-12_800.jpg")
            .writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))
        val unreachable = OkHttpClient.Builder()
            .addInterceptor { throw IOException("The server must not be contacted") }
            .build()

        val result = NavidromeCoilFetcher(coverUri, accountsWith(repository), unreachable, cacheDir, Size(150, 150)).fetch()

        assertThat((result as SourceResult).dataSource).isEqualTo(DataSource.DISK)
    }

    @Test
    fun `no more than four cover downloads run at once per server`() = runTest {
        val inFlight = AtomicInteger()
        val maxInFlight = AtomicInteger()
        val client = OkHttpClient.Builder()
            .dispatcher(okhttp3.Dispatcher().apply { maxRequests = 64; maxRequestsPerHost = 64 })
            .addInterceptor { chain ->
                maxInFlight.accumulateAndGet(inFlight.incrementAndGet()) { a, b -> maxOf(a, b) }
                Thread.sleep(100)
                inFlight.decrementAndGet()
                okhttp3.Response.Builder()
                    .request(chain.request())
                    .protocol(okhttp3.Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47).toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()
        val repository = mockk<NavidromeRepository> {
            every { accountId } returns ACCOUNT
            every { isLoggedIn } returns true
            every { serverUrl } returns "https://limited.example"
            every { getCoverArtUrl(any(), any()) } answers {
                "https://limited.example/rest/getCoverArt.view?id=${firstArg<String>()}"
            }
        }

        (1..10).map { index ->
            val uri = coverUri("al-$index")
            val accounts = accountsWith(repository)
            launch(Dispatchers.Default) { NavidromeCoilFetcher(uri, accounts, client, cacheDir).fetch() }
        }.forEach { it.join() }

        assertThat(maxInFlight.get()).isAtMost(4)
        assertThat(cacheDir.listFiles()).hasLength(10)
    }

    @Test
    fun `covers of a server that cannot be reached are not requested again right away`() = runTest {
        val requestedHosts = mutableListOf<String>()
        val unreachable = OkHttpClient.Builder()
            .addInterceptor { chain ->
                synchronized(requestedHosts) { requestedHosts += chain.request().url.host }
                throw SocketTimeoutException("failed to connect to /192.168.1.10 (port 443) after 8000ms")
            }
            .build()
        fun accountsOf(server: String) = accountsWith(
            mockk {
                every { accountId } returns ACCOUNT
                every { serverUrl } returns "https://$server"
                every { getCoverArtUrl(any(), any()) } answers {
                    "https://$server/rest/getCoverArt.view?id=${firstArg<String>()}"
                }
            }
        )

        listOf("al-1", "al-2", "al-3").forEach { coverId ->
            val result = NavidromeCoilFetcher(coverUri(coverId), accountsOf("home.example"), unreachable, cacheDir).fetch()
            assertThat(result).isNull()
        }
        // Another account's server is not affected.
        NavidromeCoilFetcher(coverUri("al-1"), accountsOf("other.example"), unreachable, cacheDir).fetch()

        assertThat(requestedHosts).containsExactly("home.example", "other.example").inOrder()
    }

    @Test
    fun `failed download leaves the cover unresolved`() = runTest {
        val failing = OkHttpClient.Builder()
            .addInterceptor { throw IOException("Connection refused") }
            .build()

        val result = NavidromeCoilFetcher(coverUri, accountsWith(repository), failing, cacheDir).fetch()

        assertThat(result).isNull()
        assertThat(cacheDir.listFiles()).isEmpty()
    }

    private companion object {
        const val ACCOUNT = "0123456789abcdef"
    }
}
