package com.pixel.player.data.worker

import android.app.NotificationManager
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.work.ListenableWorker.Result
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.OfflineTrackDao
import com.pixel.player.data.database.OfflineTrackEntity
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import com.pixel.player.data.navidrome.playback.NavidromeStreamFormat
import com.pixel.player.data.navidrome.playback.NavidromeStreamProfileSelector
import com.pixel.player.data.navidrome.playback.NavidromeTranscodeProfile
import com.pixel.player.data.offline.CloudDownloadExports
import com.pixel.player.data.offline.CloudDownloadNotifications
import com.pixel.player.data.offline.CloudExportResult
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.offline.DownloadStorage
import com.pixel.player.data.offline.DownloadTestStorage
import com.pixel.player.data.offline.DownloadVolume
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.youtube.YouTubeException
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.playback.YouTubeStream
import com.pixel.player.data.youtube.playback.YouTubeStreamResolver
import io.mockk.clearMocks
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkObject
import io.mockk.unmockkObject
import io.mockk.verify
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import okhttp3.Call
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.asResponseBody
import okio.Buffer
import okio.Source
import okio.Timeout
import okio.buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

class CloudTrackDownloadWorkerTest {
    @TempDir
    lateinit var filesDir: File

    private val audio = Random(7).nextBytes(3 * MEGABYTE)
    private val requests = CopyOnWriteArrayList<Request>()

    /** Answers the requests to the server; [reply] and [audioReply] build answers. */
    private var server: (Request, Call) -> Response = { request, _ -> audioReply(request) }
    private var freeBytes = 10L * 1024 * MEGABYTE

    /** As on a real disk, what was downloaded so far takes up room until it is deleted. */
    private val storage = DownloadStorage { freeBytes - (directory.listFiles().orEmpty().sumOf(File::length)) }
    private var profile = NavidromeTranscodeProfile.ORIGINAL

    private var row = OfflineTrackEntity(
        downloadId = "download",
        attemptId = "attempt",
        songId = "1",
        sourceUri = "navidrome://track",
        provider = "navidrome",
        title = "Track",
        mimeType = "audio/flac",
        localPath = null,
        state = OfflineDownloadStatus.QUEUED.storageValue,
        createdAt = 0L,
        updatedAt = 0L
    )
    private val dao = mockk<OfflineTrackDao> {
        coEvery { getByDownloadId("download") } answers { row }
        coEvery { isCurrentAttempt("download", "attempt") } returns true
        coEvery { countFailed() } returns 1
        coEvery { updateState(any(), any(), any(), any(), any(), any(), any(), any()) } coAnswers {
            row = row.copy(
                state = arg(2),
                bytesDownloaded = arg(3),
                totalBytes = arg(4),
                localPath = arg(5),
                errorCode = arg(6)
            )
            1
        }
    }
    private val exports = mockk<CloudDownloadExports> {
        coEvery { export(any()) } returns CloudExportResult.DISABLED
    }
    private val device = DownloadTestStorage { filesDir }
    private var isPaused = false

    /** What the next work is told about the runs before it. */
    private var spentRuns = 0
    private var waits = 0
    private val queue = mockk<CloudOfflineRepository> {
        every { isPaused } answers { flowOf(this@CloudTrackDownloadWorkerTest.isPaused) }
        coEvery { schedulePendingDownloads(any()) } returns false
        coEvery { scheduleAfterWait(any(), any(), any(), any(), any()) } coAnswers {
            this@CloudTrackDownloadWorkerTest.spentRuns = arg(3)
            this@CloudTrackDownloadWorkerTest.waits = arg(4)
        }
    }
    private var youTubeAudio = audio
    private val youTube = mockk<YouTubeStreamResolver>(relaxed = true) {
        coEvery { resolveForDownload("dQw4w9WgXcQ") } answers {
            YouTubeStream(
                url = "https://rr1.googlevideo.com/videoplayback?itag=251",
                itag = 251,
                mimeType = "audio/webm",
                codec = "opus",
                bitrate = 130_000,
                contentLength = youTubeAudio.size.toLong(),
                loudnessDb = null,
                expiresInMs = 21_540_000L,
                client = "VISIONOS"
            )
        }
    }
    private var networkCapabilities = setOf(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    private val connectivityManager = mockk<ConnectivityManager> {
        every { activeNetwork } returns mockk()
        every { getNetworkCapabilities(any()) } returns mockk {
            every { hasCapability(any()) } answers { firstArg<Int>() in networkCapabilities }
        }
    }
    private val context = mockk<Context>(relaxed = true) {
        every { getSystemService(ConnectivityManager::class.java) } returns connectivityManager
        every { getSystemService(NotificationManager::class.java) } returns mockk(relaxed = true)
    }
    private val directory get() = File(filesDir, "cloud_downloads")

    @BeforeEach
    fun watchNotifications() = mockkObject(CloudDownloadNotifications)

    @AfterEach
    fun stopWatching() = unmockkObject(CloudDownloadNotifications)

    private fun worker(runAttempt: Int = 0): CloudTrackDownloadWorker {
        val repository = mockk<NavidromeRepository> {
            every { api } returns mockk()
            every { serverUrl } returns "https://music.example.com"
            every { getStreamUrl(any(), any()) } returns "https://music.example.com/rest/stream?id=track"
        }
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            requests += chain.request()
            server(chain.request(), chain.call())
        }.build()
        return CloudTrackDownloadWorker(
            appContext = context,
            workerParams = mockk<WorkerParameters>(relaxed = true) {
                every { id } returns UUID.randomUUID()
                every { runAttemptCount } returns runAttempt
                every { inputData } returns workDataOf(
                    CloudTrackDownloadWorker.KEY_DOWNLOAD_ID to row.downloadId,
                    CloudTrackDownloadWorker.KEY_ATTEMPT_ID to row.attemptId,
                    CloudTrackDownloadWorker.KEY_SOURCE_URI to row.sourceUri,
                    CloudTrackDownloadWorker.KEY_SPENT_RUNS to spentRuns,
                    CloudTrackDownloadWorker.KEY_WAITS to waits
                )
            },
            dao = dao,
            musicDao = mockk<MusicDao> { coEvery { getAlbumArtUriByContentUri(any()) } returns null },
            navidromeAccounts = mockk<NavidromeAccounts> { every { forSong(any()) } returns repository },
            navidromeStreamProfileSelector = mockk<NavidromeStreamProfileSelector> {
                coEvery { downloadProfile(any()) } answers { profile }
            },
            jellyfinRepository = mockk(),
            youTubeStreamResolver = { youTube },
            exports = exports,
            cloudOfflineRepository = queue,
            locations = device.locations,
            storage = storage,
            baseOkHttpClient = client
        )
    }

    private fun run(runAttempt: Int = 0): Result = runBlocking { worker(runAttempt).doWork() }

    /** A run whose connection breaks after the first megabyte. */
    private fun runCutShort(): Result {
        server = { request, _ -> audioReply(request, failAfter = MEGABYTE) }
        return run()
    }

    private fun reply(request: Request, code: Int, contentType: String, body: Source, length: Long) =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("fake")
            .header("Content-Type", contentType)
            .header("Content-Length", length.toString())
            .body(body.buffer().asResponseBody(contentType.toMediaType(), length))
            .build()

    /**
     * A server that can continue a file, like Navidrome: one modification date for every quality.
     * The body ends in [failure] after [failAfter] bytes.
     */
    private fun audioReply(
        request: Request,
        content: ByteArray = audio,
        contentType: String = "audio/flac",
        lastModified: String? = SERVER_DATE,
        failAfter: Int = Int.MAX_VALUE,
        failure: () -> Unit = { throw IOException("connection reset") }
    ): Response {
        val start = request.header("Range")
            ?.takeIf { request.header("If-Range") == lastModified }
            ?.removePrefix("bytes=")?.removeSuffix("-")?.toInt()
        val body = Buffer().write(content, start ?: 0, content.size - (start ?: 0))
        var sent = 0L
        val source = object : Source {
            override fun read(sink: Buffer, byteCount: Long): Long {
                if (sent >= failAfter) failure()
                return body.read(sink, minOf(byteCount, failAfter - sent)).also { sent += it }
            }

            override fun timeout() = Timeout.NONE
            override fun close() = Unit
        }
        val length = (content.size - (start ?: 0)).toLong()
        return reply(request, if (start == null) 200 else 206, contentType, source, length).newBuilder()
            .apply {
                lastModified?.let { header("Last-Modified", it) }
                start?.let { header("Content-Range", "bytes $it-${content.size - 1}/${content.size}") }
            }
            .build()
    }

    private fun assertDownloaded(content: ByteArray = audio) {
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.COMPLETE.storageValue)
        assertThat(File(row.localPath!!).readBytes().contentEquals(content)).isTrue()
        assertThat(directory.list()!!.toList()).containsExactly(File(row.localPath!!).name)
    }

    private fun assertFailed(error: OfflineDownloadError) {
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.FAILED.storageValue)
        assertThat(row.errorCode).isEqualTo(error.code)
        assertThat(directory.list()!!.toList()).isEmpty()
        coVerify(exactly = 1) { queue.schedulePendingDownloads(any()) }
    }

    @Test
    fun `a track is downloaded and the next one starts`() {
        assertThat(run()).isEqualTo(Result.success())

        assertDownloaded()
        coVerify(exactly = 1) { exports.export("download") }
        coVerify(exactly = 1) { queue.schedulePendingDownloads(any()) }
    }

    @Test
    fun `errors that can't go away fail on the first try and free the slot`() {
        mapOf(
            401 to OfflineDownloadError.ACCESS_DENIED,
            404 to OfflineDownloadError.NOT_FOUND,
            200 to OfflineDownloadError.NOT_AUDIO
        ).forEach { (code, error) ->
            clearMocks(queue, answers = false)
            server = { request, _ -> reply(request, code, "application/xml", Buffer().writeUtf8("<error/>"), 8L) }

            assertThat(run()).isEqualTo(Result.failure())

            assertFailed(error)
        }
        assertThat(requests).hasSize(3)
    }

    @Test
    fun `an overloaded server is asked again until the retries are used up`() {
        server = { request, _ -> reply(request, 503, "text/plain", Buffer(), 0L) }

        assertThat(run(runAttempt = 0)).isEqualTo(Result.retry())
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        coVerify(exactly = 0) { queue.schedulePendingDownloads(any()) }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.failure())
        assertFailed(OfflineDownloadError.SERVER)
    }

    @Test
    fun `a dropped connection goes on where it stopped`() {
        assertThat(runCutShort()).isEqualTo(Result.retry())
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())
        assertThat(row.totalBytes).isEqualTo(audio.size.toLong())

        server = { request, _ -> audioReply(request) }
        assertThat(run(runAttempt = 1)).isEqualTo(Result.success())

        assertThat(requests.last().header("Range")).isEqualTo("bytes=$MEGABYTE-")
        assertDownloaded()
    }

    /** Exactly the range it is asked for, as YouTube's servers send it. */
    private fun youTubeReply(request: Request, failAfter: Int = Int.MAX_VALUE): Response {
        val (start, end) = request.header("Range")!!.removePrefix("bytes=").split('-').map(String::toInt)
        return audioReply(
            request.newBuilder().header("If-Range", SERVER_DATE).header("Range", "bytes=$start-").build(),
            content = youTubeAudio.copyOf(end + 1),
            contentType = "audio/webm",
            failAfter = failAfter
        ).newBuilder().header("Content-Range", "bytes $start-$end/${youTubeAudio.size}").build()
    }

    @Test
    fun `a long YouTube song is downloaded in pieces, which YouTube sends at full speed`() {
        row = row.copy(sourceUri = "youtube://dQw4w9WgXcQ", provider = "youtube")
        youTubeAudio = Random(8).nextBytes(9 * MEGABYTE)
        server = { request, _ -> youTubeReply(request) }

        assertThat(run()).isEqualTo(Result.success())

        assertThat(requests.map { it.header("Range") })
            .containsExactly("bytes=0-${8 * MEGABYTE - 1}", "bytes=${8 * MEGABYTE}-${9 * MEGABYTE - 1}").inOrder()
        assertDownloaded(youTubeAudio)
    }

    @Test
    fun `a YouTube song is asked for as a range from the start and goes on where it stopped`() {
        row = row.copy(sourceUri = "youtube://dQw4w9WgXcQ", provider = "youtube")
        server = { request, _ -> youTubeReply(request, failAfter = MEGABYTE) }
        assertThat(run()).isEqualTo(Result.retry())
        assertThat(requests.last().header("Range")).isEqualTo("bytes=0-${audio.size - 1}")
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())

        server = { request, _ -> youTubeReply(request) }
        assertThat(run(runAttempt = 1)).isEqualTo(Result.success())

        assertThat(requests.last().header("Range")).isEqualTo("bytes=$MEGABYTE-${audio.size - 1}")
        assertDownloaded()
        assertThat(row.localPath).endsWith(".webm")
    }

    @Test
    fun `a refused YouTube address is replaced instead of giving up on the song`() {
        row = row.copy(sourceUri = "youtube://dQw4w9WgXcQ", provider = "youtube")
        server = { request, _ -> reply(request, 403, "text/plain", Buffer(), 0L) }

        assertThat(run()).isEqualTo(Result.retry())

        verify(exactly = 1) { youTube.askLast("VISIONOS") }
    }

    @Test
    fun `a song YouTube no longer has fails at once`() {
        row = row.copy(sourceUri = "youtube://dQw4w9WgXcQ", provider = "youtube")
        coEvery { youTube.resolveForDownload(any()) } throws YouTubeException(YouTubeProblem.UNAVAILABLE, "Private")

        assertThat(run()).isEqualTo(Result.failure())

        assertFailed(OfflineDownloadError.NOT_FOUND)
    }

    @Test
    fun `a run that got further is followed by new work instead of using up the retries`() {
        runCutShort()

        assertThat(run(runAttempt = 3)).isEqualTo(Result.success())

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.bytesDownloaded).isEqualTo(2L * MEGABYTE)
        coVerify(exactly = 1) { queue.schedulePendingDownloads(any()) }
    }

    @Test
    fun `a download that fails for good after lost connections keeps its part for a retry`() {
        runCutShort()
        server = { _, _ -> throw IOException("no route to host") }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.failure())

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.FAILED.storageValue)
        assertThat(row.errorCode).isEqualTo(OfflineDownloadError.CONNECTION.code)
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())
    }

    @Test
    fun `without internet access an unreachable server is waited for instead of failing the queue`() {
        networkCapabilities = emptySet()
        server = { _, _ -> throw IOException("no route to host") }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.success())

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        // The runs before still count, the wait does not.
        coVerify(exactly = 1) {
            queue.scheduleAfterWait("download", "attempt", "navidrome://track", spentRuns = 3, waits = 1)
        }
    }

    @Test
    fun `a track is downloaded once the connection is back, however often it waited`() {
        networkCapabilities = emptySet()
        server = { _, _ -> throw IOException("no route to host") }
        repeat(12) { assertThat(run()).isEqualTo(Result.success()) }
        assertThat(waits).isEqualTo(12)
        assertThat(spentRuns).isEqualTo(0)

        networkCapabilities = setOf(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        server = { request, _ -> audioReply(request) }

        assertThat(run()).isEqualTo(Result.success())
        assertDownloaded()
    }

    @Test
    fun `runs before a wait still count towards giving up`() {
        spentRuns = 11

        assertThat(run()).isEqualTo(Result.failure())

        assertFailed(OfflineDownloadError.INTERRUPTED)
    }

    @Test
    fun `a server in a network without internet access is downloaded from`() {
        networkCapabilities = emptySet()

        assertThat(run()).isEqualTo(Result.success())

        assertDownloaded()
    }

    @Test
    fun `the login page of a Wi-Fi is not taken for the answer of the server`() {
        runCutShort()
        networkCapabilities = setOf(NetworkCapabilities.NET_CAPABILITY_CAPTIVE_PORTAL)
        server = { request, _ -> reply(request, 200, "text/html", Buffer().writeUtf8("<html/>"), 7L) }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.success())

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())
    }

    @Test
    fun `a download stopped by Android waits with its part and resumes`() {
        stopAfter(MEGABYTE)

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())

        server = { request, _ -> audioReply(request) }
        assertThat(run(runAttempt = 1)).isEqualTo(Result.success())
        assertThat(requests.last().header("Range")).isEqualTo("bytes=$MEGABYTE-")
        assertDownloaded()
    }

    /** Runs the worker until [bytes] arrived, then stops it as Android does at the time limit. */
    private fun stopAfter(bytes: Int) = runBlocking {
        val arrived = CompletableDeferred<Unit>()
        server = { request, call ->
            audioReply(request, failAfter = bytes) {
                arrived.complete(Unit)
                while (!call.isCanceled()) Thread.sleep(5)
                throw IOException("Canceled")
            }
        }
        val run = async(Dispatchers.Default) { worker().doWork() }
        arrived.await()
        run.cancelAndJoin()
    }

    @Test
    fun `a server that can't continue a file sends it from the beginning`() {
        server = { request, _ -> audioReply(request, lastModified = null, failAfter = MEGABYTE) }
        assertThat(run()).isEqualTo(Result.retry())
        assertThat(row.bytesDownloaded).isEqualTo(0L)

        server = { request, _ -> audioReply(request, lastModified = null) }
        run(runAttempt = 1)

        assertThat(requests.last().header("Range")).isNull()
        assertDownloaded()
    }

    @ParameterizedTest
    @ValueSource(strings = ["Fri, 25 Dec 2026 10:00:00 GMT", SERVER_DATE])
    fun `a file that changed on the server starts over, also under its old date`(lastModified: String) {
        runCutShort()
        val changed = Random(8).nextBytes(2 * MEGABYTE)
        server = { request, _ -> audioReply(request, changed, lastModified = lastModified) }

        run(runAttempt = 1)

        assertDownloaded(changed)
    }

    @Test
    fun `another download quality starts over although the server dates both the same`() {
        runCutShort()
        val opus = Random(9).nextBytes(2 * MEGABYTE)
        profile = NavidromeTranscodeProfile(NavidromeStreamFormat.entries.first { it != NavidromeStreamFormat.ORIGINAL }, 128)
        server = { request, _ -> audioReply(request, opus, contentType = "audio/opus") }

        run(runAttempt = 1)

        assertThat(requests.last().header("Range")).isNull()
        assertDownloaded(opus)
        assertThat(row.localPath).endsWith(".opus")
    }

    @Test
    fun `a track that doesn't fit waits without being downloaded or retried`() {
        freeBytes = DownloadStorage.RESERVED_BYTES + MEGABYTE
        var bytesRead = false
        server = { request, _ -> audioReply(request, failAfter = 0) { bytesRead = true } }

        assertThat(run()).isEqualTo(Result.success())

        assertThat(bytesRead).isFalse()
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.errorCode).isEqualTo(OfflineDownloadError.NO_SPACE.code)
        assertThat(row.totalBytes).isEqualTo(audio.size.toLong())
        verify(exactly = 1) { CloudDownloadNotifications.showWaitingForSpace(any()) }
        verify(exactly = 0) { CloudDownloadNotifications.showFailed(any(), any(), any()) }
    }

    @Test
    fun `a disk that fills up during the download keeps the part and waits`() {
        server = { request, _ ->
            audioReply(request, failAfter = MEGABYTE) {
                freeBytes = 0L
                throw IOException("write failed: ENOSPC")
            }
        }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.success())

        assertThat(row.errorCode).isEqualTo(OfflineDownloadError.NO_SPACE.code)
        assertThat(row.bytesDownloaded).isEqualTo(MEGABYTE.toLong())
    }

    @Test
    fun `work that Android starts again while the queue is paused downloads nothing`() {
        isPaused = true

        assertThat(run()).isEqualTo(Result.success())

        assertThat(requests).isEmpty()
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
    }

    @Test
    fun `a download goes to the chosen volume and waits with its part when that is taken out`() {
        val card = DownloadVolume("CARD", "SD card", File(filesDir, "card/cloud_downloads"))
        device.volumes += card
        runBlocking { device.preferences.setVolumeId(card.id) }
        server = { request, _ ->
            audioReply(request, failAfter = MEGABYTE) {
                device.volumes.clear()
                throw IOException("write failed: EIO")
            }
        }

        assertThat(run(runAttempt = 3)).isEqualTo(Result.success())

        assertThat(row.state).isEqualTo(OfflineDownloadStatus.QUEUED.storageValue)
        assertThat(row.errorCode).isEqualTo(OfflineDownloadError.LOCATION_UNAVAILABLE.code)

        device.volumes += card
        server = { request, _ -> audioReply(request) }
        run()

        assertThat(requests.last().header("Range")).isEqualTo("bytes=$MEGABYTE-")
        assertThat(row.state).isEqualTo(OfflineDownloadStatus.COMPLETE.storageValue)
        assertThat(File(row.localPath!!).parentFile).isEqualTo(card.directory)
        assertThat(File(row.localPath!!).readBytes().contentEquals(audio)).isTrue()
    }

    @Test
    fun `a track that always starts over is given up after many stopped runs`() {
        assertThat(run(runAttempt = 11)).isEqualTo(Result.failure())

        assertFailed(OfflineDownloadError.INTERRUPTED)
        assertThat(requests).isEmpty()
    }

    @Test
    fun `an export cut short is repeated from the finished file without downloading again`() {
        run()
        requests.clear()
        coEvery { exports.export("download") } throws CancellationException("stopped") andThen CloudExportResult.EXPORTED

        assertThat(runCatching { run() }.exceptionOrNull()).isInstanceOf(CancellationException::class.java)
        assertThat(run()).isEqualTo(Result.success())

        assertThat(requests).isEmpty()
        assertDownloaded()
    }

    private companion object {
        const val MEGABYTE = 1024 * 1024
        const val SERVER_DATE = "Thu, 24 Dec 2026 10:00:00 GMT"
    }
}
