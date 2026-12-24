package com.pixel.player.data.image

import android.net.Uri
import coil.fetch.SourceResult
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.jellyfin.JellyfinRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class JellyfinCoilFetcherTest {

    @TempDir
    lateinit var cacheDir: File

    private val png = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47)

    private val coverUri = coverUri("item-1")
    private val repository = mockk<JellyfinRepository> {
        every { isLoggedIn } returns true
        every { getImageUrl(any(), 500) } answers {
            "https://jellyfin.example/Items/${firstArg<String>()}/Images/Primary?maxWidth=500"
        }
        every { getAuthorizationHeader() } returns "MediaBrowser Token=\"token\""
        coEvery { getAlbumCoverItemId(any()) } returns null
        coEvery { getAlbumItemId(any()) } returns "album-1"
    }

    /** A client for a server that can't be reached, like a LAN server with the VPN off. */
    private val unreachableRequests = AtomicInteger()
    private val unreachableClient = OkHttpClient.Builder()
        .addInterceptor {
            unreachableRequests.incrementAndGet()
            throw ConnectException("Failed to connect")
        }
        .build()

    @BeforeEach
    fun resetServerState() {
        RemoteArtworkCache.resetServerReachability()
        RemoteArtworkCache.clearCache(cacheDir)
    }

    /** A server with images for [items] only; [requested] collects the items asked for. */
    private fun serverWithImagesOf(vararg items: String, requested: MutableList<String>, missingCode: Int = 404) =
        OkHttpClient.Builder()
            .addInterceptor { chain ->
                val item = chain.request().url.pathSegments[1]
                synchronized(requested) { requested += item }
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(if (item in items) 200 else missingCode)
                    .message("")
                    .body(png.toResponseBody("image/png".toMediaType()))
                    .build()
            }
            .build()

    private fun coverUri(itemId: String) = mockk<Uri>(relaxed = true) {
        every { host } returns itemId
        every { getQueryParameter("size") } returns null
    }

    private fun cacheCover(itemId: String, sizePx: Int = 500): File =
        File(cacheDir, RemoteArtworkCache.cacheFileName("jellyfin_cover", itemId, sizePx))
            .apply { writeBytes(png) }

    private fun SourceResult.cachedPath(): String = source.file().toString()

    @Test
    fun `cancelled fetch propagates the cancellation and aborts the cover download`() = runTest {
        val server = GatedCoverServer(png)
        var completedNormally = false

        // Coil runs fetchers on the ImageLoader's Default dispatcher.
        val fetch = launch(Dispatchers.Default) {
            JellyfinCoilFetcher(coverUri, repository, server.client, cacheDir).fetch()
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
    fun `uncached song cover falls back to the cached album cover when the server is unreachable`() = runTest {
        val albumCover = cacheCover("album-cover")
        coEvery { repository.getAlbumCoverItemId("item-1") } returns "album-cover"

        val result = JellyfinCoilFetcher(coverUri, repository, unreachableClient, cacheDir).fetch()

        assertThat((result as SourceResult).cachedPath()).isEqualTo(albumCover.absolutePath)
        // Not cached as the song's own cover.
        assertThat(File(cacheDir, RemoteArtworkCache.cacheFileName("jellyfin_cover", "item-1", 500)).exists())
            .isFalse()
    }

    @Test
    fun `no cover when neither the song nor its album cover is cached`() = runTest {
        coEvery { repository.getAlbumCoverItemId("item-1") } returns "album-cover"

        val result = JellyfinCoilFetcher(coverUri, repository, unreachableClient, cacheDir).fetch()

        assertThat(result).isNull()
    }

    @Test
    fun `after an unreachable server further covers skip the network and use the album fallback`() = runTest {
        val albumCover = cacheCover("album-cover")
        coEvery { repository.getAlbumCoverItemId(any()) } returns "album-cover"

        JellyfinCoilFetcher(coverUri, repository, unreachableClient, cacheDir).fetch()
        assertThat(unreachableRequests.get()).isEqualTo(1)

        val result = JellyfinCoilFetcher(coverUri("item-2"), repository, unreachableClient, cacheDir).fetch()

        assertThat(unreachableRequests.get()).isEqualTo(1)
        assertThat((result as SourceResult).cachedPath()).isEqualTo(albumCover.absolutePath)
    }

    @Test
    fun `a read timeout does not skip later cover downloads`() = runTest {
        val requests = AtomicInteger()
        val slowClient = OkHttpClient.Builder()
            .addInterceptor {
                requests.incrementAndGet()
                throw SocketTimeoutException("timeout")
            }
            .build()

        JellyfinCoilFetcher(coverUri, repository, slowClient, cacheDir).fetch()
        JellyfinCoilFetcher(coverUri("item-2"), repository, slowClient, cacheDir).fetch()

        assertThat(requests.get()).isEqualTo(2)
    }

    @Test
    fun `reachable server still downloads the song's own cover`() = runTest {
        cacheCover("album-cover")
        coEvery { repository.getAlbumCoverItemId("item-1") } returns "album-cover"
        val server = GatedCoverServer(png).apply { releaseFirstResponse() }

        val result = JellyfinCoilFetcher(coverUri, repository, server.client, cacheDir).fetch()

        val songCover = File(cacheDir, RemoteArtworkCache.cacheFileName("jellyfin_cover", "item-1", 500))
        assertThat((result as SourceResult).cachedPath()).isEqualTo(songCover.absolutePath)
        assertThat(songCover.readBytes()).isEqualTo(png)
    }

    @Test
    fun `a song without an image shows and caches the image of its album`() = runTest {
        val requested = mutableListOf<String>()
        val client = serverWithImagesOf("album-1", requested = requested)

        val first = JellyfinCoilFetcher(coverUri, repository, client, cacheDir).fetch()
        val second = JellyfinCoilFetcher(coverUri("item-2"), repository, client, cacheDir).fetch()

        // Other apps read the file named after the song.
        assertThat((first as SourceResult).cachedPath()).endsWith("jellyfin_cover_item-1_500.jpg")
        assertThat((second as SourceResult).cachedPath()).endsWith("jellyfin_cover_item-2_500.jpg")
        assertThat(File(cacheDir, "jellyfin_cover_item-1_500.jpg").readBytes()).isEqualTo(png)
        // The album's image is downloaded once for all of its songs.
        assertThat(requested).containsExactly("item-1", "album-1", "item-2").inOrder()
    }

    @Test
    fun `a server error is not taken for a missing image`() = runTest {
        val requested = mutableListOf<String>()
        val client = serverWithImagesOf("album-1", requested = requested, missingCode = 503)

        repeat(2) {
            assertThat(JellyfinCoilFetcher(coverUri, repository, client, cacheDir).fetch()).isNull()
        }

        assertThat(requested).containsExactly("item-1", "item-1")
    }
}
