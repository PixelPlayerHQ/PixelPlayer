package com.pixel.player.data.navidrome

import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongIdUriMapping
import com.pixel.player.data.favorites.mapBackedPrefs
import com.pixel.player.data.navidrome.model.NavidromeAuthMethod
import com.pixel.player.data.navidrome.model.NavidromeCredentials
import com.pixel.player.data.network.navidrome.FakeSubsonicServer
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.failed
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.http
import com.pixel.player.data.network.navidrome.FakeSubsonicServer.Companion.ok
import com.pixel.player.data.network.navidrome.HttpStatusException
import com.pixel.player.data.network.navidrome.NavidromeApiService
import com.pixel.player.data.network.navidrome.OpenSubsonicExtension
import com.pixel.player.data.network.navidrome.ServerCapabilities
import com.pixel.player.data.network.navidrome.SubsonicErrorCode
import com.pixel.player.data.network.navidrome.SubsonicException
import com.pixel.player.data.network.navidrome.endpoint
import com.pixel.player.data.network.navidrome.paramValues
import io.mockk.coEvery
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.json.JSONArray
import org.json.JSONObject
import org.junit.jupiter.api.Test
import java.io.IOException
import java.time.Instant

class NavidromeFavoriteSyncTest {

    private val server = FakeSubsonicServer()
    private var accountKey = "https://music.example|alice"
    private val prefs = mapBackedPrefs(mutableMapOf())

    /** Unified song id -> favourite timestamp. */
    private val localFavorites = LinkedHashMap<Long, Long>()
    private val favoritesDao = mockk<FavoritesDao>(relaxed = true).also { dao ->
        coEvery { dao.getFavoriteSongIdsOnce() } answers { localFavorites.keys.toList() }
        coEvery { dao.applyFavoriteChanges(any(), any()) } answers {
            firstArg<List<FavoritesEntity>>().forEach { localFavorites[it.songId] = it.timestamp }
            secondArg<List<Long>>().forEach { localFavorites.remove(it) }
        }
    }
    private val musicDao = mockk<MusicDao>(relaxed = true).also { dao ->
        coEvery { dao.getNavidromeSongUriMappingsWithUriPrefix(NavidromeSongUri.accountPrefix(ACCOUNT)) } returns listOf(
            SongIdUriMapping(S1, NavidromeSongUri.build(ACCOUNT, "s1")),
            SongIdUriMapping(S2, NavidromeSongUri.build(ACCOUNT, "s2")),
            SongIdUriMapping(S3, NavidromeSongUri.build(ACCOUNT, "s3"))
        )
    }

    private fun api(capabilities: ServerCapabilities? = null) = NavidromeApiService(server.client).apply {
        setCredentials(
            NavidromeCredentials("https://music.example", "alice", "sesame"),
            NavidromeAuthMethod.TOKEN,
            capabilities
        )
    }

    private fun favoriteSync(api: NavidromeApiService = api(), ignoresScanFlag: Boolean = true) = NavidromeFavoriteSync(
        api = api,
        accountId = ACCOUNT,
        musicDao = musicDao,
        favoritesDao = favoritesDao,
        prefs = prefs,
        currentAccountKey = { accountKey },
        isLoggedIn = { true },
        ignoresScanFlag = { ignoresScanFlag }
    )

    private fun starred(vararg songs: Pair<String, String>) = ok {
        val array = JSONArray()
        songs.forEach { (id, at) -> array.put(JSONObject().put("id", id).put("title", id).put("starred", at)) }
        put("starred2", JSONObject().put("song", array))
    }

    private fun idsSentTo(endpoint: String): List<List<String>> =
        server.requestsTo(endpoint).map { it.paramValues("id") }

    @Test
    fun `nothing syncs until the user answers the first-link question`() = runTest {
        localFavorites[S1] = 1L

        assertThat(favoriteSync().sync().isSuccess).isTrue()

        assertThat(server.requests).isEmpty()
        assertThat(localFavorites.keys).containsExactly(S1)
    }

    @Test
    fun `using server stars replaces app likes and keeps the starred time`() = runTest {
        localFavorites[S1] = 1L
        server.on("getStarred2", starred("s2" to "2024-01-02T03:04:05Z"))
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.SERVER)

        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(localFavorites).containsExactly(S2, Instant.parse("2024-01-02T03:04:05Z").toEpochMilli())
        assertThat(server.requests.map { it.endpoint }).containsExactly("getStarred2")
    }

    @Test
    fun `using server stars also covers likes whose songs arrive later but not newer likes`() = runTest {
        val songs = listOf("s1" to S1, "s2" to S2, "s3" to S3)
            .map { (id, songId) -> SongIdUriMapping(songId, NavidromeSongUri.build(ACCOUNT, id)) }
        coEvery { musicDao.getNavidromeSongUriMappingsWithUriPrefix(any()) } returnsMany listOf(songs.take(1), songs)
        localFavorites[S1] = 1L
        localFavorites[S2] = 2L
        server.on("getStarred2", starred())
        server.on("star", ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.SERVER)
        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(localFavorites.keys).containsExactly(S2)

        localFavorites[S3] = 3L
        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(localFavorites.keys).containsExactly(S3)
        assertThat(idsSentTo("star")).containsExactly(listOf("s3"))
    }

    @Test
    fun `keeping app likes stars and unstars the server in one call each`() = runTest {
        localFavorites[S1] = 1L
        localFavorites[S2] = 2L
        server.on("getStarred2", starred("s3" to "2024-01-02T03:04:05Z", "elsewhere" to "2024-01-02T03:04:05Z"))
        server.on("star", ok())
        server.on("unstar", ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.APP)

        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(idsSentTo("star").single()).containsExactly("s1", "s2")
        // A star on a song outside the app's library is left alone.
        assertThat(idsSentTo("unstar")).containsExactly(listOf("s3"))
        assertThat(localFavorites.keys).containsExactly(S1, S2)
    }

    @Test
    fun `merging pushes app likes and pulls server stars without removing anything`() = runTest {
        localFavorites[S1] = 1L
        server.on("getStarred2", starred("s2" to "2024-01-02T03:04:05Z"))
        server.on("star", ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)

        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(idsSentTo("star")).containsExactly(listOf("s1"))
        assertThat(server.requestsTo("unstar")).isEmpty()
        assertThat(localFavorites.keys).containsExactly(S1, S2)
    }

    @Test
    fun `an unreachable server keeps the toggle queued and the next sync pushes it before pulling`() = runTest {
        server.on("getStarred2", starred(), starred("s1" to "2024-01-02T03:04:05Z"))
        server.on("star", http(503), ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()

        localFavorites[S1] = 5L
        sync.engine.pushChange("s1", isFavorite = true)
        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(server.requests.map { it.endpoint })
            .containsExactly("getStarred2", "star", "star", "getStarred2").inOrder()
        assertThat(localFavorites.keys).containsExactly(S1)
        // Flushed: a further sync sends nothing.
        server.requests.clear()
        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(server.requests.map { it.endpoint }).containsExactly("getStarred2")
    }

    @Test
    fun `a toggle the server refuses is dropped and the next sync restores the server state`() = runTest {
        server.on("getStarred2", starred())
        server.on("star", failed(SubsonicErrorCode.NOT_FOUND))
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()

        localFavorites[S1] = 5L
        sync.engine.pushChange("s1", isFavorite = true)
        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(server.requestsTo("star")).hasSize(1)
        assertThat(localFavorites).isEmpty()
    }

    @Test
    fun `the newest toggle of a song replaces its queued one`() = runTest {
        server.on("getStarred2", starred())
        server.on("star", http(503))
        server.on("unstar", http(503), ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()

        sync.engine.pushChange("s1", isFavorite = true)
        sync.engine.pushChange("s1", isFavorite = false)
        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(server.requestsTo("star")).hasSize(1)
        assertThat(idsSentTo("unstar")).containsExactly(listOf("s1"), listOf("s1"))
        assertThat(localFavorites).isEmpty()
    }

    @Test
    fun `an unlike on the server counts although the sync that sent the like broke off`() = runTest {
        server.on("getStarred2", starred(), http(503), starred())
        server.on("star", http(503), ok())
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()
        localFavorites[S1] = 5L
        sync.engine.pushChange("s1", isFavorite = true)

        // Sends the queued like, then can't read the stars. The song is unstarred on the server after that.
        assertThat(sync.sync().isFailure).isTrue()
        assertThat(sync.sync().isSuccess).isTrue()

        assertThat(server.requestsTo("star")).hasSize(2)
        assertThat(localFavorites).isEmpty()
    }

    private fun scanStatus(scanning: Boolean, lastScan: String) = ok {
        put("scanStatus", JSONObject().put("scanning", scanning).put("lastScan", lastScan))
    }

    @Test
    fun `a like whose song a scan hides from the stars stays`() = runTest {
        val before = scanStatus(false, "2026-01-01T00:00:00Z")
        val during = scanStatus(true, "2026-01-01T00:00:00Z")
        val after = scanStatus(false, "2026-01-02T00:00:00Z")
        server.on("getScanStatus", before, before, before, during, after)
        server.on("getStarred2", starred("s1" to "2024-01-02T03:04:05Z"), starred(), starred("s1" to "2024-01-02T03:04:05Z"))
        val sync = favoriteSync(ignoresScanFlag = false)
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(localFavorites.keys).containsExactly(S1)

        // The scan starts after the server said it was idle.
        assertThat(sync.sync().isFailure).isTrue()
        assertThat(localFavorites.keys).containsExactly(S1)

        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(localFavorites.keys).containsExactly(S1)
        assertThat(server.requestsTo("star")).isEmpty()
    }

    @Test
    fun `turning sync off drops queued toggles`() = runTest {
        server.on("getStarred2", starred())
        server.on("star", http(503))
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.MERGE)
        assertThat(sync.sync().isSuccess).isTrue()
        sync.engine.pushChange("s1", isFavorite = true)

        sync.setChoice(NavidromeFavoriteSyncChoice.OFF)
        server.requests.clear()
        sync.engine.pushChange("s2", isFavorite = true)

        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(server.requests).isEmpty()
        assertThat(sync.state.value.isEnabled).isFalse()
    }

    @Test
    fun `the choice belongs to one server account`() = runTest {
        val sync = favoriteSync()
        sync.setChoice(NavidromeFavoriteSyncChoice.APP)

        accountKey = "https://other.example|alice"
        sync.onAccountChanged()

        assertThat(sync.state.value.needsChoice).isTrue()
        localFavorites[S1] = 1L
        assertThat(sync.sync().isSuccess).isTrue()
        assertThat(server.requests).isEmpty()
    }

    @Test
    fun `the first-link preview counts what each side has`() = runTest {
        localFavorites[S1] = 1L
        localFavorites[S2] = 2L
        server.on("getStarred2", starred("s2" to "2024-01-02T03:04:05Z", "s3" to "2024-01-02T03:04:05Z"))

        val preview = favoriteSync().previewFirstLink().getOrThrow()

        assertThat(preview).isEqualTo(NavidromeFavoriteLinkPreview(appOnly = 1, serverOnly = 1, both = 1))
    }

    @Test
    fun `a refused batch is retried per id so only the refused song is dropped`() = runTest {
        server.on("star", failed(SubsonicErrorCode.NOT_FOUND), ok(), failed(SubsonicErrorCode.NOT_FOUND), ok())

        val outcome = SubsonicFavoriteRemote(api(), { true }).setFavorite(listOf("a", "b", "c"), favorite = true) { true }

        assertThat(outcome.applied).containsExactly("a", "c")
        assertThat(outcome.refused).containsExactly("b")
        assertThat(outcome.retry).isEmpty()
        assertThat(idsSentTo("star"))
            .containsExactly(listOf("a", "b", "c"), listOf("a"), listOf("b"), listOf("c")).inOrder()
    }

    @Test
    fun `GET servers get batches of 100 ids and formPost servers one large batch`() = runTest {
        server.on("star", ok())
        val ids = (1..250).map { "song-$it" }

        SubsonicFavoriteRemote(api(), { true }).setFavorite(ids, favorite = true) { true }
        assertThat(idsSentTo("star").map { it.size }).containsExactly(100, 100, 50).inOrder()

        server.requests.clear()
        val formPost = ServerCapabilities(
            openSubsonic = true,
            type = "navidrome",
            extensions = mapOf(OpenSubsonicExtension.FORM_POST to listOf(1))
        )
        SubsonicFavoriteRemote(api(formPost), { true }).setFavorite(ids, favorite = true) { true }
        assertThat(server.requests.single().method).isEqualTo("POST")
        assertThat(idsSentTo("star").single()).isEqualTo(ids)
    }

    @Test
    fun `a network failure stops the push and keeps every remaining id queued`() = runTest {
        server.on("unstar", http(500))
        val ids = (1..250).map { "song-$it" }

        val outcome = SubsonicFavoriteRemote(api(), { true }).setFavorite(ids, favorite = false) { true }

        assertThat(server.requests).hasSize(1)
        assertThat(outcome.retry).containsExactlyElementsIn(ids)
        assertThat(outcome.applied).isEmpty()
        assertThat(outcome.refused).isEmpty()
    }

    @Test
    fun `only Subsonic refusals of the request itself are final`() {
        assertThat(isRetryableFavoriteFailure(SubsonicException(SubsonicErrorCode.NOT_FOUND, "gone"))).isFalse()
        assertThat(isRetryableFavoriteFailure(SubsonicException(SubsonicErrorCode.NOT_AUTHORIZED, "no"))).isFalse()
        assertThat(isRetryableFavoriteFailure(SubsonicException(SubsonicErrorCode.GENERIC, "x"))).isFalse()
        assertThat(isRetryableFavoriteFailure(SubsonicException(SubsonicErrorCode.WRONG_CREDENTIALS, "x"))).isTrue()
        assertThat(isRetryableFavoriteFailure(SubsonicException(SubsonicErrorCode.INVALID_API_KEY, "x"))).isTrue()
        assertThat(isRetryableFavoriteFailure(HttpStatusException(503))).isTrue()
        assertThat(isRetryableFavoriteFailure(IOException("offline"))).isTrue()
    }

    @Test
    fun `keeping app likes is unavailable when the app has no likes for the server's songs`() {
        val noAppLikes = NavidromeFavoriteLinkPreview(appOnly = 0, serverOnly = 40, both = 0)

        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.APP, noAppLikes))
            .isEqualTo(FavoriteLinkUnavailableReason.NO_APP_LIKES)
        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.SERVER, noAppLikes)).isNull()
        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.MERGE, noAppLikes)).isNull()
        // A song liked on both sides counts as an app like.
        assertThat(
            firstLinkUnavailableReason(
                NavidromeFavoriteSyncChoice.APP,
                NavidromeFavoriteLinkPreview(appOnly = 0, serverOnly = 40, both = 1)
            )
        ).isNull()
    }

    @Test
    fun `options that can remove anything wait for known counts while merge never does`() {
        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.APP, null))
            .isEqualTo(FavoriteLinkUnavailableReason.COUNTS_UNKNOWN)
        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.SERVER, null))
            .isEqualTo(FavoriteLinkUnavailableReason.COUNTS_UNKNOWN)
        assertThat(firstLinkUnavailableReason(NavidromeFavoriteSyncChoice.MERGE, null)).isNull()
    }

    @Test
    fun `confirmation states how many likes or stars a choice removes and where`() {
        val preview = NavidromeFavoriteLinkPreview(appOnly = 3, serverOnly = 7, both = 2)

        assertThat(firstLinkRemoval(NavidromeFavoriteSyncChoice.SERVER, preview))
            .isEqualTo(FavoriteLinkRemoval(3, FavoriteLinkRemovalSide.APP))
        assertThat(firstLinkRemoval(NavidromeFavoriteSyncChoice.APP, preview))
            .isEqualTo(FavoriteLinkRemoval(7, FavoriteLinkRemovalSide.SERVER))
        assertThat(firstLinkRemoval(NavidromeFavoriteSyncChoice.MERGE, preview)).isNull()
    }

    @Test
    fun `choices that remove nothing need no confirmation`() {
        val inAgreement = NavidromeFavoriteLinkPreview(appOnly = 0, serverOnly = 0, both = 5)
        assertThat(firstLinkRemoval(NavidromeFavoriteSyncChoice.SERVER, inAgreement)).isNull()
        assertThat(firstLinkRemoval(NavidromeFavoriteSyncChoice.APP, inAgreement)).isNull()
        // Using server stars only adds when every app like is starred.
        assertThat(
            firstLinkRemoval(
                NavidromeFavoriteSyncChoice.SERVER,
                NavidromeFavoriteLinkPreview(appOnly = 0, serverOnly = 9, both = 1)
            )
        ).isNull()
    }

    private companion object {
        const val S1 = -1L
        const val S2 = -2L
        const val S3 = -3L
        const val ACCOUNT = "0123456789abcdef"
    }
}
