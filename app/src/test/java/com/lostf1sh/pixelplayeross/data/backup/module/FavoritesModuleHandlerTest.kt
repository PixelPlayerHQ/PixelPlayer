package com.lostf1sh.pixelplayeross.data.backup.module

import com.google.gson.GsonBuilder
import com.lostf1sh.pixelplayeross.data.database.FavoritesDao
import com.lostf1sh.pixelplayeross.data.database.FavoritesEntity
import com.lostf1sh.pixelplayeross.data.database.MusicDao
import com.lostf1sh.pixelplayeross.data.database.SongEntity
import com.lostf1sh.pixelplayeross.data.database.SongSummary
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

@OptIn(ExperimentalCoroutinesApi::class)
class FavoritesModuleHandlerTest {

    private val favoritesDao: FavoritesDao = mockk(relaxed = true)
    private val musicDao: MusicDao = mockk(relaxed = true)
    private val handler = FavoritesModuleHandler(
        favoritesDao = favoritesDao,
        songResolver = BackupSongResolver(musicDao),
        gson = GsonBuilder().serializeNulls().create()
    )

    private fun summary(id: Long, title: String, artist: String = "Artist", album: String = "Album") =
        SongSummary(id, title, artist, album, 200_000)

    private fun cloudSong(id: Long) = SongEntity(
        id = id, title = "Cloud", artistName = "Artist", artistId = 1, albumName = "Album", albumId = 1,
        contentUriString = "navidrome://$id", albumArtUriString = null, duration = 200_000, genre = null,
        filePath = "", parentDirectoryPath = ""
    )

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
        coEvery { musicDao.getSongsByIdsListSimple(any()) } returns emptyList()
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
    fun `restore drops legacy entries whose id does not exist locally`() = runTest {
        val payload = """
            [
              {"song_id": 123, "is_favorite": true, "added_at": 1700000000000}
            ]
        """.trimIndent()

        handler.restore(payload)

        coVerify(exactly = 0) { favoritesDao.replaceAll(any()) }
    }

    @Test
    fun `restore keeps cloud favorites in the library by id and drops missing ones`() = runTest {
        coEvery { musicDao.getSongsByIdsListSimple(any()) } returns listOf(cloudSong(-9_000_000_000_001L))
        val payload = """
            [
              {"songId": -9000000000001, "isFavorite": true, "timestamp": 1700000000000},
              {"songId": -9000000000002, "isFavorite": true, "timestamp": 1700000000000}
            ]
        """.trimIndent()

        handler.restore(payload)

        coVerify(exactly = 1) { favoritesDao.replaceAll(listOf(favorite(-9_000_000_000_001L))) }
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
}
