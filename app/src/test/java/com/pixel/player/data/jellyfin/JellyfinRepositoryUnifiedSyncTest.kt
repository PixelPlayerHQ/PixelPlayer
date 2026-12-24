package com.pixel.player.data.jellyfin

import android.content.Context
import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.JellyfinDao
import com.pixel.player.data.database.JellyfinSongEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SourceType
import com.pixel.player.data.network.jellyfin.JellyfinApiService
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stream.CloudArtistCredit
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class JellyfinRepositoryUnifiedSyncTest {

    private val jellyfinDao: JellyfinDao = mockk()
    private val musicDao: MusicDao = mockk()
    private val favoritesDao: FavoritesDao = mockk(relaxed = true)
    private val userPreferencesRepository: UserPreferencesRepository = mockk(relaxed = true)
    private val syncedSongs = slot<List<SongEntity>>()
    private val syncedArtists = slot<List<ArtistEntity>>()
    private val groupByAlbumArtist = MutableStateFlow(true)
    private val artistDelimiters = MutableStateFlow(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
    private val crossRefs = slot<List<SongArtistCrossRef>>()

    @TempDir
    lateinit var creditsDir: File
    private val artistCredits by lazy { JellyfinArtistCreditsStore(File(creditsDir, "credits.json")) }
    private val api: JellyfinApiService = mockk(relaxed = true)

    @Volatile
    private var unifiedSongCount = 0

    // The encrypted preferences are unavailable on the JVM, so the repository falls back to
    // plain ones; an in-memory map stands in for them.
    private val prefs = InMemorySharedPreferences().apply {
        edit()
            .putString("server_url", "https://jf.example")
            .putString("username", "alice")
            .putString("access_token", "token")
            .putString("user_id", "user-1")
            .apply()
    }

    private fun repository(): JellyfinRepository {
        every { userPreferencesRepository.groupByAlbumArtistFlow } returns groupByAlbumArtist
        userPreferencesRepository.stubDefaultArtistParsing()
        every { userPreferencesRepository.artistDelimitersFlow } returns artistDelimiters
        every { userPreferencesRepository.jellyfinSyncFavoritesFlow } returns flowOf(false)
        coEvery { favoritesDao.getFavoriteSongIdsOnce() } returns emptyList()
        coEvery { musicDao.getAllJellyfinSongs() } returns emptyList()
        coEvery { jellyfinDao.getAllDistinctJellyfinIds() } returns emptyList()
        coEvery { jellyfinDao.hasSongsOutsideLibrary(any()) } returns true
        coEvery { musicDao.getJellyfinSongCount() } answers { unifiedSongCount }
        coEvery {
            musicDao.incrementalSyncMusicData(
                capture(syncedSongs), any(), capture(syncedArtists), capture(crossRefs), any()
            )
        } answers { unifiedSongCount = syncedSongs.captured.size }
        return JellyfinRepository(
            api = api,
            dao = jellyfinDao,
            musicDao = musicDao,
            favoritesDao = favoritesDao,
            playlistPreferencesRepository = mockk(relaxed = true) {
                every { userPlaylistsFlow } returns flowOf(emptyList())
            },
            userPreferencesRepository = userPreferencesRepository,
            artistCreditsStore = artistCredits,
            playlistWriteBack = idleJellyfinPlaylistWriteBack(),
            libraryStaging = mockk(relaxed = true),
            accountCleanup = { mockk(relaxed = true) },
            workManager = { mockk(relaxed = true) },
            context = mockk<Context>(relaxed = true) {
                every { getSharedPreferences(any(), any()) } returns prefs
            }
        )
    }

    private fun cachedSong(jellyfinId: String, title: String, track: Int, disc: Int) =
        JellyfinSongEntity(
            id = "__library___$jellyfinId",
            jellyfinId = jellyfinId,
            playlistId = "__library__",
            title = title,
            artist = "Original Broadway Cast",
            artistId = null,
            albumArtist = "Lin-Manuel Miranda",
            album = "Hamilton",
            albumId = "album-hamilton",
            duration = 180_000L,
            trackNumber = track,
            discNumber = disc,
            year = 2015,
            genre = "Musical",
            bitRate = 320,
            mimeType = "audio/flac",
            path = "/music/Hamilton/$jellyfinId.flac",
            dateAdded = 1_700_000_000_000L
        )

    @Test
    fun `unified library sync keeps disc numbers of multi disc albums`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1),
            cachedSong("d2t1", "What'd I Miss", track = 1, disc = 2),
            cachedSong("d1t2", "Aaron Burr, Sir", track = 2, disc = 1),
            cachedSong("d2t2", "Cabinet Battle #1", track = 2, disc = 2)
        )

        repository().syncUnifiedLibrarySongsFromJellyfinIfChanged()

        val discAndTrackByTitle = syncedSongs.captured.associate {
            it.title to (it.discNumber to it.trackNumber)
        }
        assertThat(discAndTrackByTitle).containsExactly(
            "Alexander Hamilton", 1 to 1,
            "What'd I Miss", 2 to 1,
            "Aaron Burr, Sir", 1 to 2,
            "Cabinet Battle #1", 2 to 2
        )
        assertThat(syncedSongs.captured.map { it.sourceType }.distinct())
            .containsExactly(SourceType.JELLYFIN)
    }

    @Test
    fun `unified library sync stores no disc when the server reports none`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("single", "Single", track = 1, disc = 0)
        )

        repository().syncUnifiedLibrarySongsFromJellyfinIfChanged()

        assertThat(syncedSongs.captured.single().discNumber).isNull()
    }

    @Test
    fun `unified library sync groups word-delimited album artists and protects band names`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("s1", "Collab", track = 1, disc = 1).copy(
                artist = "1tbsp feat. Beaks",
                albumArtist = "1tbsp feat. Beaks"
            ),
            cachedSong("s2", "Thunderstruck", track = 2, disc = 1).copy(
                artist = "AC/DC",
                albumArtist = "AC/DC"
            ),
            cachedSong("s3", "September", track = 3, disc = 1).copy(
                artist = "Earth, Wind & Fire",
                albumArtist = "Earth, Wind & Fire"
            )
        )

        repository().syncUnifiedLibrarySongsFromJellyfinIfChanged()

        val artistNames = syncedArtists.captured.map { it.name }
        assertThat(artistNames).containsAtLeast("1tbsp", "Beaks", "AC/DC", "Earth, Wind & Fire")
        assertThat(artistNames).doesNotContain("1tbsp feat. Beaks")
        assertThat(artistNames).doesNotContain("AC")
        assertThat(artistNames).doesNotContain("Earth")
    }

    @Test
    fun `startup rebuild is skipped while nothing it reads has changed`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1)
        )
        val repository = repository()

        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        coVerify(exactly = 1) { jellyfinDao.getDistinctJellyfinSongs(any()) }
        coVerify(exactly = 1) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `startup rebuild runs after a playlist sync changed the cached songs`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1)
        )
        coEvery { jellyfinDao.replacePlaylistSongs(any(), any()) } just Runs
        coEvery { jellyfinDao.getPlaylistById(any()) } returns null
        coEvery { api.getPlaylistItems("playlist") } returns Result.success(emptyList())
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        // A playlist sync writes the cache without rebuilding the unified library itself.
        repository.syncPlaylistSongs("playlist")
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `startup rebuild waits for a cache write under way instead of reading the old rows`() = runTest {
        val oldRows = listOf(cachedSong("d1t1", "Old title", track = 1, disc = 1))
        val newRows = listOf(cachedSong("d1t1", "New title", track = 1, disc = 1))
        var cachedRows = oldRows
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } answers { cachedRows }
        val writeStarted = CompletableDeferred<Unit>()
        val finishWrite = CompletableDeferred<Unit>()
        coEvery { jellyfinDao.replacePlaylistSongs(any(), any()) } coAnswers {
            writeStarted.complete(Unit)
            finishWrite.await()
            cachedRows = newRows
        }
        coEvery { jellyfinDao.getPlaylistById(any()) } returns null
        coEvery { api.getPlaylistItems("playlist") } returns Result.success(emptyList())
        val repository = repository()

        // e.g. a dashboard playlist sync, held between its revision bump and its write
        val write = launch(Dispatchers.Default) { repository.syncPlaylistSongs("playlist") }
        writeStarted.await()
        val startupRebuild = launch(Dispatchers.Default) {
            repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
        }
        withContext(Dispatchers.Default) { delay(200) }
        coVerify(exactly = 0) { jellyfinDao.getDistinctJellyfinSongs(any()) }

        finishWrite.complete(Unit)
        write.join()
        startupRebuild.join()

        assertThat(syncedSongs.captured.single().title).isEqualTo("New title")
        // The saved state describes the rows it read, so the next startup can skip.
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
        coVerify(exactly = 1) { jellyfinDao.getDistinctJellyfinSongs(any()) }
    }

    @Test
    fun `startup rebuild runs when the album artist grouping changed`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1)
        )
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        groupByAlbumArtist.value = false
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `startup rebuild runs when the artist delimiters changed`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1)
        )
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        artistDelimiters.value = listOf(";")
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `artists split like local tags, so unspaced band names stay whole`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("acdc", "Thunderstruck", track = 1, disc = 1).copy(artist = "AC/DC", albumArtist = "AC/DC"),
            cachedSong("duet", "Duet", track = 2, disc = 1).copy(artist = "Alice / Bob", albumArtist = null)
        )
        artistDelimiters.value = listOf("/", ",", "&")

        repository().syncUnifiedLibrarySongsFromJellyfinIfChanged()

        assertThat(artistNamesOf("acdc")).containsExactly("AC/DC")
        assertThat(artistNamesOf("duet")).containsExactly("Alice", "Bob").inOrder()
    }

    @Test
    fun `the server's own artist list wins over its joined credit`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("song", "Song", track = 1, disc = 1)
                .copy(artist = "Tyler, The Creator, Kali Uchis", albumArtist = "Tyler, The Creator")
        )
        // Commas don't split here, so only the server's list tells the two artists apart.
        artistDelimiters.value = listOf(";")
        artistCredits.write(
            mapOf("song" to CloudArtistCredit(artists = listOf("Tyler, The Creator", "Kali Uchis")))
        )

        repository().syncUnifiedLibrarySongsFromJellyfinIfChanged()

        assertThat(artistNamesOf("song")).containsExactly("Tyler, The Creator", "Kali Uchis").inOrder()
        val song = syncedSongs.captured.single()
        assertThat(syncedArtists.captured.single { it.id == song.albumArtistId }.name).isEqualTo("Tyler, The Creator")
    }

    private fun artistNamesOf(jellyfinId: String): List<String> {
        val song = syncedSongs.captured.single { it.contentUriString == "jellyfin://$jellyfinId" }
        val artistNames = syncedArtists.captured.associate { it.id to it.name }
        return crossRefs.captured.filter { it.songId == song.id }.map { artistNames.getValue(it.artistId) }
    }

    @Test
    fun `startup rebuild runs when Jellyfin songs left the unified library`() = runTest {
        coEvery { jellyfinDao.getDistinctJellyfinSongs(any()) } returns listOf(
            cachedSong("d1t1", "Alexander Hamilton", track = 1, disc = 1)
        )
        val repository = repository()
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        unifiedSongCount = 0
        repository.syncUnifiedLibrarySongsFromJellyfinIfChanged()

        coVerify(exactly = 2) { musicDao.incrementalSyncMusicData(any(), any(), any(), any(), any()) }
    }

    private class InMemorySharedPreferences : SharedPreferences {
        private val values = mutableMapOf<String, Any?>()

        override fun getAll(): Map<String, *> = values.toMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as String? ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: Set<String>?): Set<String>? =
            values[key] as Set<String>? ?: defValues
        override fun getInt(key: String, defValue: Int): Int = values[key] as Int? ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as Long? ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as Float? ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean =
            values[key] as Boolean? ?: defValue
        override fun contains(key: String): Boolean = key in values
        override fun registerOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(
            listener: SharedPreferences.OnSharedPreferenceChangeListener
        ) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val changes = mutableMapOf<String, Any?>()
            private var clear = false

            override fun putString(key: String, value: String?) = apply { changes[key] = value }
            override fun putStringSet(key: String, values: Set<String>?) = apply { changes[key] = values }
            override fun putInt(key: String, value: Int) = apply { changes[key] = value }
            override fun putLong(key: String, value: Long) = apply { changes[key] = value }
            override fun putFloat(key: String, value: Float) = apply { changes[key] = value }
            override fun putBoolean(key: String, value: Boolean) = apply { changes[key] = value }
            override fun remove(key: String) = apply { changes[key] = null }
            override fun clear() = apply { clear = true }
            override fun commit(): Boolean {
                apply()
                return true
            }
            override fun apply() {
                if (clear) values.clear()
                changes.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
            }
        }
    }
}
