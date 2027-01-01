package com.pixel.player.data.backup

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.google.gson.GsonBuilder
import com.pixel.player.data.backup.format.BackupArchiver
import com.pixel.player.data.backup.format.BackupFormatDetector
import com.pixel.player.data.backup.format.BackupReader
import com.pixel.player.data.backup.format.BackupWriter
import com.pixel.player.data.backup.format.LegacyPayloadAdapter
import com.pixel.player.data.backup.format.UnpackedBackup
import com.pixel.player.data.backup.model.BackupManifest
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.backup.model.BackupValidationResult
import com.pixel.player.data.backup.model.RestorePlan
import com.pixel.player.data.backup.model.RestoreResult
import com.pixel.player.data.backup.module.ArtistImagesModuleHandler
import com.pixel.player.data.backup.module.BackupModuleHandler
import com.pixel.player.data.backup.module.BackupSongMetadata
import com.pixel.player.data.backup.module.BackupSongResolver
import com.pixel.player.data.backup.module.EngagementStatsModuleHandler
import com.pixel.player.data.backup.module.FavoritesModuleHandler
import com.pixel.player.data.backup.module.GlobalSettingsModuleHandler
import com.pixel.player.data.backup.module.LyricsModuleHandler
import com.pixel.player.data.backup.module.PlaybackHistoryModuleHandler
import com.pixel.player.data.backup.module.applyPending
import com.pixel.player.data.backup.restore.PendingRestoreStore
import com.pixel.player.data.backup.restore.PendingRestores
import com.pixel.player.data.backup.restore.RestoreExecutor
import com.pixel.player.data.backup.restore.RestoreJournal
import com.pixel.player.data.backup.validation.BackupFileValidator
import com.pixel.player.data.backup.validation.ContentSanitizer
import com.pixel.player.data.backup.validation.ManifestValidator
import com.pixel.player.data.backup.validation.ModuleSchemaValidator
import com.pixel.player.data.backup.validation.ValidationPipeline
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.FavoritesDao
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.LyricsDao
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.MusicDao
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.database.SongSummary
import com.pixel.player.data.database.isRestoredSongId
import com.pixel.player.data.preferences.EqualizerPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.stats.PlaybackStatsRepository
import com.pixel.player.data.stats.PlaybackStatsRepository.PlaybackEvent
import com.pixel.player.data.worker.SyncManager
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertInstanceOf
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.Reader

/**
 * Backs up one phone and restores the backup on another, where MediaStore gave the same songs
 * other ids. The databases are replaced by collections; everything of the backup itself is real.
 */
class RestoreOnAnotherPhoneTest {

    @TempDir
    lateinit var tempDir: File

    private val gson = GsonBuilder().serializeNulls().create()

    private class MemoryStore : DataStore<Preferences> {
        val state = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(state.value).also { state.value = it }
    }

    private fun song(id: Long, title: String) =
        SongSummary(id, title, "Artist", "Album", 200_000, "/music/$title.mp3")

    private fun play(songId: String, time: Long) =
        PlaybackEvent(songId, time, durationMs = 30_000, startTimestamp = time - 30_000, endTimestamp = time)

    private inner class Phone(private val name: String) {
        var library = emptyList<SongSummary>()
        var artists = emptyList<ArtistEntity>()
        val favorites = LinkedHashMap<Long, FavoritesEntity>()
        val lyrics = LinkedHashMap<Long, LyricsEntity>()
        val stats = LinkedHashMap<String, SongEngagementEntity>()
        var history = emptyList<PlaybackEvent>()
        private val preferenceStore = MemoryStore()
        val preferences = UserPreferencesRepository(dataStore = preferenceStore, json = Json)
        var failingSection: BackupSection? = null

        val filesDir = File(tempDir, "$name/files").apply { mkdirs() }
        private val context = mockk<Context>().also {
            every { it.filesDir } returns filesDir
            every { it.noBackupFilesDir } returns File(tempDir, "$name/no_backup").apply { mkdirs() }
        }

        private val musicDao = mockk<MusicDao>().also { dao ->
            coEvery { dao.getAllLocalSongSummaries() } answers { library }
            coEvery { dao.getRemovedSongSummaries() } returns emptyList()
            coEvery { dao.getSongsByIdsListSimple(any()) } returns emptyList()
            coEvery { dao.getAllArtistsListRaw() } answers { artists }
            coEvery { dao.getArtistIdByName(any()) } answers { artists.find { it.name == firstArg<String>() }?.id }
            coEvery { dao.updateArtistImageUrl(any(), any()) } answers {
                artists = artists.map { if (it.id == firstArg<Long>()) it.copy(imageUrl = secondArg()) else it }
            }
            coEvery { dao.updateArtistCustomImage(any(), any()) } answers {
                artists = artists.map { if (it.id == firstArg<Long>()) it.copy(customImageUri = secondArg()) else it }
            }
            every { dao.getSongCount() } returns emptyFlow()
        }
        private val favoritesDao = mockk<FavoritesDao>().also { dao ->
            coEvery { dao.getAllFavoritesOnce() } answers { favorites.values.toList() }
            coEvery { dao.insertAll(any()) } answers {
                firstArg<List<FavoritesEntity>>().forEach { favorites[it.songId] = it }
            }
            coEvery { dao.replaceAll(any()) } answers {
                favorites.clear()
                firstArg<List<FavoritesEntity>>().forEach { favorites[it.songId] = it }
            }
        }
        private val lyricsDao = mockk<LyricsDao>().also { dao ->
            coEvery { dao.getPageAfter(any(), any()) } answers {
                lyrics.values.sortedBy { it.songId }.filter { it.songId > firstArg<Long>() }.take(secondArg())
            }
            coEvery { dao.getAllSongIds() } answers { lyrics.keys.toList() }
            coEvery { dao.getLyrics(any()) } answers { lyrics[firstArg<Long>()] }
            coEvery { dao.deleteAll() } answers { lyrics.clear() }
            coEvery { dao.insertAll(any()) } answers {
                firstArg<List<LyricsEntity>>().forEach { lyrics[it.songId] = it }
            }
            coEvery { dao.insert(any()) } answers { firstArg<LyricsEntity>().let { lyrics[it.songId] = it } }
            coEvery { dao.insertUserChoice(any()) } answers { firstArg<LyricsEntity>().let { lyrics[it.songId] = it } }
        }
        private val engagementDao = mockk<EngagementDao>().also { dao ->
            coEvery { dao.getAllEngagements() } answers { stats.values.toList() }
            coEvery { dao.getEngagement(any()) } answers { stats[firstArg<String>()] }
            coEvery { dao.upsertEngagements(any()) } answers {
                firstArg<List<SongEngagementEntity>>().forEach { stats[it.songId] = it }
            }
            coEvery { dao.replaceAll(any()) } answers {
                stats.clear()
                firstArg<List<SongEngagementEntity>>().forEach { stats[it.songId] = it }
            }
        }
        private val statsRepository = mockk<PlaybackStatsRepository>().also { repository ->
            coEvery { repository.exportEventsForBackup() } answers { history }
            coEvery { repository.loadPlayedSongIds() } answers { history.mapTo(HashSet()) { it.songId } }
            coEvery { repository.importEventsFromBackup(any()) } answers { history = firstArg() }
            coEvery { repository.moveSongs(any()) } answers {
                val newIds = firstArg<Map<String, String>>()
                history = history.map { it.copy(songId = newIds[it.songId] ?: it.songId) }
            }
        }

        private val resolver = BackupSongResolver(musicDao)
        private val pendingStore = PendingRestoreStore(context)
        private val handlers: Map<BackupSection, BackupModuleHandler> = listOf(
            ArtistImagesModuleHandler(context, musicDao, pendingStore, gson),
            FavoritesModuleHandler(favoritesDao, resolver, pendingStore, gson),
            GlobalSettingsModuleHandler(
                preferences, EqualizerPreferencesRepository(MemoryStore(), Json), resolver, pendingStore, gson
            ),
            LyricsModuleHandler(lyricsDao, resolver, pendingStore, gson),
            EngagementStatsModuleHandler(engagementDao, resolver, pendingStore, gson),
            PlaybackHistoryModuleHandler(statsRepository, resolver, pendingStore, gson)
        ).associate { handler -> handler.section to FailingAfterRestore(handler) }

        private inner class FailingAfterRestore(private val handler: BackupModuleHandler) :
            BackupModuleHandler by handler {
            override suspend fun restore(payload: Reader, songMetadata: Map<String, BackupSongMetadata>) {
                handler.restore(payload, songMetadata)
                check(section != failingSection) { "disk full" }
            }
        }

        private val pendingRestores = PendingRestores(
            store = pendingStore,
            handlers = handlers,
            musicDao = musicDao,
            syncManager = { mockk<SyncManager> { every { syncProgress } returns emptyFlow() } },
            appScope = CoroutineScope(Job())
        )
        private val executor = RestoreExecutor(
            // Some tests edit the backup, so its checksums are wrong.
            validationPipeline = mockk<ValidationPipeline> {
                every { validateModulePayload(any(), any(), any()) } returns BackupValidationResult.Valid
                every { validateWaiting(any(), any(), any()) } returns BackupValidationResult.Valid
            },
            handlers = handlers,
            journal = RestoreJournal(context, handlers, pendingStore),
            pendingStore = pendingStore,
            pendingRestores = pendingRestores,
            youTubeSongs = mockk(relaxed = true),
            equalizer = { mockk(relaxed = true) }
        )
        private val formatDetector = BackupFormatDetector()
        private val reader = BackupReader(context, gson, formatDetector, LegacyPayloadAdapter())
        private val archiver = BackupArchiver(
            context, BackupWriter(context, gson), reader,
            ValidationPipeline(
                BackupFileValidator(context, formatDetector), ManifestValidator(), ModuleSchemaValidator(ContentSanitizer())
            ),
            resolver, handlers, pendingStore, pendingRestores,
            mockk { coEvery { hasSongs() } returns false }, gson
        )

        /** Without [sharedSongTable] it is one from app version 1.0.0. */
        suspend fun backUp(sharedSongTable: Boolean = true): UnpackedBackup {
            val archive = File(tempDir, "$name.pxpl")
            archiver.pack(archive, handlers.keys, scratch = File(tempDir, "check of $name"))
            val backup = reader.unpack(archive, File(tempDir, "backup of $name"))
            if (!sharedSongTable) backup.payload(BackupManifest.SONG_METADATA_KEY).delete()
            return backup
        }

        suspend fun restore(backup: UnpackedBackup): RestoreResult {
            val sections = handlers.keys.filterTo(HashSet()) { backup.payload(it.key).exists() }
            val plan = RestorePlan(backup.manifest, "content://backup", sections, sections, emptyMap())
            return executor.execute(backup, plan) { }
        }

        /** A scan has finished and the library holds [songs]. */
        suspend fun scan(songs: List<SongSummary>, scannedArtists: List<ArtistEntity> = artists) {
            library = songs
            artists = scannedArtists
            handlers.values.forEach { it.applyPending(pendingStore) }
        }

        /** Everything a restore can change. */
        fun state(): Map<String, Any> = mapOf(
            "artists" to artists,
            "favorites" to favorites.toMap(),
            "lyrics" to lyrics.toMap(),
            "stats" to stats.toMap(),
            "history" to history,
            "preferences" to preferenceStore.state.value.asMap(),
            "files" to filesDir.walk().filter { it.isFile }.associate { it.relativeTo(filesDir).path to it.readText() }
        )

        fun waitingSections(): List<String> =
            File(filesDir, "pending_restore").list().orEmpty().sorted()
    }

    /** "One" (1) is liked, has lyrics, a lyrics offset and a picture of its artist. "Two" (2) was only played. */
    private suspend fun oldPhone() = Phone("old phone").apply {
        library = listOf(song(1, "One"), song(2, "Two"))
        favorites[1] = FavoritesEntity(songId = 1, timestamp = 1_700_000_000_000)
        lyrics[1] = LyricsEntity(songId = 1, content = "[00:01.00]one", isSynced = true, source = LyricsOrigin.MANUAL)
        lyrics[2] = LyricsEntity(songId = 2, content = "two", source = LyricsOrigin.REMOTE)
        stats["1"] = SongEngagementEntity("1", playCount = 5, totalPlayDurationMs = 500, lastPlayedTimestamp = 50)
        stats["2"] = SongEngagementEntity("2", playCount = 3, totalPlayDurationMs = 300, lastPlayedTimestamp = 60)
        history = listOf(play("1", 1_000_000), play("2", 2_000_000))
        preferences.setLyricsSyncOffset("1", 250)
        val picture = File(filesDir, "artist_art_7.jpg").apply { writeText("a picture") }
        artists = listOf(ArtistEntity(7, "Artist", trackCount = 2, customImageUri = picture.absolutePath))
    }

    /** The new phone's library: id 1 went to another song, and the backup's songs got 41 and 42. */
    private val otherLibrary = listOf(song(1, "Other"), song(2, "Another"), song(41, "One"), song(42, "Two"))
    private val otherArtists = listOf(ArtistEntity(70, "Artist", trackCount = 4))

    private suspend fun assertHasTheOldPhonesRecords(phone: Phone) {
        assertEquals(mapOf(41L to 1_700_000_000_000), phone.favorites.mapValues { it.value.timestamp })
        assertEquals(mapOf(41L to "[00:01.00]one", 42L to "two"), phone.lyrics.mapValues { it.value.content })
        assertEquals(mapOf("41" to 5, "42" to 3), phone.stats.mapValues { it.value.playCount })
        assertEquals(listOf(play("41", 1_000_000), play("42", 2_000_000)), phone.history)
        assertEquals(mapOf("41" to 250), phone.preferences.getLyricsSyncOffsets())
        val picture = File(phone.artists.single().customImageUri.orEmpty())
        assertArrayEquals("a picture".toByteArray(), picture.readBytes())
        assertEquals(emptyList<String>(), phone.waitingSections())
    }

    @Test
    fun `a backup restored before the first scan reaches its songs as scans find them`() = runTest {
        val backup = oldPhone().backUp()
        val phone = Phone("new phone")

        assertEquals(RestoreResult.Success, phone.restore(backup))
        assertTrue(phone.favorites.isEmpty() && phone.lyrics.isEmpty() && phone.stats.isEmpty())
        // The listening time counts right away, but for no song.
        assertEquals(2, phone.history.size)
        assertTrue(phone.history.all { isRestoredSongId(it.songId) })

        phone.scan(listOf(song(1, "Other"), song(42, "Two")))
        assertEquals(setOf("42"), phone.stats.keys)
        assertTrue(phone.favorites.isEmpty())

        phone.scan(otherLibrary, otherArtists)
        assertHasTheOldPhonesRecords(phone)
    }

    /** Restored the old phone's backup, but only has a song of its own, under the id "One" had there. */
    private suspend fun phoneStillWaiting() = Phone("second phone").apply {
        restore(oldPhone().backUp())
        scan(listOf(song(1, "Mine")))
        favorites[1] = FavoritesEntity(songId = 1, timestamp = 7)
        lyrics[1] = LyricsEntity(songId = 1, content = "mine", source = LyricsOrigin.MANUAL)
        stats["1"] = SongEngagementEntity("1", playCount = 1)
        history += play("1", 3_000_000)
        preferences.setLyricsSyncOffset("1", -100)
    }

    @Test
    fun `a backup made while records wait takes them along, from phone to phone`() = runTest {
        val third = Phone("third phone")
        assertEquals(RestoreResult.Success, third.restore(phoneStillWaiting().backUp()))
        val phone = Phone("fourth phone")
        assertEquals(RestoreResult.Success, phone.restore(third.backUp()))

        phone.scan(otherLibrary + song(43, "Mine"), otherArtists)

        assertEquals(mapOf(41L to 1_700_000_000_000, 43L to 7L), phone.favorites.mapValues { it.value.timestamp })
        assertEquals(
            mapOf(41L to "[00:01.00]one", 42L to "two", 43L to "mine"), phone.lyrics.mapValues { it.value.content }
        )
        assertEquals(mapOf("41" to 5, "42" to 3, "43" to 1), phone.stats.mapValues { it.value.playCount })
        assertEquals(listOf(play("41", 1_000_000), play("42", 2_000_000), play("43", 3_000_000)), phone.history)
        assertEquals(mapOf("41" to 250, "43" to -100), phone.preferences.getLyricsSyncOffsets())
        assertEquals("a picture", File(phone.artists.single().customImageUri.orEmpty()).readText())
        assertEquals(emptyList<String>(), phone.waitingSections())
    }

    @Test
    fun `a failed restore puts back records that a backup took along, and a new one replaces them`() = runTest {
        val phone = Phone("third phone")
        phone.restore(phoneStillWaiting().backUp())
        assertTrue(phone.waitingSections().containsAll(listOf("favorites.json", "favorites.1.json")))
        val before = phone.state()
        val backup = oldPhone().backUp()

        phone.failingSection = BackupSection.PLAYBACK_HISTORY
        assertInstanceOf(RestoreResult.TotalFailure::class.java, phone.restore(backup))
        assertEquals(before, phone.state())

        phone.failingSection = null
        assertEquals(RestoreResult.Success, phone.restore(backup))
        phone.scan(otherLibrary + song(43, "Mine"), otherArtists)
        assertHasTheOldPhonesRecords(phone)
    }

    @Test
    fun `a backup restored into a scanned library reaches its songs at once`() = runTest {
        val backup = oldPhone().backUp()
        val phone = Phone("new phone").apply {
            library = otherLibrary
            artists = otherArtists
        }

        assertEquals(RestoreResult.Success, phone.restore(backup))

        assertHasTheOldPhonesRecords(phone)
    }

    @Test
    fun `lyrics the user saved before the song was matched stay`() = runTest {
        val backup = oldPhone().backUp()
        val phone = Phone("new phone")
        phone.restore(backup)
        phone.lyrics[41] = LyricsEntity(songId = 41, content = "mine", source = LyricsOrigin.MANUAL)
        phone.lyrics[42] = LyricsEntity(songId = 42, content = "from the file", source = LyricsOrigin.LOCAL_FILE)

        phone.scan(otherLibrary)

        assertEquals(listOf("mine", "from the file"), phone.lyrics.values.map { it.content })
    }

    @Test
    fun `an old backup never gives its records to a song that only has the same id`() = runTest {
        // Only the favorite describes its song; the id of "Two" is all the backup has.
        val backup = oldPhone().backUp(sharedSongTable = false)
        val phone = Phone("new phone")

        phone.restore(backup)
        phone.scan(otherLibrary, otherArtists)

        assertEquals(setOf(41L), phone.favorites.keys)
        assertEquals(setOf(41L), phone.lyrics.keys)
        assertEquals(setOf("41"), phone.stats.keys)
        assertEquals("41", phone.history.first().songId)
        assertTrue(isRestoredSongId(phone.history.last().songId))
        assertEquals(emptyList<String>(), phone.waitingSections())
    }

    /** Makes this one a PixelPlayerOSS backup: ids only, except for the [described] songs of its playlists. */
    private fun UnpackedBackup.withoutSongs(favorites: List<Long>, vararg described: SongSummary) = apply {
        payload(BackupSection.FAVORITES.key).writeText(gson.toJson(favorites.map { mapOf("songId" to it, "timestamp" to 5L) }))
        val songs = described.associate {
            it.id.toString() to BackupSongMetadata(it.title, it.artistName, it.albumName, it.duration)
        }
        payload(BackupSection.PLAYLISTS.key).writeText(gson.toJson(mapOf("songMetadata" to songs)))
    }

    @Test
    fun `likes known only by id survive a first scan that finds just some of the songs`() = runTest {
        val backup = oldPhone().backUp(sharedSongTable = false)
            .withoutSongs(favorites = listOf(1, 2, 3), song(1, "One"), song(4, "Deleted since"))
        val phone = Phone("same phone, reinstalled")

        phone.restore(backup)
        phone.scan(listOf(song(1, "One"), song(2, "Two")))
        assertEquals(setOf(1L, 2L), phone.favorites.keys)

        phone.scan(listOf(song(1, "One"), song(2, "Two"), song(3, "Three")))
        assertEquals(setOf(1L, 2L, 3L), phone.favorites.keys)
    }

    @Test
    fun `ids of an old backup are not trusted before one of its songs is here`() = runTest {
        val backup = oldPhone().backUp(sharedSongTable = false)
            .withoutSongs(favorites = listOf(1, 2), song(1, "One"))
        val phone = Phone("new phone")

        phone.restore(backup)
        // The music is copied days later. Until then the library is one song with the id of "Two".
        phone.scan(listOf(song(2, "Voice memo")))
        phone.scan(listOf(song(2, "Voice memo"), song(41, "One"), song(42, "Two")), otherArtists)

        assertEquals(setOf(41L), phone.favorites.keys)
        assertEquals(setOf(41L), phone.lyrics.keys)
        assertEquals(setOf("41"), phone.stats.keys)
        assertEquals("41", phone.history.first().songId)
        assertTrue(isRestoredSongId(phone.history.last().songId))
        assertEquals(emptyList<String>(), phone.waitingSections())
    }

    @Test
    fun `an old backup restores by id on the phone it was made on`() = runTest {
        val phone = oldPhone()
        val backup = phone.backUp(sharedSongTable = false)
        val before = phone.state()
        val artistsBefore = phone.artists
        phone.favorites.clear()
        phone.lyrics.clear()
        phone.stats.clear()
        phone.history = emptyList()

        phone.restore(backup)

        // A restored picture gets a file of its own, so its path changes but nothing else.
        val byContent = setOf("artists", "files")
        assertEquals(before - byContent, phone.state() - byContent)
        val picture = File(phone.artists.single().customImageUri.orEmpty())
        assertEquals("a picture", picture.readText())
        assertEquals(artistsBefore.map { it.copy(customImageUri = picture.path) }, phone.artists)
        assertEquals(emptyList<String>(), phone.waitingSections())
    }

    @Test
    fun `an old backup that describes no songs restores its ids as they are`() = runTest {
        val backup = oldPhone().backUp(sharedSongTable = false)
        backup.payload(BackupSection.FAVORITES.key).delete()
        val phone = Phone("new phone")

        phone.restore(backup)

        assertEquals(setOf(1L, 2L), phone.lyrics.keys)
        assertEquals(setOf("1", "2"), phone.stats.keys)
        assertEquals(listOf("1", "2"), phone.history.map { it.songId })
        assertEquals(mapOf("1" to 250), phone.preferences.getLyricsSyncOffsets())
    }

    @Test
    fun `a failed restore puts everything back, also what was still waiting from the last one`() = runTest {
        val phone = Phone("new phone")
        phone.restore(oldPhone().backUp())
        // Partly matched, with records of songs the library doesn't have and some of its own.
        phone.scan(listOf(song(42, "Two"), song(50, "Mine")), otherArtists)
        phone.favorites[50] = FavoritesEntity(songId = 50, timestamp = 7)
        phone.favorites[-9_000_000_000_042] = FavoritesEntity(songId = -9_000_000_000_042, timestamp = 8)
        phone.lyrics[99] = LyricsEntity(songId = 99, content = "of a song that is gone")
        phone.stats["99"] = SongEngagementEntity("99", playCount = 1)
        phone.preferences.setLyricsSyncOffset("99", -100)
        val before = phone.state()

        val otherBackup = Phone("third phone").apply {
            library = listOf(song(5, "Mine"), song(6, "Six"))
            favorites[6] = FavoritesEntity(songId = 6, timestamp = 9)
            lyrics[5] = LyricsEntity(songId = 5, content = "other lyrics")
            history = listOf(play("5", 3_000_000), play("6", 4_000_000))
            val picture = File(filesDir, "artist_art_3.jpg").apply { writeText("another picture") }
            artists = listOf(ArtistEntity(3, "Artist", trackCount = 2, customImageUri = picture.absolutePath))
        }.backUp()
        phone.failingSection = BackupSection.PLAYBACK_HISTORY
        assertInstanceOf(RestoreResult.TotalFailure::class.java, phone.restore(otherBackup))

        assertEquals(before, phone.state())
    }
}
