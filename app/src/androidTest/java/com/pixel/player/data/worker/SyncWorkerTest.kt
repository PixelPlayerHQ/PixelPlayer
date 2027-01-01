package com.pixel.player.data.worker

import android.Manifest
import android.content.Context
import android.database.MatrixCursor
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.concurrent.futures.ResolvableFuture
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters
import androidx.work.testing.TestListenableWorkerBuilder
import androidx.work.workDataOf
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.SourceType
import com.pixel.player.data.diagnostics.PerformanceMetrics
import com.pixel.player.data.preferences.ArtistSettings
import com.pixel.player.data.preferences.LocalAlbumGroupingSettings
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.service.PlaybackActivityTracker
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.localSongStoreOf
import com.pixel.player.data.youtube.youTubeAlbumsOf
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.utils.LocalArtworkUri
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class SyncWorkerTest {

    @get:Rule
    val mediaReadPermissionRule: GrantPermissionRule = GrantPermissionRule.grant(
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            Manifest.permission.READ_MEDIA_AUDIO
        } else {
            Manifest.permission.READ_EXTERNAL_STORAGE
        }
    )

    private lateinit var context: Context
    private lateinit var database: PixelPlayerDatabase
    private lateinit var musicDao: MusicDao
    private lateinit var mockContentResolver: android.content.ContentResolver


    class TestSyncWorkerFactory(
        private val database: PixelPlayerDatabase,
        private val preferences: UserPreferencesRepository = createTestPreferencesRepository(),
        private val tracker: LocalLibraryChangeTracker = LocalLibraryChangeTracker()
    ) : WorkerFactory() {
        override fun createWorker(
            appContext: Context,
            workerClassName: String,
            workerParameters: WorkerParameters
        ): ListenableWorker? {
            return if (workerClassName == SyncWorker::class.java.name) {
                SyncWorker(
                    appContext = appContext,
                    workerParams = workerParameters,
                    musicDao = database.musicDao(),
                    userPreferencesRepository = preferences,
                    lyricsRepository = mockk(relaxed = true),
                    cloudSyncCoordinator = mockk(relaxed = true),
                    artistImageRepository = mockk(relaxed = true),
                    localLibraryChangeTracker = tracker,
                    localSongStore = localSongStoreOf(database),
                    songIdMoves = SongIdMoves(
                        context = appContext,
                        database = database,
                        userPreferencesRepository = preferences,
                        mixPreferences = { mockk(relaxed = true) },
                        playbackStatsRepository = { mockk(relaxed = true) }
                    ),
                    mixPreferences = { mockk(relaxed = true) },
                    colorSchemeProcessor = { mockk(relaxed = true) },
                    transferredLibrary = { mockk(relaxed = true) },
                    cueFoldersPreferences = mockk(relaxed = true),
                    cueLibraryScanner = com.pixel.player.data.cue.CueLibraryScanner(appContext)
                )
            } else {
                null
            }
        }
    }


    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        musicDao = database.musicDao()
        mockContentResolver = mockk()
    }

    @After
    @Throws(IOException::class)
    fun tearDown() {
        PlaybackActivityTracker.setPlaybackActive(false)
        database.close()
    }

    private fun createMockSongCursor(): MatrixCursor {
        val cursor = MatrixCursor(arrayOf(
            MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ARTIST_ID, MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ALBUM_ARTIST, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.MIME_TYPE, MediaStore.Audio.Media.TRACK, MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.DATE_ADDED, MediaStore.Audio.Media.DATE_MODIFIED
        ))
        cursor.addRow(arrayOf<Any?>(1L, "Test Song 1", "Test Artist 1", 101L, "Test Album 1", 201L, null, 180000L, "/sdcard/Music/song1.mp3", "audio/mpeg", 1, 2024, 100L, 101L))
        cursor.addRow(arrayOf<Any?>(2L, "Test Song 2", "Test Artist 2", 102L, "Test Album 2", 202L, null, 240000L, "/sdcard/Music/song2.mp3", "audio/mpeg", 2, 2024, 100L, 101L))
        return cursor
    }

    private fun createMockAlbumCursor(): MatrixCursor {
        val cursor = MatrixCursor(arrayOf(
            MediaStore.Audio.Albums._ID, MediaStore.Audio.Albums.ALBUM, MediaStore.Audio.Albums.ARTIST
        ))
        cursor.addRow(arrayOf<Any>(201L, "Test Album 1", "Test Artist 1"))
        cursor.addRow(arrayOf<Any>(202L, "Test Album 2", "Test Artist 2"))
        return cursor
    }

    private fun createMockArtistCursor(): MatrixCursor {
         val cursor = MatrixCursor(arrayOf(
            MediaStore.Audio.Artists._ID, MediaStore.Audio.Artists.ARTIST
        ))
        cursor.addRow(arrayOf<Any>(101L, "Test Artist 1"))
        cursor.addRow(arrayOf<Any>(102L, "Test Artist 2"))
        return cursor
    }

    private fun createMockGenreCursor(): MatrixCursor {
        return MatrixCursor(arrayOf(MediaStore.Audio.GenresColumns.NAME))
    }


    @Test
    fun testSyncWorker_success_whenMediaStoreHasData() = runBlocking {
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            when (firstArg<Uri>().toString()) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString() -> createMockSongCursor()
                MediaStore.Audio.Albums.EXTERNAL_CONTENT_URI.toString() -> createMockAlbumCursor()
                MediaStore.Audio.Artists.EXTERNAL_CONTENT_URI.toString() -> createMockArtistCursor()
                else -> createMockGenreCursor()
            }
        }


        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver(): android.content.ContentResolver {
                return mockContentResolver
            }
        }

        val worker = TestListenableWorkerBuilder<SyncWorker>(testContext)
            .setWorkerFactory(TestSyncWorkerFactory(database))
            .build()

        val result = worker.doWork()
        assertSuccessfulSongCount(result, expectedCount = 2)

        val songsInDb = musicDao.getSongs().first()
        assertThat(songsInDb).hasSize(2)
        assertThat(songsInDb.find { it.id == 1L }?.title).isEqualTo("Test Song 1")

        val albumsInDb = musicDao.getAlbumsPage(0, "album_title_az", minTracks = 1, limit = 100, offset = 0)
        assertThat(albumsInDb).hasSize(2)
        assertThat(albumsInDb.find { it.id == 201L }?.title).isEqualTo("Test Album 1")

        val artistsInDb = musicDao.getArtists().first()
        assertThat(artistsInDb).hasSize(2)
        assertThat(artistsInDb.map { it.name })
            .containsExactly("Test Artist 1", "Test Artist 2")
        Unit
    }

    @Test
    fun testSyncWorker_success_whenMediaStoreIsEmpty() = runBlocking {
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            MatrixCursor(secondArg<Array<String>?>() ?: emptyArray())
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver(): android.content.ContentResolver {
                return mockContentResolver
            }
        }

        val worker = TestListenableWorkerBuilder<SyncWorker>(testContext)
            .setWorkerFactory(TestSyncWorkerFactory(database))
            .build()

        val result = worker.doWork()
        assertSuccessfulSongCount(result, expectedCount = 0)
        assertThat(musicDao.getSongCount().first()).isEqualTo(0)
        assertThat(musicDao.getAlbumCount().first()).isEqualTo(0)
        assertThat(musicDao.getArtistCount().first()).isEqualTo(0)
    }

    @Test
    fun localAlbumTitleGroupingMergesAndSplitsExistingTracksWithoutChangingRemoteAlbums() = runBlocking {
        val preferences = createTestPreferencesRepository()
        var grouping = LocalAlbumGroupingSettings()
        coEvery { preferences.getLocalAlbumGroupingSettings() } answers { grouping }
        coEvery { preferences.markLocalAlbumGroupingApplied(any()) } answers {
            assertThat(firstArg<String>()).isEqualTo(grouping.indexVersion)
            grouping = grouping.copy(requiresReindex = false)
        }
        var lastSyncTimestamp = 0L
        coEvery { preferences.getLastSyncTimestamp() } answers { lastSyncTimestamp }
        coEvery { preferences.setLastSyncTimestamp(any()) } answers { lastSyncTimestamp = firstArg() }

        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val selection = thirdArg<String>()
            val cursor = MatrixCursor(projection)
            if (firstArg<Uri>() == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI &&
                "${MediaStore.Audio.Media.DATE_MODIFIED} > ?" !in selection
            ) {
                listOf("Main Artist", "Main Artist & Guest").forEachIndexed { index, albumArtist ->
                    val values = mapOf(
                        MediaStore.Audio.Media._ID to index + 1L,
                        MediaStore.Audio.Media.TITLE to "Track ${index + 1}",
                        MediaStore.Audio.Media.ARTIST to "Main Artist",
                        MediaStore.Audio.Media.ARTIST_ID to 101L,
                        MediaStore.Audio.Media.ALBUM to "Same Title",
                        MediaStore.Audio.Media.ALBUM_ID to index + 201L,
                        MediaStore.Audio.Media.ALBUM_ARTIST to albumArtist,
                        MediaStore.Audio.Media.DURATION to 180_000L,
                        MediaStore.Audio.Media.DATA to "/sdcard/Music/same-title/${index + 1}.m4a",
                        MediaStore.Audio.Media.MIME_TYPE to "audio/mp4",
                        MediaStore.Audio.Media.TRACK to index + 1,
                        MediaStore.Audio.Media.YEAR to 2026,
                        MediaStore.Audio.Media.DATE_ADDED to 100L,
                        MediaStore.Audio.Media.DATE_MODIFIED to 100L
                    )
                    cursor.addRow(projection.map { values[it] })
                }
            }
            cursor
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync(): ListenableWorker.Result =
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database, preferences))
                .setInputData(workDataOf(SyncWorker.INPUT_RUN_MAINTENANCE to false))
                .build()
                .doWork()

        assertSuccessfulSongCount(sync(), expectedCount = 2)
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id }).containsExactly(1L)
        assertThat(musicDao.getSongsByAlbumId(202L).first().map { it.id }).containsExactly(2L)
        assertThat(lastSyncTimestamp).isGreaterThan(100_000L)

        val firstTrack = requireNotNull(musicDao.getSongByIdOnce(1L))
        musicDao.updateSongs(listOf(firstTrack.copy(title = "Edited title", titleUserEdited = true)))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))

        val remote = firstTrack.copy(
            id = -1L, artistName = "Cloud Artist", artistId = -101L, albumArtistId = -101L,
            albumId = -201L, contentUriString = "jellyfin://remote", sourceType = SourceType.JELLYFIN
        )
        val remoteAlbum = AlbumEntity(-201L, "Same Title", "Main Artist", -101L, null, 1, 0L, 2026)
        musicDao.incrementalSyncMusicData(
            songs = listOf(remote),
            albums = listOf(remoteAlbum),
            artists = listOf(ArtistEntity(id = -101L, name = "Cloud Artist", trackCount = 1)),
            crossRefs = emptyList(),
            deletedSongIds = emptyList()
        )

        grouping = LocalAlbumGroupingSettings(byTitle = true, indexVersion = "true:1", requiresReindex = true)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(grouping.requiresReindex).isFalse()
        assertThat(musicDao.getAlbumById(201L).first()?.songCount).isEqualTo(2)
        assertThat(musicDao.getAlbumById(202L).first()).isNull()
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id }).containsExactly(1L, 2L).inOrder()

        grouping = LocalAlbumGroupingSettings(byTitle = false, indexVersion = "false:2", requiresReindex = true)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(grouping.requiresReindex).isFalse()
        assertThat(musicDao.getAlbumById(201L).first()?.songCount).isEqualTo(1)
        assertThat(musicDao.getAlbumById(202L).first()?.songCount).isEqualTo(1)
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id }).containsExactly(1L)
        assertThat(musicDao.getSongsByAlbumId(202L).first().map { it.id }).containsExactly(2L)
        assertThat(musicDao.getAlbumById(-201L).first()).isEqualTo(remoteAlbum)
        assertThat(musicDao.getSongsByAlbumId(-201L).first().map { it.id }).containsExactly(-1L)
        assertThat(musicDao.getSongByIdOnce(1L)?.title).isEqualTo("Edited title")
        assertThat(musicDao.getFavoriteStatus(1L)).isTrue()
    }

    @Test
    fun titleGroupedIncrementalSyncKeepsUnknownAlbumsAndRefreshesMetadataFromAllMembers() = runBlocking {
        val preferences = createTestPreferencesRepository()
        coEvery { preferences.getLocalAlbumGroupingSettings() } returns LocalAlbumGroupingSettings(
            byTitle = true, indexVersion = "true:1"
        )
        var lastSyncTimestamp = 0L
        coEvery { preferences.getLastSyncTimestamp() } answers { lastSyncTimestamp }
        coEvery { preferences.setLastSyncTimestamp(any()) } answers { lastSyncTimestamp = firstArg() }
        val years = mutableMapOf(1L to 2020, 2L to 2021, 3L to 2022)
        var modifiedTracks = emptySet<Long>()
        var revision = 0L
        var incrementalQueries = 0

        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val cursor = MatrixCursor(projection)
            if (firstArg<Uri>() == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
                val isIncremental = "${MediaStore.Audio.Media.DATE_MODIFIED} > ?" in thirdArg<String>()
                if (isIncremental) incrementalQueries++
                for ((id, year) in years) {
                    if (isIncremental && id !in modifiedTracks) continue
                    val unknown = id <= 2L
                    val values = mapOf(
                        MediaStore.Audio.Media._ID to id,
                        MediaStore.Audio.Media.TITLE to "Track $id",
                        MediaStore.Audio.Media.ARTIST to "Artist",
                        MediaStore.Audio.Media.ARTIST_ID to 101L,
                        MediaStore.Audio.Media.ALBUM to if (unknown) "Unknown Album" else "Named Album",
                        MediaStore.Audio.Media.ALBUM_ID to if (unknown) 201L else 202L,
                        MediaStore.Audio.Media.DURATION to 180_000L,
                        MediaStore.Audio.Media.DATA to "/sdcard/Music/${if (unknown) "unfiled" else "named"}/$id.m4a",
                        MediaStore.Audio.Media.MIME_TYPE to "audio/mp4",
                        MediaStore.Audio.Media.TRACK to id.toInt(),
                        MediaStore.Audio.Media.YEAR to year,
                        MediaStore.Audio.Media.DATE_ADDED to 100L,
                        MediaStore.Audio.Media.DATE_MODIFIED to 100L + revision,
                    )
                    cursor.addRow(projection.map { values[it] })
                }
            }
            cursor
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync() = TestListenableWorkerBuilder<SyncWorker>(testContext)
            .setWorkerFactory(TestSyncWorkerFactory(database, preferences))
            .setInputData(workDataOf(SyncWorker.INPUT_RUN_MAINTENANCE to false))
            .build()
            .doWork()

        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id }).containsExactly(1L, 2L)

        revision++
        modifiedTracks = setOf(1L, 3L)
        years[1L] = 2024
        years[3L] = 2025
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id }).containsExactly(1L, 2L)
        assertThat(musicDao.getAlbumById(201L).first()?.year).isEqualTo(2024)
        assertThat(musicDao.getAlbumById(202L).first()?.year).isEqualTo(2025)

        revision++
        modifiedTracks = setOf(2L)
        years[2L] = 2026
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(incrementalQueries).isEqualTo(2)
        assertThat(musicDao.getAlbumCount().first()).isEqualTo(2)
        assertThat(musicDao.getSongByIdOnce(2L)?.year).isEqualTo(2026)
        assertThat(musicDao.getAlbumById(201L).first()?.year).isEqualTo(2024)
    }

    @Test
    fun incrementalSync_recoversAlbumTracksIndexedWithOldTimestamps() = runBlocking {
        val preferences = createTestPreferencesRepository()
        var lastSyncTimestamp = 0L
        coEvery { preferences.getLastSyncTimestamp() } answers { lastSyncTimestamp }
        coEvery { preferences.setLastSyncTimestamp(any()) } answers {
            lastSyncTimestamp = firstArg()
        }

        var visibleTrackCount = 3
        val songSelections = mutableListOf<String>()
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val cursor = MatrixCursor(projection)
            if (firstArg<Uri>() == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
                val selection = thirdArg<String>()
                val selectionArgs = arg<Array<String>>(3)
                val usesTimestamp = selection.contains("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")
                if (MediaStore.Audio.Media.TITLE in projection) {
                    songSelections += selection
                }
                // The scanner exposes the remaining tracks after a previous sync, with
                // timestamps older than its watermark (for example, after restoring files).
                if (!usesTimestamp || 100L > selectionArgs.last().toLong()) {
                    for (track in 1..visibleTrackCount) {
                        val values = mapOf(
                            MediaStore.Audio.Media._ID to track.toLong(),
                            MediaStore.Audio.Media.TITLE to "Track $track",
                            MediaStore.Audio.Media.ARTIST to "milet",
                            MediaStore.Audio.Media.ARTIST_ID to 1L,
                            MediaStore.Audio.Media.ALBUM to "Made of Glass",
                            MediaStore.Audio.Media.ALBUM_ID to 201L,
                            MediaStore.Audio.Media.ALBUM_ARTIST to "milet",
                            MediaStore.Audio.Media.DURATION to 180_000L,
                            MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/milet - Made of Glass/$track.flac",
                            MediaStore.Audio.Media.MIME_TYPE to "audio/flac",
                            MediaStore.Audio.Media.TRACK to track,
                            MediaStore.Audio.Media.YEAR to 2026,
                            MediaStore.Audio.Media.DATE_ADDED to 100L,
                            MediaStore.Audio.Media.DATE_MODIFIED to 100L
                        )
                        cursor.addRow(projection.map { values[it] })
                    }
                }
            }
            cursor
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync(): ListenableWorker.Result =
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database, preferences))
                .setInputData(workDataOf(SyncWorker.INPUT_RUN_MAINTENANCE to false))
                .build()
                .doWork()

        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(lastSyncTimestamp).isGreaterThan(100_000L)
        val editedSong = musicDao.getSongByIdOnce(1L)!!.copy(
            title = "My title",
            titleUserEdited = true
        )
        musicDao.updateSongs(listOf(editedSong))

        visibleTrackCount = 16
        assertSuccessfulSongCount(sync(), expectedCount = 16)
        assertThat(musicDao.getSongsByAlbumId(201L).first().map { it.id })
            .containsExactlyElementsIn((1L..16L).toList())
        assertThat(musicDao.getAlbumById(201L).first()?.songCount).isEqualTo(16)
        assertThat(musicDao.getSongByIdOnce(1L)?.title).isEqualTo("My title")
        assertThat(songSelections.last()).doesNotContain("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")

        // Once the IDs match, ordinary incremental scans keep their timestamp filter.
        assertSuccessfulSongCount(sync(), expectedCount = 16)
        assertThat(songSelections.last()).contains("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")
    }

    @Test
    fun incrementalSync_flagsChangesThatArriveWhileScanning() = runBlocking {
        val tracker = LocalLibraryChangeTracker()
        var visibleTrackCount = 3
        var songQueries = 0
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val cursor = MatrixCursor(projection)
            if (firstArg<Uri>() == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
                addMadeOfGlassRows(cursor, projection, trackCount = visibleTrackCount)
                if (MediaStore.Audio.Media.TITLE in projection && songQueries++ == 0) {
                    // MediaStore finishes indexing the rest of the copy after this scan read it.
                    tracker.onMediaStoreChanged()
                    visibleTrackCount = 16
                }
            }
            cursor
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync(): ListenableWorker.Result =
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database, tracker = tracker))
                .setInputData(workDataOf(SyncWorker.INPUT_RUN_MAINTENANCE to false))
                .build()
                .doWork()

        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(tracker.hasUnscannedChanges()).isTrue()

        // The follow-up sync SyncManager schedules for that change picks up the rest.
        assertSuccessfulSongCount(sync(), expectedCount = 16)
        assertThat(musicDao.getSongsByAlbumId(201L).first()).hasSize(16)
        assertThat(tracker.hasUnscannedChanges()).isFalse()
    }

    @Test
    fun incrementalSync_defersDuringPlayback_unlessBypassRequested() = runBlocking {
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            when (firstArg<Uri>().toString()) {
                MediaStore.Audio.Media.EXTERNAL_CONTENT_URI.toString() -> createMockSongCursor()
                else -> createMockGenreCursor()
            }
        }
        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync(
            bypassPlaybackDeferral: Boolean,
            runAttemptCount: Int = 0
        ): ListenableWorker.Result =
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database))
                .setInputData(
                    workDataOf(
                        SyncWorker.INPUT_RUN_MAINTENANCE to false,
                        SyncWorker.INPUT_BYPASS_PLAYBACK_DEFERRAL to bypassPlaybackDeferral
                    )
                )
                .setRunAttemptCount(runAttemptCount)
                .build()
                .doWork()

        PlaybackActivityTracker.setPlaybackActive(true)

        assertThat(sync(bypassPlaybackDeferral = false)).isEqualTo(ListenableWorker.Result.retry())
        assertThat(musicDao.getSongCount().first()).isEqualTo(0)

        assertSuccessfulSongCount(sync(bypassPlaybackDeferral = true), expectedCount = 2)

        // Background syncs still run once the deferral budget is spent.
        assertSuccessfulSongCount(
            sync(
                bypassPlaybackDeferral = false,
                runAttemptCount = SyncWorker.MAX_PLAYBACK_DEFERRALS
            ),
            expectedCount = 2
        )
    }

    @Test
    fun incrementalSync_repairsMetadataTextDamagedBeforeTheCharsetFix() = runBlocking {
        val preferences = createTestPreferencesRepository()
        var repairVersion = SyncWorker.CURRENT_METADATA_CHARSET_REPAIR_VERSION
        coEvery { preferences.getMetadataCharsetRepairVersion() } answers { repairVersion }
        coEvery { preferences.setMetadataCharsetRepairVersion(any()) } answers {
            repairVersion = firstArg()
        }
        var lastSyncTimestamp = 0L
        coEvery { preferences.getLastSyncTimestamp() } answers { lastSyncTimestamp }

        var damaged = true
        val songSelections = mutableListOf<String>()
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val cursor = MatrixCursor(projection)
            if (firstArg<Uri>() == MediaStore.Audio.Media.EXTERNAL_CONTENT_URI) {
                val selection = thirdArg<String>()
                val selectionArgs = arg<Array<String>>(3)
                val usesTimestamp = selection.contains("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")
                if (MediaStore.Audio.Media.TITLE in projection) {
                    songSelections += selection
                }
                if (!usesTimestamp || 100L > selectionArgs.last().toLong()) {
                    // Older builds stored U+FFFD where the accented letter was; MediaStore
                    // itself still has the correct text.
                    val replacement = '\uFFFD'
                    val titles = if (damaged) {
                        listOf("Ch${replacement}teau", "For${replacement}t", "Plain Song")
                    } else {
                        listOf("Château", "Forêt", "Plain Song")
                    }
                    val artist = if (damaged) "C${replacement}line" else "Céline"
                    val album = if (damaged) "Ch${replacement}teau Rouge" else "Château Rouge"
                    titles.forEachIndexed { index, title ->
                        val track = index + 1
                        val values = mapOf(
                            MediaStore.Audio.Media._ID to track.toLong(),
                            MediaStore.Audio.Media.TITLE to title,
                            MediaStore.Audio.Media.ARTIST to artist,
                            MediaStore.Audio.Media.ARTIST_ID to 1L,
                            MediaStore.Audio.Media.ALBUM to album,
                            MediaStore.Audio.Media.ALBUM_ID to 301L,
                            MediaStore.Audio.Media.ALBUM_ARTIST to artist,
                            MediaStore.Audio.Media.DURATION to 180_000L,
                            MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/Chateau/$track.m4a",
                            MediaStore.Audio.Media.MIME_TYPE to "audio/mp4",
                            MediaStore.Audio.Media.TRACK to track,
                            MediaStore.Audio.Media.YEAR to 2026,
                            MediaStore.Audio.Media.DATE_ADDED to 100L,
                            MediaStore.Audio.Media.DATE_MODIFIED to 100L
                        )
                        cursor.addRow(projection.map { values[it] })
                    }
                }
            }
            cursor
        }

        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        suspend fun sync(): ListenableWorker.Result =
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database, preferences))
                .setInputData(workDataOf(SyncWorker.INPUT_RUN_MAINTENANCE to false))
                .build()
                .doWork()

        // A library synced by an older build, with one title edited by the user afterwards.
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(musicDao.getSongByIdOnce(1L)?.title).isEqualTo("Ch\uFFFDteau")
        musicDao.updateSongs(
            listOf(musicDao.getSongByIdOnce(2L)!!.copy(title = "My title", titleUserEdited = true))
        )

        // After the update: the repair has not run yet, and every file is older than the
        // last sync, so a plain incremental sync would not read any of them.
        damaged = false
        repairVersion = 0
        lastSyncTimestamp = TimeUnit.DAYS.toMillis(365L * 1000)

        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(songSelections.last()).doesNotContain("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")
        assertThat(musicDao.getSongByIdOnce(1L)?.title).isEqualTo("Château")
        assertThat(musicDao.getSongByIdOnce(1L)?.artistName).isEqualTo("Céline")
        assertThat(musicDao.getSongByIdOnce(2L)?.title).isEqualTo("My title")
        assertThat(musicDao.getSongByIdOnce(2L)?.albumName).isEqualTo("Château Rouge")
        assertThat(musicDao.getAlbumById(301L).first()?.title).isEqualTo("Château Rouge")
        assertThat(musicDao.getAlbumCount().first()).isEqualTo(1)
        // The artist stored under the damaged name is left without songs and removed.
        assertThat(musicDao.getAllArtistsListRaw().map { it.name }).containsExactly("Céline")
        assertThat(repairVersion).isEqualTo(SyncWorker.CURRENT_METADATA_CHARSET_REPAIR_VERSION)

        // The repair runs once; the next sync is an ordinary timestamp-filtered one.
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(songSelections.last()).contains("${MediaStore.Audio.Media.DATE_MODIFIED} > ?")
    }

    @Test
    fun incrementalSync_addingOneFile_processesOnlyThatFile() = runBlocking {
        val rows = mutableListOf(
            soundtrackRow(id = 9_000_001L, artist = "Artist A"),
            soundtrackRow(id = 9_000_002L, artist = "Artist B"),
            soundtrackRow(id = 9_000_003L, artist = "Artist A")
        )
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        val albumBefore = requireNotNull(musicDao.getAlbumById(201L).first())

        // Embedded tags often differ from MediaStore's. These files don't exist, so processing a
        // row again would bring MediaStore's title back.
        val indexed = musicDao.getSongsByIdsForSync(rows.map { it[MediaStore.Audio.Media._ID] as Long })
        musicDao.updateSongs(indexed.map { it.copy(title = "Embedded ${it.id}") })

        rows += soundtrackRow(id = 9_000_004L, artist = "Artist B", albumId = 202L)
        var scannedBefore = songsScanned()
        assertSuccessfulSongCount(sync(), expectedCount = 4)

        assertThat(songsScanned() - scannedBefore).isEqualTo(1)
        assertThat(musicDao.getSongByIdOnce(9_000_001L)?.title).isEqualTo("Embedded 9000001")
        // The new track joins the stored album and artist, and doesn't restamp the album.
        assertThat(musicDao.getAlbumCount().first()).isEqualTo(1)
        val album = requireNotNull(musicDao.getAlbumById(201L).first())
        assertThat(album.songCount).isEqualTo(4)
        assertThat(album.year).isEqualTo(albumBefore.year)
        assertThat(album.dateAdded).isEqualTo(albumBefore.dateAdded)
        assertThat(musicDao.getSongByIdOnce(9_000_004L)?.artistId)
            .isEqualTo(musicDao.getSongByIdOnce(9_000_002L)?.artistId)
        assertThat(musicDao.getAllArtistsListRaw().associate { it.name to it.trackCount })
            .containsAtLeast("Artist A", 2, "Artist B", 2)

        // A file that changed is read again along with the next new one.
        rows[0] = soundtrackRow(id = 9_000_001L, artist = "Artist A", dateModified = 200L)
        rows += soundtrackRow(id = 9_000_005L, artist = "Artist A")
        scannedBefore = songsScanned()
        assertSuccessfulSongCount(sync(), expectedCount = 5)

        assertThat(songsScanned() - scannedBefore).isEqualTo(2)
        assertThat(musicDao.getSongByIdOnce(9_000_001L)?.title).isEqualTo("Track 9000001")
        assertThat(musicDao.getSongByIdOnce(9_000_002L)?.title).isEqualTo("Embedded 9000002")
    }

    @Test
    fun incrementalSync_replacesAlbumCoverOfDeletedTrack() = runBlocking {
        val rows = mutableListOf(
            soundtrackRow(id = 9_000_001L, artist = "Artist A"),
            soundtrackRow(id = 9_000_002L, artist = "Artist A")
        )
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        assertThat(albumCoverSongId(201L)).isEqualTo(9_000_001L)

        rows.removeAt(0)
        assertSuccessfulSongCount(sync(), expectedCount = 1)

        assertThat(albumCoverSongId(201L)).isEqualTo(9_000_002L)
    }

    @Test
    fun incrementalSync_givesOnlyChangedFilesANewCoverUri() = runBlocking {
        val folder = File(context.cacheDir, "sync-covers").apply { mkdirs() }
        try {
            val changed = File(folder, "changed.m4a").apply { writeBytes(ByteArray(16)) }
            val untouched = File(folder, "untouched.m4a").apply { writeBytes(ByteArray(16)) }
            fun rowOf(file: File, id: Long, dateModified: Long) =
                soundtrackRow(id = id, artist = "Artist A", dateModified = dateModified) +
                    (MediaStore.Audio.Media.DATA to file.path)

            val rows = mutableListOf(
                rowOf(changed, 9_000_001L, dateModified = 100L),
                rowOf(untouched, 9_000_002L, dateModified = 100L)
            )
            val sync = syncOver(rows)
            assertSuccessfulSongCount(sync(), expectedCount = 2)
            val changedBefore = musicDao.getSongByIdOnce(9_000_001L)?.albumArtUriString
            val untouchedBefore = musicDao.getSongByIdOnce(9_000_002L)?.albumArtUriString

            changed.writeBytes(ByteArray(32))
            rows[0] = rowOf(changed, 9_000_001L, dateModified = 200L)
            assertSuccessfulSongCount(sync(), expectedCount = 2)
            val changedAfter = musicDao.getSongByIdOnce(9_000_001L)?.albumArtUriString
            assertThat(changedAfter).isNotEqualTo(changedBefore)
            assertThat(musicDao.getAlbumById(201L).first()?.albumArtUriString).isEqualTo(changedAfter)

            // Another sync over the same files keeps both.
            assertSuccessfulSongCount(sync(), expectedCount = 2)
            assertThat(musicDao.getSongByIdOnce(9_000_001L)?.albumArtUriString).isEqualTo(changedAfter)
            assertThat(musicDao.getSongByIdOnce(9_000_002L)?.albumArtUriString).isEqualTo(untouchedBefore)
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun savedYouTubeSongsFollowTheFilesOfTheirAlbumThroughScans() = runBlocking {
        val track = YouTubeTrack(
            videoId = "dQw4w9WgXcQ",
            title = "Streamed",
            artists = listOf(YouTubeArtistRef("Composer")),
            album = YouTubeAlbumRef("Soundtrack (Remastered)", "MPREb_soundtrack", artist = "Composer"),
            durationMs = 200_000L
        )
        val songId = YouTubeIds.songId(track.videoId)
        val ownAlbumId = YouTubeIds.albumId("MPREb_soundtrack")
        val library = YouTubeLibrary(
            musicDao, database.youTubeTrackDao(), mockk(), { mockk(relaxed = true) }, youTubeAlbumsOf(database)
        )
        suspend fun albumIdOfStreamedSong() = musicDao.getSongByIdOnce(songId)?.albumId
        library.saveTracks(listOf(track))
        assertThat(albumIdOfStreamedSong()).isEqualTo(ownAlbumId)

        val rows = mutableListOf(
            soundtrackRow(id = 9_000_001L, artist = "Composer"),
            soundtrackRow(id = 9_000_002L, artist = "Composer", album = "Unrelated", albumId = 203L)
        )
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(albumIdOfStreamedSong()).isEqualTo(201L)
        assertThat(musicDao.getAlbumById(201L).first()?.songCount).isEqualTo(2)

        // A scan that finds nothing new leaves it there.
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(albumIdOfStreamedSong()).isEqualTo(201L)

        // Tagged as another album.
        rows[0] = soundtrackRow(id = 9_000_001L, artist = "Composer", album = "Other", albumId = 202L, dateModified = 200L)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(albumIdOfStreamedSong()).isEqualTo(ownAlbumId)
        assertThat(musicDao.getAlbumById(201L).first()).isNull()

        rows[0] = soundtrackRow(id = 9_000_001L, artist = "Composer", dateModified = 300L)
        assertSuccessfulSongCount(sync(), expectedCount = 3)
        assertThat(albumIdOfStreamedSong()).isEqualTo(musicDao.getSongByIdOnce(9_000_001L)?.albumId)

        rows.removeAt(0)
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        assertThat(albumIdOfStreamedSong()).isEqualTo(ownAlbumId)
        assertThat(musicDao.getSongByIdOnce(songId)?.albumName).isEqualTo("Soundtrack (Remastered)")
    }

    private suspend fun albumCoverSongId(albumId: Long): Long? =
        musicDao.getAlbumById(albumId).first()?.albumArtUriString?.let(LocalArtworkUri::parseSongId)

    @Test
    fun songsKeepLikesAndLyricsWhileTheirFileIsHidden() = runBlocking {
        val rows = mutableListOf(
            soundtrackRow(id = 9_000_001L, artist = "Artist A"),
            soundtrackRow(id = 9_000_002L, artist = "Artist B")
        )
        val hiddenByRules = mutableSetOf<Long>()
        val sync = syncOver(rows, hiddenByRules)
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        likeWithLyrics(9_000_001L)
        val artistId = requireNotNull(musicDao.getSongByIdOnce(9_000_001L)).artistId
        musicDao.updateArtistCustomImage(artistId, "/files/artist.jpg")

        // The folder is excluded, or the minimum duration raised: MediaStore still has the file.
        hiddenByRules += 9_000_001L
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        assertThat(musicDao.getSongByIdOnce(9_000_001L)).isNull()

        hiddenByRules.clear()
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        assertLikedWithLyrics(9_000_001L)
        assertThat(musicDao.getArtistCustomImage(artistId)).isEqualTo("/files/artist.jpg")
        assertThat(database.localSongDao().getRemovedSongs()).isEmpty()
    }

    @Test
    fun aHiddenSongStaysOutThroughEveryScanUntilItIsShownAgain() = runBlocking {
        val rows = mutableListOf(
            soundtrackRow(id = 9_000_001L, artist = "Artist A"),
            soundtrackRow(id = 9_000_002L, artist = "Artist B")
        )
        val store = localSongStoreOf(database)
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 2)
        likeWithLyrics(9_000_001L)

        store.hideSongs(listOf(9_000_001L))
        val scannedBefore = songsScanned()
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 1)
        assertThat(songsScanned() - scannedBefore).isEqualTo(0)
        assertSuccessfulSongCount(syncOver(rows, mode = SyncMode.FULL)(), expectedCount = 1)
        assertSuccessfulSongCount(syncOver(rows, mode = SyncMode.REBUILD)(), expectedCount = 1)

        // MediaStore was reset and gave the same file another id.
        rows[0] = rows[0] + (MediaStore.Audio.Media._ID to 9_000_050L)
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 1)
        assertThat(store.hiddenSongs.first().map { it.songId }).containsExactly(9_000_050L)

        store.showSongs(listOf(9_000_050L))
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 2)
        assertLikedWithLyrics(9_000_050L)
        assertThat(database.localSongDao().getRemovedSongs()).isEmpty()
    }

    @Test
    fun songsOnARemovedCardAreNotForgottenButDeletedOnesAre() = runBlocking {
        val card = soundtrackRow(id = 9_000_001L, artist = "Artist A") +
            (MediaStore.Audio.Media.DATA to "/storage/ABCD-1234/Music/1.m4a")
        val internal = soundtrackRow(id = 9_000_002L, artist = "Artist A")
        val rows = mutableListOf(card, internal)
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        likeWithLyrics(9_000_001L)
        likeWithLyrics(9_000_002L)

        // The card is taken out, which hides its rows, and the other file is deleted.
        rows.clear()
        assertSuccessfulSongCount(sync(), expectedCount = 0)
        val removed = database.localSongDao().getRemovedSongs().associateBy { it.songId }
        assertThat(removed.getValue(9_000_001L).deletedAt).isNull()
        assertThat(removed.getValue(9_000_002L).deletedAt).isNotNull()

        localSongStoreOf(database).forgetLongDeletedSongs(
            otherUsedIds = emptySet(),
            nowMs = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(365)
        )
        assertThat(database.favoritesDao().isFavorite(9_000_002L)).isNull()
        assertThat(database.lyricsDao().getLyrics(9_000_002L)).isNull()

        rows += card
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        assertLikedWithLyrics(9_000_001L)
    }

    @Test
    fun incrementalSync_readsRenamedFilesAlthoughTheirDatesAreOld() = runBlocking {
        val preferences = createTestPreferencesRepository()
        coEvery { preferences.getLastSyncTimestamp() } returns TimeUnit.DAYS.toMillis(365L * 1000)
        val rows = mutableListOf(soundtrackRow(id = 9_000_001L, artist = "Artist A"))
        val sync = syncOver(rows, preferences = preferences)
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        likeWithLyrics(9_000_001L)

        rows[0] = rows[0] + (MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/Renamed/1.m4a")
        assertSuccessfulSongCount(sync(), expectedCount = 1)

        val song = requireNotNull(musicDao.getSongByIdOnce(9_000_001L))
        assertThat(song.filePath).isEqualTo("/storage/emulated/0/Music/Renamed/1.m4a")
        assertThat(song.parentDirectoryPath).isEqualTo("/storage/emulated/0/Music/Renamed")
        assertLikedWithLyrics(9_000_001L)
    }

    @Test
    fun aFileMovedToAnotherVolumeKeepsItsLikeAndLyrics() = runBlocking {
        val rows = mutableListOf(soundtrackRow(id = 9_000_001L, artist = "Artist A"))
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        likeWithLyrics(9_000_001L)

        rows[0] = rows[0] + mapOf(
            MediaStore.Audio.Media._ID to 9_000_050L,
            MediaStore.Audio.Media.DATA to "/storage/ABCD-1234/Music/1.m4a",
            MediaStore.Audio.Media.DATE_ADDED to 5_000L
        )
        assertSuccessfulSongCount(sync(), expectedCount = 1)

        assertLikedWithLyrics(9_000_050L)
        assertThat(database.favoritesDao().isFavorite(9_000_001L)).isNull()
    }

    @Test
    fun idsReassignedByMediaStoreTakeTheirLikesAlong() = runBlocking {
        val first = soundtrackRow(id = 1L, artist = "Artist A") +
            (MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/first.m4a")
        val second = soundtrackRow(id = 2L, artist = "Artist A") +
            (MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/second.m4a")
        val rows = mutableListOf(first, second)
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        likeWithLyrics(1L)

        // MediaStore was reset and scanned the same files in another order.
        rows[0] = first + mapOf(MediaStore.Audio.Media._ID to 2L, MediaStore.Audio.Media.DATE_ADDED to 7_000L)
        rows[1] = second + mapOf(MediaStore.Audio.Media._ID to 1L, MediaStore.Audio.Media.DATE_ADDED to 7_000L)
        assertSuccessfulSongCount(sync(), expectedCount = 2)

        assertThat(musicDao.getSongByIdOnce(2L)?.filePath).isEqualTo("/storage/emulated/0/Music/first.m4a")
        assertLikedWithLyrics(2L)
        assertThat(musicDao.getFavoriteStatus(1L)).isFalse()
        assertThat(database.lyricsDao().getLyrics(1L)).isNull()
        assertThat(database.localSongDao().getSongIdMoves()).isEmpty()
    }

    @Test
    fun aSongStoredByAStoppedSyncStillTakesOverFromTheDeletedOne() = runBlocking {
        val rows = mutableListOf(soundtrackRow(id = 9_000_001L, artist = "Artist A"))
        val sync = syncOver(rows)
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        likeWithLyrics(9_000_001L)
        val stored = requireNotNull(musicDao.getSongByIdOnce(9_000_001L))

        // The sync before this one deleted the song and stored its copy, but was stopped then.
        localSongStoreOf(database).applyChanges(LocalSongChanges(deletedIds = setOf(9_000_001L)))
        val movedPath = "/storage/ABCD-1234/Music/1.m4a"
        rows[0] = rows[0] + mapOf(
            MediaStore.Audio.Media._ID to 9_000_050L,
            MediaStore.Audio.Media.DATA to movedPath
        )
        musicDao.insertArtists(listOf(ArtistEntity(stored.artistId, stored.artistName, 1)))
        musicDao.insertAlbums(
            listOf(AlbumEntity(stored.albumId, stored.albumName, stored.artistName, stored.artistId, null, 1, 1L, 0))
        )
        musicDao.insertSongs(listOf(stored.copy(id = 9_000_050L, filePath = movedPath)))
        assertSuccessfulSongCount(sync(), expectedCount = 1)

        assertLikedWithLyrics(9_000_050L)
    }

    @Test
    fun aFolderIncludedAgainOnlyHasItsOwnSongsRead() = runBlocking {
        val blocked = MutableStateFlow(emptySet<String>())
        val preferences = createTestPreferencesRepository()
        every { preferences.blockedDirectoriesFlow } returns blocked
        val rows = listOf(
            soundtrackRow(id = 9_000_001L, artist = "Artist A"),
            soundtrackRow(id = 9_000_002L, artist = "Artist B", album = "Calls", albumId = 202L)
        )
        val sync = syncOver(rows, preferences = preferences)
        assertSuccessfulSongCount(sync(), expectedCount = 2)

        blocked.value = setOf("/storage/emulated/0/Music/Calls")
        var scannedBefore = songsScanned()
        assertSuccessfulSongCount(sync(), expectedCount = 1)
        assertThat(songsScanned() - scannedBefore).isEqualTo(0)

        blocked.value = emptySet()
        scannedBefore = songsScanned()
        assertSuccessfulSongCount(sync(), expectedCount = 2)
        assertThat(songsScanned() - scannedBefore).isEqualTo(1)
        assertThat(musicDao.getAlbumById(202L).first()?.songCount).isEqualTo(1)
    }

    @Test
    fun aFullScanKeepsTheAudioDetailsOfUnchangedFiles() = runBlocking {
        val rows = listOf(soundtrackRow(id = 9_000_001L, artist = "Artist A"))
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 1)
        val indexed = musicDao.getSongsByIdsForSync(listOf(9_000_001L)).single()
        musicDao.updateSongs(listOf(indexed.copy(mimeType = "audio/alac", bitrate = 900_000, sampleRate = 96_000)))

        assertSuccessfulSongCount(syncOver(rows, mode = SyncMode.FULL)(), expectedCount = 1)

        val rescanned = requireNotNull(musicDao.getSongByIdOnce(9_000_001L))
        assertThat(listOf(rescanned.mimeType, rescanned.bitrate, rescanned.sampleRate))
            .containsExactly("audio/alac", 900_000, 96_000).inOrder()
    }

    @Test
    fun aLikeAndMusicBrainzMatchMadeDuringAScanSurviveIt() = runBlocking {
        val rows = listOf(soundtrackRow(id = 9_000_001L, artist = "Artist A"))
        assertSuccessfulSongCount(syncOver(rows)(), expectedCount = 1)

        val scannedCopy = requireNotNull(musicDao.getSongByIdOnce(9_000_001L))
        database.favoritesDao().setFavorite(FavoritesEntity(9_000_001L))
        musicDao.applyMusicBrainzMatch(
            songId = 9_000_001L, title = "T", artist = "A", album = "B", year = 0,
            recordingId = "recording", releaseId = "release", artistId = "artist"
        )
        musicDao.insertSongs(listOf(scannedCopy))

        val stored = requireNotNull(musicDao.getSongByIdOnce(9_000_001L))
        assertThat(stored.isFavorite).isTrue()
        assertThat(listOf(stored.mbRecordingId, stored.mbReleaseId, stored.mbArtistId))
            .containsExactly("recording", "release", "artist").inOrder()
    }

    private suspend fun likeWithLyrics(songId: Long) {
        database.favoritesDao().setFavorite(FavoritesEntity(songId))
        database.lyricsDao().insert(LyricsEntity(songId = songId, content = "Typed by hand"))
    }

    private suspend fun assertLikedWithLyrics(songId: Long) {
        assertThat(musicDao.getFavoriteStatus(songId)).isTrue()
        assertThat(database.lyricsDao().getLyrics(songId)?.content).isEqualTo("Typed by hand")
    }

    private fun songsScanned(): Long =
        PerformanceMetrics.snapshot().counters[PerformanceMetrics.Counters.SONGS_SCANNED] ?: 0L

    /**
     * A sync over whatever [rows] holds when it runs. Queries that filter, as those
     * for the library do, don't get [hiddenByRules].
     */
    private fun syncOver(
        rows: List<Map<String, Any>>,
        hiddenByRules: Set<Long> = emptySet(),
        preferences: UserPreferencesRepository = createTestPreferencesRepository(),
        mode: SyncMode = SyncMode.INCREMENTAL
    ): suspend () -> ListenableWorker.Result {
        every { mockContentResolver.query(any(), any(), any(), any(), any()) } answers {
            val projection = secondArg<Array<String>>()
            val selection = thirdArg<String?>()
            val since = selection
                ?.takeIf { "${MediaStore.Audio.Media.DATE_MODIFIED} > ?" in it }
                ?.let { arg<Array<String>>(3).last().toLong() }
            MatrixCursor(projection).apply {
                rows.forEach { row ->
                    val hidden = selection != null && (row[MediaStore.Audio.Media._ID] as Long) in hiddenByRules
                    val old = since != null && listOf(
                        MediaStore.Audio.Media.DATE_MODIFIED,
                        MediaStore.Audio.Media.DATE_ADDED
                    ).all { (row[it] as Long) <= since }
                    if (!hidden && !old) addRow(projection.map { row[it] })
                }
            }
        }
        val testContext = object : ContextWrapper(context) {
            override fun getContentResolver() = mockContentResolver
        }
        return {
            TestListenableWorkerBuilder<SyncWorker>(testContext)
                .setWorkerFactory(TestSyncWorkerFactory(database, preferences))
                .setInputData(
                    workDataOf(
                        SyncWorker.INPUT_RUN_MAINTENANCE to false,
                        SyncWorker.INPUT_SYNC_MODE to mode.name
                    )
                )
                .build()
                .doWork()
        }
    }

    private fun soundtrackRow(
        id: Long,
        artist: String,
        album: String = "Soundtrack",
        albumId: Long = 201L,
        dateModified: Long = 100L
    ): Map<String, Any> = mapOf(
        MediaStore.Audio.Media._ID to id,
        MediaStore.Audio.Media.TITLE to "Track $id",
        MediaStore.Audio.Media.ARTIST to artist,
        MediaStore.Audio.Media.ARTIST_ID to 700_000L + id,
        MediaStore.Audio.Media.ALBUM to album,
        MediaStore.Audio.Media.ALBUM_ID to albumId,
        MediaStore.Audio.Media.ALBUM_ARTIST to "Composer",
        MediaStore.Audio.Media.DURATION to 180_000L,
        MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/$album/$id.m4a",
        MediaStore.Audio.Media.MIME_TYPE to "audio/mp4",
        MediaStore.Audio.Media.TRACK to (id % 1000).toInt(),
        MediaStore.Audio.Media.YEAR to 2000 + (id % 1000).toInt(),
        MediaStore.Audio.Media.DATE_ADDED to id,
        MediaStore.Audio.Media.DATE_MODIFIED to dateModified
    )

    private fun addMadeOfGlassRows(cursor: MatrixCursor, projection: Array<String>, trackCount: Int) {
        for (track in 1..trackCount) {
            val values = mapOf(
                MediaStore.Audio.Media._ID to track.toLong(),
                MediaStore.Audio.Media.TITLE to "Track $track",
                MediaStore.Audio.Media.ARTIST to "milet",
                MediaStore.Audio.Media.ARTIST_ID to 1L,
                MediaStore.Audio.Media.ALBUM to "Made of Glass",
                MediaStore.Audio.Media.ALBUM_ID to 201L,
                MediaStore.Audio.Media.ALBUM_ARTIST to "milet",
                MediaStore.Audio.Media.DURATION to 180_000L,
                MediaStore.Audio.Media.DATA to "/storage/emulated/0/Music/milet - Made of Glass/$track.flac",
                MediaStore.Audio.Media.MIME_TYPE to "audio/flac",
                MediaStore.Audio.Media.TRACK to track,
                MediaStore.Audio.Media.YEAR to 2026,
                MediaStore.Audio.Media.DATE_ADDED to 100L,
                MediaStore.Audio.Media.DATE_MODIFIED to 100L
            )
            cursor.addRow(projection.map { values[it] })
        }
    }

    private fun assertSuccessfulSongCount(
        result: ListenableWorker.Result,
        expectedCount: Int,
    ) {
        assertThat(result).isInstanceOf(ListenableWorker.Result.Success::class.java)
        val output = (result as ListenableWorker.Result.Success).outputData
        assertThat(output.getInt(SyncWorker.OUTPUT_TOTAL_SONGS, -1)).isEqualTo(expectedCount)
    }
}

private fun createTestPreferencesRepository(): UserPreferencesRepository {
    val repository = mockk<UserPreferencesRepository>(relaxed = true)
    coEvery { repository.getArtistSettings() } returns ArtistSettings(
        delimiters = UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS,
        wordDelimiters = UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS,
        extractFromTitle = false,
        groupByAlbumArtist = false
    )
    coEvery { repository.getLocalAlbumGroupingSettings() } returns LocalAlbumGroupingSettings()
    every { repository.artistSettingsRescanRequiredFlow } returns flowOf(false)
    every { repository.allowedDirectoriesFlow } returns flowOf(emptySet())
    every { repository.blockedDirectoriesFlow } returns flowOf(emptySet())
    every { repository.autoScanLrcFilesFlow } returns flowOf(false)
    coEvery { repository.getLastSyncTimestamp() } returns 0L
    coEvery { repository.getMinSongDuration() } returns 10_000
    // The one-time charset repair reads MediaStore without a timestamp cutoff, which would hide
    // what the timestamp-based tests check. Tests that cover the repair override this.
    coEvery { repository.getMetadataCharsetRepairVersion() } returns
        SyncWorker.CURRENT_METADATA_CHARSET_REPAIR_VERSION
    coEvery { repository.getEmbeddedTagScanVersion() } returns SyncWorker.CURRENT_EMBEDDED_TAG_SCAN_VERSION
    return repository
}

open class ContextWrapper(base: Context) : android.content.ContextWrapper(base)
