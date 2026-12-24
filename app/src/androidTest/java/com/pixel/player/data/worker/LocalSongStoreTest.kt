package com.pixel.player.data.worker

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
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
        store = LocalSongStore(database)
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
