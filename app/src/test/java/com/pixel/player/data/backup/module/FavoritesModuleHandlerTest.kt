package com.pixel.player.data.backup.module

import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesModuleHandlerTest {

    @TempDir
    lateinit var tempDir: File

    private val favoritesDao: FavoritesDao = mockk(relaxed = true)
    private val musicDao: MusicDao = mockk(relaxed = true)
    private val pendingStore by lazy {
        PendingRestoreStore(mockk { every { filesDir } returns tempDir })
    }
    private val handler by lazy {
        FavoritesModuleHandler(
            favoritesDao = favoritesDao,
            songResolver = BackupSongResolver(musicDao),
            pendingStore = pendingStore,
            gson = GsonBuilder().serializeNulls().create()
        )
    }

    private fun summary(id: Long, title: String, artist: String = "Artist", album: String = "Album") =
        SongSummary(id, title, artist, album, 200_000)

    private fun favorite(songId: Long) =
        FavoritesEntity(songId = songId, isFavorite = true, timestamp = 1_700_000_000_000L)

    private val songPayload = """
        [
          {"songId": 123, "isFavorite": true, "timestamp": 1700000000000,
           "metadata": {"title": "Song", "artist": "Artist", "album": "Album", "duration": 200000}}
        ]
    """.trimIndent()

    @BeforeEach
    fun setUp() {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns emptyList()
        coEvery { musicDao.getAllLocalSongSummaries() } returns emptyList()
    }

    @Test
    fun `export uses stable canonical field names and includes song metadata`() = runTest {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(favorite(123L))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(123L, "Song"))

        val payload = handler.export()

        assertTrue(payload.contains("\"songId\""))
        assertTrue(payload.contains("\"isFavorite\""))
        assertTrue(payload.contains("\"timestamp\""))
        assertTrue(payload.contains("\"title\":\"Song\""))
        assertFalse(payload.contains("\"song_id\""))
    }

    @Test
    fun `restore resolves favorite from another device by metadata`() = runTest {
        // The backup was made where the song had id 123; here it is id 999.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Song"))

        handler.restore(songPayload)

        coVerify(exactly = 1) { favoritesDao.replaceAll(listOf(favorite(999L))) }
    }

    @Test
    fun `restore keeps existing favorites when none of the entries resolve`() = runTest {
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Other"))

        handler.restore(songPayload)

        coVerify(exactly = 0) { favoritesDao.replaceAll(any()) }
    }

    @Test
    fun `restore does not keep a reused id that now names a different song`() = runTest {
        // Id 123 exists here but is a different song; the metadata match is id 999.
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(
            summary(123L, "Different"),
            summary(999L, "Song")
        )

        handler.restore(songPayload)

        coVerify(exactly = 1) { favoritesDao.replaceAll(listOf(favorite(999L))) }
    }

    @Test
    fun `restore accepts legacy snake case payload when the song exists locally`() = runTest {
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(123L, "Song"))
        val payload = """
            [
              {"song_id": 123, "is_favorite": true, "added_at": 1700000000000}
            ]
        """.trimIndent()

        handler.restore(payload)

        coVerify(exactly = 1) { favoritesDao.replaceAll(listOf(favorite(123L))) }
    }

    @Test
    fun `legacy entries whose id is missing from the library wait for it`() = runTest {
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Other"))

        handler.restore("""[{"song_id": 123, "is_favorite": true, "added_at": 1700000000000}]""")
        coVerify(exactly = 0) { favoritesDao.replaceAll(any()) }

        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Other"), summary(123L, "Song"))
        handler.applyPending(pendingStore)

        coVerify(exactly = 1) { favoritesDao.insertAll(listOf(favorite(123L))) }
        assertTrue(pendingStore.waitingFor(BackupSection.FAVORITES).isEmpty())
    }

    @Test
    fun `a favorite found later does not replace the one the user set meanwhile`() = runTest {
        handler.restore(songPayload)
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(favorite(999L).copy(timestamp = 5L))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Song"))

        handler.applyPending(pendingStore)

        coVerify(exactly = 1) { favoritesDao.insertAll(emptyList()) }
        coVerify(exactly = 0) { favoritesDao.replaceAll(any()) }
    }

    @Test
    fun `cloud favorites are restored by id before their server is signed in`() = runTest {
        val payload = """
            [
              {"songId": -9000000000001, "isFavorite": true, "timestamp": 1700000000000},
              {"songId": -12000000000002, "isFavorite": true, "timestamp": 1700000000000}
            ]
        """.trimIndent()

        handler.restore(payload)

        coVerify(exactly = 1) {
            favoritesDao.replaceAll(listOf(favorite(-9_000_000_000_001L), favorite(-12_000_000_000_002L)))
        }
    }

    @Test
    fun `cloud favorites do not replace local ones while no local entry resolves`() = runTest {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(favorite(555L))
        val payload = """
            [
              {"songId": 123, "isFavorite": true, "timestamp": 1700000000000,
               "metadata": {"title": "Song", "artist": "Artist", "album": "Album", "duration": 200000}},
              {"songId": -9000000000001, "isFavorite": true, "timestamp": 1700000000000}
            ]
        """.trimIndent()

        handler.restore(payload)

        coVerify(exactly = 1) {
            favoritesDao.replaceAll(listOf(favorite(-9_000_000_000_001L), favorite(555L)))
        }
        assertTrue(pendingStore.waitingFor(BackupSection.FAVORITES).isNotEmpty())
    }

    @Test
    fun `restore keeps current cloud favorites so server stars are not removed`() = runTest {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(favorite(-9_000_000_000_005L), favorite(555L))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Song"))

        handler.restore(songPayload)

        coVerify(exactly = 1) {
            favoritesDao.replaceAll(listOf(favorite(999L), favorite(-9_000_000_000_005L)))
        }
    }

    @Test
    fun `restore defaults omitted isFavorite to true and timestamp to positive epoch`() = runTest {
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(123L, "Song"))
        val minimalPayload = """[{"songId": 123}]"""

        handler.restore(minimalPayload)

        coVerify(exactly = 1) {
            favoritesDao.replaceAll(
                match { list ->
                    list.size == 1 &&
                        list[0].songId == 123L &&
                        list[0].isFavorite &&
                        list[0].timestamp > 0L
                }
            )
        }
    }

    @Test
    fun `the order of the liked songs comes back on another device`() = runTest {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(
            favorite(1L).copy(customPosition = 2),
            favorite(2L).copy(customPosition = 1),
            favorite(3L).copy(isFavorite = false, customPosition = 3)
        )
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(1L, "One"), summary(2L, "Two"), summary(3L, "Three"))
        val payload = handler.export()

        coEvery { favoritesDao.getAllFavoritesOnce() } returns emptyList()
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(41L, "One"), summary(42L, "Two"), summary(43L, "Three"))
        handler.restore(payload)

        coVerify(exactly = 1) {
            favoritesDao.replaceAll(
                listOf(favorite(41L).copy(customPosition = 2), favorite(42L).copy(customPosition = 1))
            )
        }
    }

    @Test
    fun `a backup from before the custom order leaves liked songs in their place`() = runTest {
        coEvery { favoritesDao.getAllFavoritesOnce() } returns listOf(favorite(123L).copy(customPosition = 7))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(123L, "Song"))

        handler.restore(songPayload)

        coVerify(exactly = 1) { favoritesDao.replaceAll(listOf(favorite(123L).copy(customPosition = 7))) }
    }

    @Test
    fun `a favorite found later takes its place, also when it was unliked before`() = runTest {
        handler.restore(songPayload.replace("\"isFavorite\": true", "\"isFavorite\": true, \"customPosition\": 4"))
        coEvery { favoritesDao.getAllFavoritesOnce() } returns
            listOf(favorite(999L).copy(isFavorite = false, customPosition = 9))
        coEvery { musicDao.getAllLocalSongSummaries() } returns listOf(summary(999L, "Song"))

        handler.applyPending(pendingStore)

        coVerify(exactly = 1) { favoritesDao.insertAll(listOf(favorite(999L).copy(customPosition = 4))) }
    }
}
