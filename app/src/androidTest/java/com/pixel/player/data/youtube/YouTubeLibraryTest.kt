package com.pixel.player.data.youtube

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.backup.model.BackupSection
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.database.AudioBookmarkEntity
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.PlaylistPreviewRow
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.SourceType
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.model.PlaybackQueueItemSnapshot
import com.pixel.player.data.model.PlaybackQueueSnapshot
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.MixExclusions
import com.pixel.player.data.preferences.MixPreferences
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.repository.FolderTreeBuilder
import com.pixel.player.data.repository.MusicRepositoryImpl
import com.pixel.player.data.youtube.library.YouTubeSongsBackup
import com.pixel.player.data.youtube.model.YouTubeAlbumRef
import com.pixel.player.data.youtube.model.YouTubeArtistRef
import com.pixel.player.data.youtube.model.YouTubeTrack
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import java.io.StringWriter
import kotlin.system.measureTimeMillis
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class YouTubeLibraryTest {

    private lateinit var db: PixelPlayerDatabase
    private lateinit var library: YouTubeLibrary
    private lateinit var repository: MusicRepositoryImpl
    private val repositoryScope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val preferOwnFiles = MutableStateFlow(true)
    private var savedQueue: PlaybackQueueSnapshot? = null

    private val track = YouTubeTrack(
        videoId = "dQw4w9WgXcQ",
        title = "Army of Me",
        artists = listOf(YouTubeArtistRef("BJÖRK", "UC_bjork"), YouTubeArtistRef("Skunk Anansie", "UC_skunk")),
        album = YouTubeAlbumRef("Post", "MPREb_post"),
        durationMs = 234_000,
        thumbnailUrl = "https://example.com/post.jpg",
        trackNumber = 1
    )
    private val otherTrack = track.copy(videoId = "aaaaaaaaaaa", title = "Hyperballad", trackNumber = 2)
    private val songId = YouTubeIds.songId(track.videoId)

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            PixelPlayerDatabase::class.java
        )
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        library = newLibrary()
        val userPreferences = mockk<UserPreferencesRepository> {
            every { allowedDirectoriesFlow } returns flowOf(emptySet())
            every { blockedDirectoriesFlow } returns flowOf(emptySet())
        }
        repository = MusicRepositoryImpl(
            context = ApplicationProvider.getApplicationContext(),
            userPreferencesRepository = userPreferences,
            playlistPreferencesRepository = mockk(),
            searchHistoryDao = db.searchHistoryDao(),
            musicDao = db.musicDao(),
            database = db,
            lyricsRepository = mockk(),
            songRepository = mockk(),
            favoritesDao = db.favoritesDao(),
            artistImageRepository = mockk(),
            folderTreeBuilder = FolderTreeBuilder(),
            localSongStoreProvider = { localSongStoreOf(db) },
            youTubeLibraryProvider = { library },
            repositoryScope = repositoryScope
        )
    }

    /** The repository keeps the excluded folders up to date in the background, as long as the app runs. */
    @After
    fun tearDown() {
        runBlocking { repositoryScope.coroutineContext.job.cancelAndJoin() }
        db.close()
    }

    /** One that has shown no page yet, as after a restart of the app. */
    private fun newLibrary(): YouTubeLibrary {
        val preferences = mockk<YouTubeMusicPreferences> {
            every { preferOwnFiles } returns this@YouTubeLibraryTest.preferOwnFiles
        }
        val userPreferences = mockk<UserPreferencesRepository> {
            coEvery { getLastPlaybackQueueSnapshotOnce() } answers { savedQueue }
        }
        return YouTubeLibrary(db.musicDao(), db.youTubeTrackDao(), preferences, { userPreferences }, youTubeAlbumsOf(db))
    }

    @Test
    fun aPlayedSongIsFoundByItsIdButNotListed() = runBlocking<Unit> {
        library.remember(library.toSong(track))
        library = newLibrary()

        val remembered = repository.getSongsByIdsOnce(listOf("$songId")).single()

        assertThat(remembered.title).isEqualTo("Army of Me")
        assertThat(remembered.artist).isEqualTo("BJÖRK, Skunk Anansie")
        assertThat(remembered.contentUriString).isEqualTo("youtube://dQw4w9WgXcQ")
        assertThat(remembered.isInLibrary).isFalse()
        assertThat(repository.getSong("$songId").first()).isEqualTo(remembered)
        assertThat(repository.getSongsByIds(listOf("$songId")).first()).containsExactly(remembered)
        assertThat(library.trackOf(remembered)).isEqualTo(track)

        assertThat(repository.getAllSongsOnce()).isEmpty()
        assertThat(repository.searchSongs("army").first()).isEmpty()
        assertThat(library.observeSavedIds().first()).isEmpty()

        db.engagementDao().upsertEngagement(SongEngagementEntity("$songId", playCount = 1, lastPlayedTimestamp = 5))
        db.engagementDao().deleteOrphanedEngagements()
        assertThat(db.engagementDao().getRecentlyPlayedSongs(10).map { it.songId }).containsExactly("$songId")
    }

    @Test
    fun savingMergesTheArtistWithTheLocalOneAndCanBeRepeated() = runBlocking<Unit> {
        storeSong(1L, "Jóga", artist = "Björk")

        library.save(listOf(library.toSong(track), library.toSong(otherTrack)))
        val saved = db.musicDao().getSongsByIdsListSimple(listOf(songId)).single()
        library.save(listOf(library.toSong(track)))

        assertThat(library.observeSavedIds().first())
            .containsExactly("$songId", "${YouTubeIds.songId(otherTrack.videoId)}")
        assertThat(saved.sourceType).isEqualTo(SourceType.YOUTUBE)
        assertThat(db.musicDao().getSongsByIdsListSimple(listOf(songId)).single()).isEqualTo(saved)
        val artist = db.musicDao().getAllArtistsListRaw().single { it.id == ArtistIds.forName("Björk") }
        assertThat(artist.name).isEqualTo("Björk")
        assertThat(artist.trackCount).isEqualTo(3)
        val album = db.musicDao().getAlbumById(YouTubeIds.albumId("MPREb_post")).first()!!
        assertThat(album.title).isEqualTo("Post")
        assertThat(album.songCount).isEqualTo(2)
        assertThat(repository.getSong("$songId").first()!!.isInLibrary).isTrue()
        assertThat(repository.searchSongs("army").first().map { it.id }).containsExactly("$songId")
    }

    @Test
    fun aLikeSavesAndRemovingKeepsTheHistory() = runBlocking<Unit> {
        library.remember(library.toSong(track))
        library = newLibrary()

        repository.setFavoriteStatus("$songId", isFavorite = true)

        assertThat(repository.getSong("$songId").first()!!.isFavorite).isTrue()
        assertThat(library.observeSavedIds().first()).containsExactly("$songId")
        db.localPlaylistDao().insertPlaylist(PlaylistEntity(id = "p", name = "P"), listOf("$songId", "99"))

        library.remove(listOf("$songId", "-7", "5"))

        assertThat(library.observeSavedIds().first()).isEmpty()
        assertThat(repository.getFavoriteSongIdsOnce()).isEmpty()
        assertThat(db.musicDao().getAllArtistsListRaw()).isEmpty()
        assertThat(repository.getSongsByIdsOnce(listOf("$songId")).single().isInLibrary).isFalse()
        assertThat(db.localPlaylistDao().observePlaylistPreviews().first())
            .containsExactly(PlaylistPreviewRow("p", 1, "$songId"))
    }

    @Test
    fun savedSongsSurviveSyncsRescansAndTheRemovalOfEveryAccount() = runBlocking<Unit> {
        storeSong(1L, "Local")
        storeSong(-5L, "Navidrome", SourceType.NAVIDROME)
        storeSong(-6L, "Jellyfin", SourceType.JELLYFIN)
        library.save(listOf(library.toSong(track)))
        repository.setFavoriteStatus("$songId", isFavorite = true)
        val musicDao = db.musicDao()

        musicDao.clearAllNavidromeSongs()
        musicDao.clearAllJellyfinSongs()
        musicDao.rebuildLocalMusicDataWithCrossRefs(emptyList(), emptyList(), emptyList(), emptyList())
        musicDao.deleteOrphanedAlbums()
        musicDao.deleteOrphanedArtists()

        assertThat(musicDao.getAllSongIds()).containsExactly(songId)
        val song = repository.getSong("$songId").first()!!
        assertThat(song.isFavorite).isTrue()
        assertThat(song.artists.map { it.name }).containsExactly("BJÖRK", "Skunk Anansie").inOrder()
        assertThat(musicDao.getSongsForArtistList(ArtistIds.forName("Skunk Anansie")).map { it.id }).containsExactly(songId)
    }

    @Test
    fun aLengthThePlayerFoundOutReachesTheSavedSong() = runBlocking<Unit> {
        val withoutLength = library.toSong(track.copy(durationMs = 0))
        library.save(listOf(withoutLength))

        library.remember(withoutLength.copy(duration = 234_000))

        assertThat(repository.getSong("$songId").first()!!.duration).isEqualTo(234_000)
    }

    @Test
    fun theOwnFileIsPlayedInPlaceOfTheStream() = runBlocking<Unit> {
        storeSong(1L, "Army of Me (Remastered)", artist = "Björk", duration = 235_000)
        storeSong(-5L, "Hyperballad", SourceType.NAVIDROME, artist = "Björk", duration = 234_000)

        assertThat(library.playable(listOf(track, otherTrack)).map(Song::id))
            .containsExactly("1", "${YouTubeIds.songId(otherTrack.videoId)}").inOrder()

        // An edited title is found by its new name.
        db.musicDao().updateSongMetadata(1L, "Hyperballad", null, null, null, null, null, null)
        assertThat(library.ownCopies(listOf(track, otherTrack)).mapValues { it.value.id })
            .containsExactly(otherTrack.videoId, "1")

        preferOwnFiles.value = false
        assertThat(library.playable(listOf(otherTrack)).single().contentUriString).isEqualTo("youtube://aaaaaaaaaaa")
    }

    @Test
    fun aPageOfTracksFindsItsFilesByIndexInALargeLibrary() = runBlocking<Unit> {
        insertParents("Artist")
        db.musicDao().insertSongs((1L..20_000L).map { songRow(it, "Song $it", duration = 200_000) })
        val page = (1..50).map { number ->
            track.copy(
                videoId = "video_%05d".format(number),
                title = "Song ${number * 300} (Official Video)",
                artists = listOf(YouTubeArtistRef("Artist")),
                album = null,
                durationMs = 200_000
            )
        }
        library.ownCopies(page)

        val elapsed = measureTimeMillis { assertThat(library.ownCopies(page)).hasSize(50) }

        val plan = db.openHelper.readableDatabase.query(
            "EXPLAIN QUERY PLAN SELECT id FROM songs WHERE title_key IN ('a', 'b') AND source_type = 0"
        ).use { cursor ->
            cursor.moveToFirst()
            cursor.getString(cursor.getColumnIndexOrThrow("detail"))
        }
        assertThat(plan).contains("index_songs_title_key_source_type")
        // Reading the library instead takes many times as long on any device.
        assertThat(elapsed).isLessThan(250)
    }

    private val post = track.copy(album = YouTubeAlbumRef("Post (Remastered)", "MPREb_post", artist = "Björk"))
    private val otherPost = otherTrack.copy(album = post.album)
    private val postAlbumId = YouTubeIds.albumId("MPREb_post")

    /** A file of the album [album]. Its id is also the one of the album when none is given. */
    private suspend fun storeAlbumFile(
        id: Long,
        album: String,
        artist: String = "Björk",
        albumId: Long = 100L + id,
        trackNumber: Int = 1,
        title: String = "File $id"
    ) {
        val artistId = ArtistIds.forName(artist)
        db.musicDao().insertArtists(listOf(ArtistEntity(artistId, artist, 0)))
        db.musicDao().insertAlbums(listOf(AlbumEntity(albumId, album, artist, artistId, "content://cover/$id", 0, 0, 0)))
        db.musicDao().insertSongs(
            listOf(
                songRow(id, title, artist = artist, duration = 234_000)
                    .copy(albumId = albumId, albumName = album, trackNumber = trackNumber)
            )
        )
        db.musicDao().insertSongArtistCrossRefs(listOf(SongArtistCrossRef(id, artistId, true)))
        db.musicDao().refreshAlbumSongCounts()
    }

    private suspend fun albumIdOf(songId: Long): Long = db.musicDao().getSongsByIdsListSimple(listOf(songId)).single().albumId

    private suspend fun albumIds(): List<Long> =
        db.musicDao().getAlbumsByIds(listOf(postAlbumId) + (100L..110L)).map { it.id }

    @Test
    fun savedSongsStandInTheUsersOwnAlbumAtTheirTrackNumber() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post", albumId = 101L, trackNumber = 2)

        library.save(listOf(library.toSong(post), library.toSong(otherPost.copy(trackNumber = 3))))

        val songs = db.musicDao().getSongsByAlbumId(101L).first()
        assertThat(songs.map { it.id })
            .containsExactly(songId, 1L, YouTubeIds.songId(otherTrack.videoId)).inOrder()
        assertThat(songs.map { it.albumName }.distinct()).containsExactly("Post")
        assertThat(albumIds()).containsExactly(101L)
        assertThat(db.musicDao().getAlbumById(101L).first()!!.songCount).isEqualTo(3)

        library.remove(songs.map { "${it.id}" })
        assertThat(albumIds()).containsExactly(101L)
        assertThat(db.musicDao().getAlbumById(101L).first()!!.songCount).isEqualTo(1)
    }

    @Test
    fun otherEditionsAndOtherArtistsKeepTheirOwnAlbums() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post (Deluxe Edition)")
        storeAlbumFile(2L, "Post", artist = "Paul Kelly")
        storeAlbumFile(3L, "Post", artist = "Various Artists")
        storeSong(-5L, "Navidrome", SourceType.NAVIDROME, artist = "Björk")

        library.save(listOf(library.toSong(post)))

        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)
    }

    @Test
    fun aCompilationIsFoundThoughNoneOfItsArtistsIsTheOneOfTheSong() = runBlocking<Unit> {
        storeAlbumFile(1L, "Trainspotting", artist = "Various Artists", albumId = 101L)
        val compilation = track.copy(album = YouTubeAlbumRef("Trainspotting", "MPREb_post", artist = "Various Artists"))

        library.save(listOf(library.toSong(compilation)))

        assertThat(albumIdOf(songId)).isEqualTo(101L)
    }

    @Test
    fun songsFollowFilesThatComeAfterThemAndOutliveThem() = runBlocking<Unit> {
        val settings = settingsWithoutSongs()
        val mixes = mockk<MixPreferences>(relaxed = true)
        val store = localSongStoreOf(db, youTubeAlbumsOf(db, settings, mixes))
        library.save(listOf(library.toSong(post), library.toSong(otherPost)))
        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)

        storeAlbumFile(1L, "Post", albumId = 101L)
        store.placeYouTubeSongs()
        store.placeYouTubeSongs()
        assertThat(albumIdOf(songId)).isEqualTo(101L)
        assertThat(albumIds()).containsExactly(101L)
        // What the user chose for the album comes along, once.
        coVerify(exactly = 1) { settings.movePinnedAlbums(mapOf(postAlbumId to setOf(101L))) }
        coVerify(exactly = 1) { mixes.moveExcludedAlbums(mapOf(postAlbumId to setOf(101L))) }

        // The file is tagged as another album now.
        storeAlbumFile(1L, "Debut", albumId = 102L)
        store.placeYouTubeSongs()
        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)
        assertThat(db.musicDao().getAlbumsByIds(listOf(postAlbumId)).single().title).isEqualTo("Post (Remastered)")
        assertThat(albumIds()).containsExactly(postAlbumId, 102L)

        storeAlbumFile(2L, "Post", albumId = 103L)
        store.placeYouTubeSongs()
        store.deleteSongs(listOf(2L))
        coVerify(exactly = 1) { settings.movePinnedAlbums(mapOf(103L to setOf(postAlbumId))) }
        storeAlbumFile(3L, "Post", albumId = 104L)
        store.placeYouTubeSongs()
        store.hideSongs(listOf(3L))
        coVerify(exactly = 1) { settings.movePinnedAlbums(mapOf(104L to setOf(postAlbumId))) }
        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)
        assertThat(db.musicDao().getSongsByAlbumId(postAlbumId).first()).hasSize(2)
    }

    @Test
    fun aRebuiltLibraryTakesItsSongsBackUnderTheNewAlbumId() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post", albumId = 101L)
        library.save(listOf(library.toSong(post)))
        val musicDao = db.musicDao()
        val file = musicDao.getSongsByIdsForSync(listOf(1L)).single()
        val album = musicDao.getAlbumsByIds(listOf(101L)).single()
        val artists = musicDao.getAllArtistsListRaw()

        // MediaStore gave the old id of the album to another one.
        musicDao.rebuildLocalMusicDataWithCrossRefs(
            listOf(file.copy(albumId = 105L), file.copy(id = 2L, albumId = 101L, albumName = "Debut")),
            listOf(album.copy(id = 105L), album.copy(id = 101L, title = "Debut")),
            artists,
            emptyList()
        )
        localSongStoreOf(db).placeYouTubeSongs()

        assertThat(albumIdOf(songId)).isEqualTo(105L)
        assertThat(musicDao.getSongsByAlbumId(101L).first().map { it.id }).containsExactly(2L)
    }

    /** As if every song had been saved long ago. */
    private fun letTimePass() =
        db.openHelper.writableDatabase.execSQL("UPDATE songs SET date_added = 1 WHERE source_type = ${SourceType.YOUTUBE}")

    @Test
    fun aFileTakesThePlaceOfTheSavedSongUnlessSomethingNamesThat() = runBlocking<Unit> {
        val otherId = YouTubeIds.songId(otherPost.videoId)
        val missing = post.copy(videoId = "mmmmmmmmmmm", title = "Isobel")
        val missingId = YouTubeIds.songId(missing.videoId)
        val store = localSongStoreOf(db)
        library.save(listOf(post, otherPost, missing).map(library::toSong))
        db.favoritesDao().setFavorite(FavoritesEntity(otherId))
        letTimePass()
        storeAlbumFile(1L, "Post", albumId = 101L, title = "Army of Me")
        storeAlbumFile(2L, "Post", albumId = 101L, title = "Hyperballad")

        store.placeYouTubeSongs()

        assertThat(library.observeSavedIds().first()).containsExactly("$otherId", "$missingId")
        assertThat(db.musicDao().getSongsByAlbumId(101L).first().map { it.id }).containsExactly(1L, 2L, missingId)
        assertThat(db.musicDao().getAlbumById(101L).first()!!.songCount).isEqualTo(3)
        assertThat(albumIdOf(otherId)).isEqualTo(postAlbumId)
        // The history still has it.
        assertThat(repository.getSongsByIdsOnce(listOf("$songId")).single().title).isEqualTo("Army of Me")

        db.favoritesDao().removeFavorite(otherId)
        store.placeYouTubeSongs()
        assertThat(library.observeSavedIds().first()).containsExactly("$missingId")
        assertThat(albumIds()).containsExactly(101L)
    }

    @Test
    fun aCopyStaysWhileAPinTheQueueOrAMixChoiceNamesItAndRightAfterItWasSaved() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post", albumId = 101L, title = "Army of Me")
        library.save(listOf(library.toSong(post)))
        localSongStoreOf(db).placeYouTubeSongs()
        // The like it may have been saved for comes next.
        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)
        letTimePass()

        val pinned = settingsWithoutSongs().apply { every { homePinsFlow } returns flowOf(listOf(HomePin.Song("$songId"))) }
        localSongStoreOf(db, youTubeAlbumsOf(db, pinned)).placeYouTubeSongs()
        val queued = settingsWithoutSongs().apply {
            coEvery { getLastPlaybackQueueSnapshotOnce() } returns
                PlaybackQueueSnapshot(listOf(PlaybackQueueItemSnapshot("$songId", "youtube://${post.videoId}")))
        }
        localSongStoreOf(db, youTubeAlbumsOf(db, queued)).placeYouTubeSongs()
        val mixes = mockk<MixPreferences> { coEvery { mixExclusions() } returns MixExclusions(songIds = setOf("$songId")) }
        localSongStoreOf(db, youTubeAlbumsOf(db, mixes = mixes)).placeYouTubeSongs()
        assertThat(albumIdOf(songId)).isEqualTo(postAlbumId)

        localSongStoreOf(db).placeYouTubeSongs()
        assertThat(library.observeSavedIds().first()).isEmpty()
    }

    @Test
    fun aSongSavedWithoutItsAlbumJoinsOnceItsPageTold() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post", albumId = 101L)
        library.save(listOf(library.toSong(track.copy(album = null))))
        assertThat(albumIdOf(songId)).isNotEqualTo(101L)

        library.save(listOf(library.toSong(post)))

        assertThat(albumIdOf(songId)).isEqualTo(101L)
    }

    @Test
    fun aRestoredSongFindsTheAlbumOfThisPhone() = runBlocking<Unit> {
        storeAlbumFile(1L, "Post", albumId = 101L)
        library.save(listOf(library.toSong(post)))
        val backup = YouTubeSongsBackup(db.musicDao(), db.youTubeTrackDao(), { library })
        val sections = setOf(BackupSection.FAVORITES, BackupSection.PLAYLISTS)
        val payload = StringWriter().also { backup.write(emptySet(), sections, it) }.toString()

        db.clearAllTables()
        library = newLibrary()
        storeAlbumFile(7L, "Post", albumId = 107L)
        backup.restore(payload.reader(), emptySet(), sections) {}

        assertThat(albumIdOf(songId)).isEqualTo(107L)
    }

    @Test
    fun whatTheUserHasOfAnAlbumFollowsFilesAndSavedSongs() = runBlocking<Unit> {
        preferOwnFiles.value = false
        val album = listOf(post, otherPost)
        assertThat(library.observeOwned(album).first()).isEmpty()

        storeSong(1L, "Army of Me", artist = "Björk", duration = 234_000)
        assertThat(library.observeOwned(album).first()).containsExactly(post.videoId)

        library.save(listOf(library.toSong(otherPost)))
        assertThat(library.observeOwned(album).first()).containsExactly(post.videoId, otherPost.videoId)
        library.remove(listOf("${YouTubeIds.songId(otherPost.videoId)}"))
        db.musicDao().deleteSongsAndRelatedData(listOf(1L))
        assertThat(library.observeOwned(album).first()).isEmpty()
    }

    @Test
    fun albumsAreFoundByIndex() = runBlocking<Unit> {
        fun planOf(query: String): String = db.openHelper.readableDatabase.query("EXPLAIN QUERY PLAN $query").use { cursor ->
            List(cursor.count) {
                cursor.moveToNext()
                cursor.getString(cursor.getColumnIndexOrThrow("detail"))
            }.joinToString()
        }

        assertThat(planOf("SELECT id FROM albums WHERE title_key IN ('a', 'b')")).contains("index_albums_title_key")
        val saved = planOf(
            "SELECT youtube_tracks.* FROM songs CROSS JOIN youtube_tracks ON youtube_tracks.song_id = songs.id " +
                "WHERE songs.source_type = 7 AND youtube_tracks.album_browse_id IS NOT NULL"
        )
        assertThat(saved).contains("source_type=?")
        assertThat(saved).doesNotContain("SCAN")
    }

    @Test
    fun aQueuedSongCanBeLikedAfterARestartAndAnUnknownOneCannot() = runBlocking<Unit> {
        library.toSong(track)
        library.rememberQueue(
            listOf(
                PlaybackQueueItemSnapshot("$songId", "youtube://${track.videoId}", title = "Army of Me", artist = "Björk"),
                PlaybackQueueItemSnapshot("${YouTubeIds.songId(otherTrack.videoId)}", "youtube://${otherTrack.videoId}", "Hyperballad"),
                PlaybackQueueItemSnapshot("5", "content://media/external/audio/media/5", title = "Local")
            )
        )
        library = newLibrary()

        assertThat(repository.setFavoriteStatus("$songId", isFavorite = true)).isTrue()
        assertThat(library.trackOf(repository.getSong("$songId").first()!!)).isEqualTo(track)
        assertThat(rememberedIds()).containsExactly(songId, YouTubeIds.songId(otherTrack.videoId))

        val unknown = "${YouTubeIds.songId("unknownsong")}"
        assertThat(library.saveByIds(listOf(unknown, "$songId", "5"))).containsExactly(unknown)
        assertThat(repository.setFavoriteStatus(unknown, isFavorite = true)).isFalse()
        assertThat(repository.getFavoriteSongIdsOnce()).containsExactly("$songId")
    }

    @Test
    fun aBackupBringsTheSavedAndPlayedSongsItsSectionsNameBack() = runBlocking<Unit> {
        val playedId = YouTubeIds.songId(otherTrack.videoId)
        val unrelated = track.copy(videoId = "bbbbbbbbbbb", title = "Isobel")
        val backup = YouTubeSongsBackup(db.musicDao(), db.youTubeTrackDao(), { library })
        assertThat(backup.hasSongs()).isFalse()
        library.save(listOf(library.toSong(track), library.toSong(unrelated)))
        library.remember(library.toSong(otherTrack))
        assertThat(backup.hasSongs()).isTrue()
        val sections = setOf(BackupSection.FAVORITES, BackupSection.PLAYBACK_HISTORY)
        val payload = StringWriter().also { backup.write(setOf(songId, playedId), sections, it) }.toString()
        assertThat(payload).doesNotContain(unrelated.videoId)

        db.clearAllTables()
        library = newLibrary()
        var newIds = emptyList<String>()
        backup.restore(payload.reader(), setOf(playedId), sections) { newIds = it }
        assertThat(library.observeSavedIds().first()).isEmpty()
        assertThat(rememberedIds()).containsExactly(playedId)
        backup.restore(payload.reader(), setOf(songId, playedId), sections) { newIds = it }

        assertThat(newIds).containsExactly("$songId")
        assertThat(library.observeSavedIds().first()).containsExactly("$songId")
        assertThat(library.trackOf(repository.getSong("$songId").first()!!)).isEqualTo(track)
        assertThat(repository.getSongsByIdsOnce(listOf("$playedId")).single().title).isEqualTo("Hyperballad")

        backup.undoRestore(newIds)
        assertThat(library.observeSavedIds().first()).isEmpty()
    }

    @Test
    fun aClearedHistoryLeavesOnlySongsThatSomethingStillNames() = runBlocking<Unit> {
        val tracks = List(7) { track.copy(videoId = "video_%05d".format(it)) }
        val ids = tracks.map { YouTubeIds.songId(it.videoId) }
        library.remember(tracks.map(library::toSong))
        library.save(listOf(library.toSong(tracks[0])))
        db.localPlaylistDao().insertPlaylist(PlaylistEntity(id = "p", name = "P"), listOf("${ids[1]}"))
        db.favoritesDao().setFavorite(FavoritesEntity(ids[2]))
        db.audioBookmarkDao().insertAll(
            listOf(
                AudioBookmarkEntity(
                    songId = "${ids[3]}", songTitle = "", artistName = "", albumArtUri = null, title = "", timestampMs = 0
                )
            )
        )
        savedQueue = PlaybackQueueSnapshot(listOf(PlaybackQueueItemSnapshot("${ids[4]}", "youtube://${tracks[4].videoId}")))
        db.engagementDao().upsertEngagements(ids.takeLast(2).map { SongEngagementEntity("$it", 1, 0, 5) })

        library.forgetUnreferenced()
        assertThat(rememberedIds()).containsExactlyElementsIn(ids)

        db.engagementDao().replaceAll(listOf(SongEngagementEntity("${ids[5]}", 1, 0, 5)))
        library.forgetUnreferenced()
        assertThat(rememberedIds()).containsExactlyElementsIn(ids.take(6))

        db.engagementDao().clearAllEngagements()
        library.forgetUnreferenced()
        assertThat(rememberedIds()).containsExactlyElementsIn(ids.take(5))
    }

    @Test
    fun theOldestPlayedSongsMakeRoomOnceThereAreTooMany() = runBlocking<Unit> {
        library.save(listOf(library.toSong(track)))
        val old = List(5_000) { track.copy(videoId = "video_%05d".format(it)) }
        db.youTubeTrackDao().upsertAll(
            listOf(track.toEntity(rememberedAt = 0)) + old.mapIndexed { index, it -> it.toEntity(rememberedAt = 1L + index) }
        )
        // Being in the history doesn't keep a song here.
        db.engagementDao().upsertEngagement(SongEngagementEntity("${YouTubeIds.songId(old[0].videoId)}", 1, 0, 5))

        library.remember(library.toSong(otherTrack))

        val kept = rememberedIds()
        assertThat(kept.size).isAtMost(5_000)
        assertThat(kept).containsAtLeast(songId, YouTubeIds.songId(otherTrack.videoId), YouTubeIds.songId(old.last().videoId))
        assertThat(kept).doesNotContain(YouTubeIds.songId(old[0].videoId))
    }

    private fun rememberedIds(): List<Long> =
        db.openHelper.readableDatabase.query("SELECT song_id FROM youtube_tracks").use { cursor ->
            List(cursor.count) { cursor.moveToNext(); cursor.getLong(0) }
        }

    private suspend fun storeSong(
        id: Long,
        title: String,
        sourceType: Int = SourceType.LOCAL,
        artist: String = "Artist",
        duration: Long = 200_000
    ) {
        insertParents(artist)
        db.musicDao().insertSongs(listOf(songRow(id, title, sourceType, artist, duration)))
        db.musicDao().insertSongArtistCrossRefs(listOf(SongArtistCrossRef(id, ArtistIds.forName(artist), true)))
    }

    private suspend fun insertParents(artist: String) {
        val artistId = ArtistIds.forName(artist)
        db.musicDao().insertArtists(listOf(ArtistEntity(artistId, artist, 0)))
        db.musicDao().insertAlbums(listOf(AlbumEntity(artistId, "Album of $artist", artist, artistId, null, 0, 0, 0)))
    }

    private fun songRow(
        id: Long,
        title: String,
        sourceType: Int = SourceType.LOCAL,
        artist: String = "Artist",
        duration: Long = 200_000
    ) = SongEntity(
        id = id,
        title = title,
        artistName = artist,
        artistId = ArtistIds.forName(artist),
        albumName = "Album of $artist",
        albumId = ArtistIds.forName(artist),
        contentUriString = when (sourceType) {
            SourceType.NAVIDROME -> "navidrome://account/$id"
            SourceType.JELLYFIN -> "jellyfin://$id"
            else -> "content://media/external/audio/media/$id"
        },
        albumArtUriString = null,
        duration = duration,
        genre = null,
        filePath = "/music/$id.mp3",
        parentDirectoryPath = "/music",
        sourceType = sourceType
    )
}
