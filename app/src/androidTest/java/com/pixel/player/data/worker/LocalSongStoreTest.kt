package com.pixel.player.data.worker

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.cue.cueTrackId
import com.pixel.player.data.database.AlbumEntity
import com.pixel.player.data.database.ArtistEntity
import com.pixel.player.data.database.AudioBookmarkEntity
import com.pixel.player.data.database.FavoritesEntity
import com.pixel.player.data.database.LyricsEntity
import com.pixel.player.data.database.LyricsLookupEntity
import com.pixel.player.data.database.LyricsOrigin
import com.pixel.player.data.database.PixelPlayerDatabase
import com.pixel.player.data.database.PlaybackEventEntity
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.SongArtistCrossRef
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.database.SongEntity
import com.pixel.player.data.database.TransitionRuleEntity
import com.pixel.player.data.model.TransitionSettings
import com.pixel.player.utils.LocalArtworkUri
import com.pixel.player.data.youtube.localSongStoreOf
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LocalSongStoreTest {
    private lateinit var database: PixelPlayerDatabase
    private lateinit var store: LocalSongStore

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .build()
        store = localSongStoreOf(database)
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun aDeletedSongHandsEverythingToTheOnlyMatchingSong() = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"), song(3L, "Other"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L, timestamp = 10L))
        playlist("copied", "1", "3")
        playlist("both", "3", "1", "2")
        database.engagementDao().upsertEngagements(
            listOf(
                SongEngagementEntity("1", playCount = 5, totalPlayDurationMs = 500L, lastPlayedTimestamp = 50L),
                SongEngagementEntity("2", playCount = 2, totalPlayDurationMs = 200L, lastPlayedTimestamp = 20L)
            )
        )
        database.playbackEventDao().insert(event("1"))
        database.audioBookmarkDao().insertBookmark(bookmark("1"))
        database.transitionDao().setRule(rule("copied", from = "1", to = "3"))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        assertThat(store.relinkDeletedSongs()).containsExactly(1L, 2L)

        assertThat(database.musicDao().getFavoriteStatus(2L)).isTrue()
        assertThat(database.favoritesDao().getAllFavoritesOnce()).containsExactly(FavoritesEntity(2L, timestamp = 10L))
        assertThat(playlistSongs("copied")).containsExactly("2", "3").inOrder()
        // The new song was already in this one, so it isn't listed twice.
        assertThat(playlistSongs("both")).containsExactly("3", "2").inOrder()
        assertThat(database.engagementDao().getAllEngagements())
            .containsExactly(SongEngagementEntity("2", 7, 700L, 50L))
        assertThat(database.playbackEventDao().getDistinctSongIds()).containsExactly("2")
        assertThat(database.audioBookmarkDao().getAllBookmarksOnce().map { it.songId }).containsExactly("2")
        assertThat(database.transitionDao().getAllRulesOnce().map { it.fromTrackId to it.toTrackId })
            .containsExactly("2" to "3")
        assertThat(store.getRemovedSongs()).isEmpty()
    }

    @Test
    fun aConvertedSongAddsItsDataToWhatTheNewFileAlreadyHas(): Unit = runBlocking {
        addSongs(
            song(1L, "Song").copy(filePath = "/storage/emulated/0/Music/Song.flac"),
            song(2L, "Retagged").copy(filePath = "/storage/emulated/0/Music/Song.opus")
        )
        database.favoritesDao().setFavorite(FavoritesEntity(1L, timestamp = 10L))
        database.favoritesDao().setFavorite(FavoritesEntity(2L, timestamp = 20L))
        playlist("list", "1")
        database.engagementDao().upsertEngagements(
            listOf(
                SongEngagementEntity("1", playCount = 5, totalPlayDurationMs = 500L, lastPlayedTimestamp = 50L),
                SongEngagementEntity("2", playCount = 2, totalPlayDurationMs = 200L, lastPlayedTimestamp = 80L)
            )
        )
        database.playbackEventDao().insert(event("1"))

        assertThat(store.relinkDeletedSongs()).isEmpty()
        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        assertThat(store.relinkDeletedSongs()).containsExactly(1L, 2L)

        assertThat(database.favoritesDao().getAllFavoritesOnce()).containsExactly(FavoritesEntity(2L, timestamp = 20L))
        assertThat(playlistSongs("list")).containsExactly("2")
        assertThat(database.engagementDao().getAllEngagements())
            .containsExactly(SongEngagementEntity("2", 7, 700L, 80L))
        assertThat(database.playbackEventDao().getDistinctSongIds()).containsExactly("2")
    }

    @Test
    fun aPlaylistEntryLostLongAgoIsRepairedByTheConvertedFile(): Unit = runBlocking {
        addSongs(song(1L, "Song").copy(filePath = "/storage/emulated/0/Music/Song.flac"))
        playlist("list", "1")
        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)), nowMs = 0L)
        store.forgetLongDeletedSongs(otherUsedIds = emptySet())

        addSongs(song(2L, "Retagged").copy(filePath = "/storage/emulated/0/Music/Song.opus"))
        store.relinkDeletedSongs()

        assertThat(playlistSongs("list")).containsExactly("2")
        assertThat(store.getRemovedSongs()).isEmpty()
    }

    @Test
    fun aSongThatMovesToAnotherIdKeepsItsPlaceAmongTheLikedSongs(): Unit = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"), song(3L, "Other"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L, timestamp = 10L))
        database.favoritesDao().setFavorite(FavoritesEntity(3L, timestamp = 30L))
        database.favoritesDao().saveCustomOrder(listOf(3L, 1L))
        database.favoritesDao().setFavorite(FavoritesEntity(2L, timestamp = 20L))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        assertThat(store.relinkDeletedSongs()).containsExactly(1L, 2L)

        assertThat(database.favoritesDao().getAllFavoritesOnce()).containsExactly(
            FavoritesEntity(3L, timestamp = 30L, customPosition = 1),
            FavoritesEntity(2L, timestamp = 20L, customPosition = 2)
        )
    }

    @Test
    fun aLikeThatMovesToAnUnlikedSongLeavesItsPlace(): Unit = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"), song(3L, "Other"))
        val favorites = database.favoritesDao()
        listOf(2L, 3L).forEach { favorites.setFavorite(FavoritesEntity(it, timestamp = 10L)) }
        favorites.saveCustomOrder(listOf(3L, 2L))
        favorites.removeFavorite(2L)
        favorites.setFavorite(FavoritesEntity(1L, timestamp = 20L))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        assertThat(store.relinkDeletedSongs()).containsExactly(1L, 2L)

        assertThat(favorites.getAllFavoritesOnce()).containsExactly(
            FavoritesEntity(3L, timestamp = 10L, customPosition = 1),
            FavoritesEntity(2L, timestamp = 20L, customPosition = 2)
        )
    }

    @Test
    fun aDeletedSongWithTwoCandidatesKeepsItsData(): Unit = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"), song(3L, "Song"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))

        assertThat(store.relinkDeletedSongs()).isEmpty()
        assertThat(database.favoritesDao().getFavoriteSongIdsOnce()).containsExactly(1L)
    }

    @Test
    fun rejectedLyricsStayRejectedUnderTheNewId() = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"))
        database.lyricsDao().insertLookup(LyricsLookupEntity(1L, rejectedContent = "11,12"))
        database.lyricsDao().insertLookup(LyricsLookupEntity(2L, missedQuery = "Song", rejectedContent = "12,13"))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        store.relinkDeletedSongs()

        val lookup = requireNotNull(database.lyricsDao().getLookup(2L))
        assertThat(lookup.rejectedContent.split(',')).containsExactly("11", "12", "13")
        assertThat(lookup.missedQuery).isEqualTo("Song")
        assertThat(database.lyricsDao().getLookup(1L)).isNull()
    }

    @Test
    fun lyricsTheUserChoseReplaceTheOnesFoundForTheCopy() = runBlocking {
        addSongs(song(1L, "Song"), song(2L, "Song"))
        database.lyricsDao().insert(LyricsEntity(1L, "Typed by hand", source = LyricsOrigin.MANUAL))
        database.lyricsDao().insert(LyricsEntity(2L, "Found online", source = LyricsOrigin.REMOTE))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)))
        store.relinkDeletedSongs()

        assertThat(database.lyricsDao().getLyrics(2L)?.content).isEqualTo("Typed by hand")
    }

    @Test
    fun movedIdsStayNotedForWhatIsStoredOutsideTheDatabase() = runBlocking {
        addSongs(song(1L, "First"), song(2L, "Second"))

        store.applyChanges(LocalSongChanges(hiddenIds = setOf(1L, 2L), newIds = mapOf(1L to 2L, 2L to 1L)))

        val moves = database.localSongDao().getSongIdMoves()
        assertThat(moves.map { Triple(it.title, it.oldId, it.newId) })
            .containsExactly(Triple("First", 1L, 2L), Triple("Second", 2L, 1L))
        assertThat(moves.map { it.batch }.distinct()).hasSize(1)
    }

    @Test
    fun aLongDeletedSongLosesLikeAndLyricsButKeepsItsIdWhileSomethingNamesIt(): Unit = runBlocking {
        addSongs(song(1L, "Listed"), song(2L, "In settings"), song(3L, "Unused"))
        for (id in 1L..3L) {
            database.favoritesDao().setFavorite(FavoritesEntity(id))
            database.lyricsDao().insert(LyricsEntity(id, "Lyrics"))
        }
        playlist("list", "1")
        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L, 2L, 3L)), nowMs = 0L)

        store.forgetLongDeletedSongs(otherUsedIds = setOf(2L))

        assertThat(database.favoritesDao().getAllFavoritesOnce()).isEmpty()
        assertThat(database.lyricsDao().getAllSongIds()).isEmpty()
        assertThat(store.getRemovedSongs().map { it.songId }).containsExactly(1L, 2L)
        assertThat(playlistSongs("list")).containsExactly("1")
    }

    @Test
    fun aSongThatCameBackIsNotForgottenWithTheDeletedOnes(): Unit = runBlocking {
        addSongs(song(1L, "Song"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))
        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)), nowMs = 0L)
        addSongs(song(1L, "Song"))

        store.forgetLongDeletedSongs(otherUsedIds = emptySet())

        assertThat(database.musicDao().getSongByIdOnce(1L)).isNotNull()
        assertThat(database.musicDao().getFavoriteStatus(1L)).isTrue()
    }

    @Test
    fun aSongDeletedInTheAppIsNotRelinkedToACopy() = runBlocking {
        addSongs(song(1L, "Song"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))

        database.musicDao().deleteSongsAndRelatedData(listOf(1L))
        addSongs(song(2L, "Song"))

        assertThat(store.relinkDeletedSongs()).isEmpty()
        assertThat(database.favoritesDao().getAllFavoritesOnce()).isEmpty()
    }

    @Test
    fun aSongWhoseIdNamesAnotherFileGivesItUpAndIsFoundLater(): Unit = runBlocking {
        addSongs(song(1L, "Song"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))

        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L), reusedIds = setOf(1L)))
        addSongs(song(1L, "Unrelated"))
        assertThat(database.musicDao().getFavoriteStatus(1L)).isFalse()

        addSongs(song(8L, "Song"))
        assertThat(store.relinkDeletedSongs().values).containsExactly(8L)
        assertThat(database.favoritesDao().getFavoriteSongIdsOnce()).containsExactly(8L)
    }

    @Test
    fun customArtistImagesSurviveHidingButNotRealRemoval() = runBlocking {
        addSongs(song(1L, "Song"))
        database.musicDao().updateArtistCustomImage(ARTIST_ID, "/files/artist.jpg")

        database.musicDao().hideSongsKeepingUserData(listOf(1L))
        assertThat(database.musicDao().getArtistCustomImage(ARTIST_ID)).isEqualTo("/files/artist.jpg")

        addSongs(song(1L, "Song"))
        database.musicDao().deleteSongsAndRelatedData(listOf(1L))
        assertThat(database.musicDao().getAllArtistsListRaw()).isEmpty()
    }

    @Test
    fun aHiddenSongIsOutOfTheLibraryButKeepsWhatTheUserDidWithIt(): Unit = runBlocking {
        addSongs(song(1L, "Recording"), song(2L, "Other"))
        database.favoritesDao().setFavorite(FavoritesEntity(1L))
        database.lyricsDao().insert(LyricsEntity(1L, "Lyrics"))
        playlist("list", "1", "2")

        store.hideSongs(listOf(1L), nowMs = 5L)

        assertThat(database.musicDao().getAllSongs().first().map { it.id }).containsExactly(2L)
        assertThat(database.musicDao().getAlbumById(10L).first()?.songCount).isEqualTo(1)
        assertThat(store.hiddenSongs.first().map { it.songId to it.hiddenAt }).containsExactly(1L to 5L)
        assertThat(database.favoritesDao().getFavoriteSongIdsOnce()).containsExactly(1L)
        assertThat(database.lyricsDao().getLyrics(1L)?.content).isEqualTo("Lyrics")
        assertThat(playlistSongs("list")).containsExactly("1", "2").inOrder()
        assertThat(database.musicDao().getAllLocalSongSummaries().map { it.id }).containsExactly(1L, 2L)

        store.showSongs(listOf(1L))
        assertThat(store.hiddenSongs.first()).isEmpty()
        addSongs(song(1L, "Recording"))
        assertThat(database.musicDao().getFavoriteStatus(1L)).isTrue()
        assertThat(store.getRemovedSongs()).isEmpty()
    }

    @Test
    fun aScanThatListedTheSongBeforeItWasHiddenDoesNotBringItBack(): Unit = runBlocking {
        addSongs(song(1L, "Recording"))
        store.hideSongs(listOf(1L))

        addSongs(song(1L, "Recording"), song(2L, "Other"))
        assertThat(database.musicDao().getAllSongIds()).containsExactly(2L)

        val songs = listOf(song(1L, "Recording"), song(2L, "Other"))
        database.musicDao().rebuildLocalMusicDataWithCrossRefs(
            songs = songs,
            albums = listOf(AlbumEntity(10L, "Album", "Artist", ARTIST_ID, null, 2, 1L, 2020)),
            artists = listOf(ArtistEntity(ARTIST_ID, "Artist", 2)),
            crossRefs = songs.map { SongArtistCrossRef(it.id, ARTIST_ID, isPrimary = true) }
        )
        assertThat(database.musicDao().getAllSongIds()).containsExactly(2L)
        assertThat(store.hiddenSongs.first().map { it.songId }).containsExactly(1L)
    }

    @Test
    fun aHiddenSongStaysHiddenUnderANewId(): Unit = runBlocking {
        addSongs(song(1L, "Recording"), song(2L, "Copied"))
        store.hideSongs(listOf(1L, 2L), nowMs = 5L)

        // One file got another id in MediaStore, the other was deleted and copied back.
        store.applyChanges(LocalSongChanges(newIds = mapOf(1L to 11L), deletedIds = setOf(2L)))
        addSongs(song(11L, "Recording"), song(12L, "Copied"))
        store.relinkDeletedSongs()

        assertThat(database.musicDao().getAllSongIds()).isEmpty()
        assertThat(store.hiddenSongs.first().map { it.songId to it.hiddenAt }).containsExactly(11L to 5L, 12L to 5L)
    }

    @Test
    fun aHiddenSongWithoutAFileIsOnlyLeftOutOfTheList(): Unit = runBlocking {
        addSongs(song(1L, "Recording"))
        store.hideSongs(listOf(1L), nowMs = 5L)
        store.applyChanges(LocalSongChanges(deletedIds = setOf(1L)), nowMs = 9L)

        assertThat(store.hiddenSongs.first()).isEmpty()
        assertThat(store.getAllHiddenSongs().map { it.songId to it.hiddenAt }).containsExactly(1L to 5L)

        store.hideSongs(listOf(1L), nowMs = 7L)
        val hidden = store.getAllHiddenSongs().single()
        assertThat(hidden.hiddenAt).isEqualTo(7L)
        assertThat(hidden.deletedAt).isEqualTo(9L)

        store.showSongs(listOf(1L))
        assertThat(store.getAllHiddenSongs()).isEmpty()
    }

    @Test
    fun aThousandSongsAreHiddenAndShownAtOnce(): Unit = runBlocking {
        val ids = 1L..1_100L
        addSongs(*ids.map { song(it, "Song $it") }.toTypedArray())

        store.hideSongs(ids.toList())
        assertThat(database.musicDao().getSongCountOnce()).isEqualTo(0)
        assertThat(store.hiddenSongs.first()).hasSize(1_100)

        store.showSongs(ids.toList())
        assertThat(store.getHiddenSongIds()).isEmpty()
        assertThat(store.getRemovedSongs()).hasSize(1_100)
    }

    @Test
    fun aHiddenCueTrackIsNotComparedWithMediaStore(): Unit = runBlocking {
        val id = cueTrackId("sheet|image|1")
        addSongs(song(id, "Track").copy(cueStartMs = 0L, cueEndMs = 1_000L))

        store.hideSongs(listOf(id))

        assertThat(store.getRemovedSongs()).isEmpty()
        assertThat(store.hiddenSongs.first().map { it.songId }).containsExactly(id)
    }

    @Test
    fun theTracksOfARenamedSheetKeepTheirLikesPlaylistsAndHiddenMark(): Unit = runBlocking {
        val image = "/storage/emulated/0/Music/album.flac"
        fun track(sheet: String, number: Int) =
            song(cueTrackId("$sheet|album.flac|$number"), "Track $number").copy(
                contentUriString = "content://media/external/audio/media/77",
                filePath = image,
                duration = 1_000L,
                cueStartMs = number * 1_000L,
                cueEndMs = number * 1_000L + 1_000L
            )
        fun scanned(track: SongEntity) = RawSongData(
            id = track.id, albumId = 10L, artistId = ARTIST_ID, filePath = image,
            parentDir = track.parentDirectoryPath, mimeType = null, title = track.title, artist = "Artist",
            album = "Album", albumArtist = null, duration = track.duration, trackNumber = 0, discNumber = null,
            year = 0, dateAdded = 1L, dateModified = 1L, genre = null,
            cueStartMs = track.cueStartMs, cueEndMs = track.cueEndMs, cueImageId = 77L
        )
        val old = listOf(track("old.cue", 1), track("old.cue", 2))
        val new = listOf(track("new.cue", 1), track("new.cue", 2))
        addSongs(*old.toTypedArray())
        database.favoritesDao().setFavorite(FavoritesEntity(old[0].id, timestamp = 10L))
        playlist("list", old[0].id.toString())
        store.hideSongs(listOf(old[1].id), nowMs = 5L)

        assertThat(store.reconcileCueTracks(new.map(::scanned))).isTrue()
        addSongs(new[0])

        assertThat(database.musicDao().getSongByIdOnce(old[0].id)).isNull()
        assertThat(database.musicDao().getSongByIdOnce(new[0].id)?.isFavorite).isTrue()
        assertThat(playlistSongs("list")).containsExactly(new[0].id.toString())
        assertThat(store.getAllHiddenSongs().map { it.songId to it.hiddenAt }).containsExactly(new[1].id to 5L)
        assertThat(store.reconcileCueTracks(new.map(::scanned))).isFalse()
    }

    @Test
    fun aHiddenCueAlbumStaysHiddenWhenItsFolderMoves(): Unit = runBlocking {
        val oldId = cueTrackId("/storage/emulated/0/Music/Old/album.cue|album.flac|1")
        val newId = cueTrackId("/storage/emulated/0/Music/New/album.cue|album.flac|1")
        addSongs(
            song(oldId, "Track").copy(
                contentUriString = "content://media/external/audio/media/77",
                filePath = "/storage/emulated/0/Music/Old/album.flac",
                duration = 1_000L, cueStartMs = 0L, cueEndMs = 1_000L
            )
        )
        playlist("list", oldId.toString())
        store.hideSongs(listOf(oldId), nowMs = 5L)
        val moved = RawSongData(
            id = newId, albumId = 10L, artistId = ARTIST_ID, filePath = "/storage/emulated/0/Music/New/album.flac",
            parentDir = "/storage/emulated/0/Music/New", mimeType = null, title = "Track", artist = "Artist",
            album = "Album", albumArtist = null, duration = 1_000L, trackNumber = 1, discNumber = null,
            year = 0, dateAdded = 1L, dateModified = 1L, genre = null,
            cueStartMs = 0L, cueEndMs = 1_000L, cueImageId = 77L
        )

        assertThat(store.reconcileCueTracks(listOf(moved))).isTrue()

        assertThat(store.getAllHiddenSongs().map { it.songId to it.hiddenAt }).containsExactly(newId to 5L)
        assertThat(playlistSongs("list")).containsExactly(newId.toString())
        assertThat(store.reconcileCueTracks(listOf(moved))).isFalse()
    }

    @Test
    fun songsWithoutACoverAndTheirAlbumGetOneToLoadAgain() = runBlocking {
        val shownCover = LocalArtworkUri.buildSongUri(2L)
        val coverless = song(1L, "Song")
        addSongs(coverless, song(2L, "Other").copy(albumArtUriString = shownCover))

        store.lookForMissingCoversAgain()

        val newCover = LocalArtworkUri.buildSongUriForFile(1L, coverless.filePath)
        assertThat(database.musicDao().getSongByIdOnce(1L)?.albumArtUriString).isEqualTo(newCover)
        assertThat(database.musicDao().getSongByIdOnce(2L)?.albumArtUriString).isEqualTo(shownCover)
        assertThat(database.musicDao().getAlbumById(10L).first()?.albumArtUriString).isEqualTo(newCover)
    }

    private suspend fun addSongs(vararg songs: SongEntity) {
        database.musicDao().incrementalSyncMusicData(
            songs = songs.toList(),
            albums = listOf(AlbumEntity(10L, "Album", "Artist", ARTIST_ID, null, songs.size, 1L, 2020)),
            artists = listOf(ArtistEntity(ARTIST_ID, "Artist", songs.size)),
            crossRefs = songs.map { SongArtistCrossRef(it.id, ARTIST_ID, isPrimary = true) },
            deletedSongIds = emptyList()
        )
    }

    private fun song(id: Long, title: String) = SongEntity(
        id = id,
        title = title,
        artistName = "Artist",
        artistId = ARTIST_ID,
        albumArtistId = ARTIST_ID,
        albumName = "Album",
        albumId = 10L,
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 200_000L,
        genre = null,
        filePath = "/storage/emulated/0/Music/$id.mp3",
        parentDirectoryPath = "/storage/emulated/0/Music"
    )

    private suspend fun playlist(id: String, vararg songIds: String) {
        database.localPlaylistDao().upsertPlaylist(PlaylistEntity(id = id, name = id))
        database.localPlaylistDao().replacePlaylistSongs(id, songIds.toList())
    }

    private suspend fun playlistSongs(id: String): List<String> =
        requireNotNull(database.localPlaylistDao().getPlaylistWithSongsById(id))
            .songs.sortedBy { it.sortOrder }.map { it.songId }

    private fun event(songId: String) = PlaybackEventEntity(
        songId = songId, timestamp = 100L, durationMs = 50L, startTimestamp = 50L, endTimestamp = 100L
    )

    private fun bookmark(songId: String) = AudioBookmarkEntity(
        songId = songId, songTitle = "Song", artistName = "Artist", albumArtUri = null, title = "Cue", timestampMs = 5L
    )

    private fun rule(playlistId: String, from: String, to: String) = TransitionRuleEntity(
        playlistId = playlistId, fromTrackId = from, toTrackId = to, settings = TransitionSettings()
    )

    private companion object {
        const val ARTIST_ID = 100L
    }
}
