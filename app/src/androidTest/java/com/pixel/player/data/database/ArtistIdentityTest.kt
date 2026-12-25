package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** One artist row per name, whatever the letter case and wherever the songs come from. */
@RunWith(AndroidJUnit4::class)
class ArtistIdentityTest {

    private lateinit var db: PixelPlayerDatabase
    private lateinit var musicDao: MusicDao

    @Before
    fun createDb() {
        db = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            PixelPlayerDatabase::class.java
        )
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        musicDao = db.musicDao()
    }

    @After
    fun closeDb() {
        db.close()
    }

    @Test
    fun spellingsThatDifferOnlyInCaseShareOneArtistNamedLikeMostSongs() = runTest {
        store(song(1L, "THE WEEKND"))
        store(song(2L, "The Weeknd"), song(3L, "The Weeknd"))

        val artist = musicDao.getAllArtistsListRaw().single()
        assertThat(artist.name).isEqualTo("The Weeknd")
        assertThat(artist.trackCount).isEqualTo(3)
        assertThat(musicDao.getSongsForArtistList(artist.id).map { it.id }).containsExactly(1L, 2L, 3L)

        // One odd tag scanned later doesn't rename the artist.
        store(song(4L, "the weeknd"))
        assertThat(musicDao.getAllArtistsListRaw().single().name).isEqualTo("The Weeknd")
    }

    @Test
    fun correctingTheLetterCaseOfEveryTagRenamesTheArtist() = runTest {
        store(song(1L, "şebnem ferah"), song(2L, "şebnem ferah"))
        store(song(1L, "Şebnem Ferah"), song(2L, "Şebnem Ferah"))

        assertThat(musicDao.getAllArtistsListRaw().single().name).isEqualTo("Şebnem Ferah")
        assertThat(musicDao.getArtistIdByName("ŞEBNEM FERAH")).isEqualTo(ArtistIds.forName("Şebnem Ferah"))
        assertThat(musicDao.getArtistIdByName("Someone Else")).isNull()
    }

    @Test
    fun serverSongsJoinTheLocalArtistAndRemovingTheServerKeepsIt() = runTest {
        store(song(1L, "Björk"))
        val artistId = musicDao.getAllArtistsListRaw().single().id
        musicDao.updateArtistCustomImage(artistId, "/files/artist_art_$artistId.jpg")

        store(
            song(-1L, "BJÖRK", SourceType.NAVIDROME),
            song(-2L, "Björk", SourceType.JELLYFIN),
            song(-3L, "Server Only", SourceType.NAVIDROME)
        )

        val merged = musicDao.getAllArtistsListRaw().single { it.id == artistId }
        assertThat(musicDao.getArtistCount().first()).isEqualTo(2)
        assertThat(merged.name).isEqualTo("Björk")
        assertThat(merged.trackCount).isEqualTo(3)
        assertThat(merged.customImageUri).isEqualTo("/files/artist_art_$artistId.jpg")
        assertThat(musicDao.getSongsForArtistList(artistId).map { it.id }).containsExactly(1L, -1L, -2L)

        musicDao.clearAllNavidromeSongs()
        musicDao.clearAllJellyfinSongs()

        val local = musicDao.getAllArtistsListRaw().single()
        assertThat(local.id).isEqualTo(artistId)
        assertThat(local.trackCount).isEqualTo(1)
        assertThat(local.customImageUri).isEqualTo("/files/artist_art_$artistId.jpg")
    }

    @Test
    fun aHiddenSongKeepsTheCustomImageOfItsGuestArtist() = runTest {
        val local = song(1L, "Artist A feat. Guest", artistId = ArtistIds.forName("Artist A"))
        storeWithGuest(local, "Guest")
        store(song(-1L, "Guest", SourceType.NAVIDROME))
        val guestId = ArtistIds.forName("Guest")
        musicDao.updateArtistCustomImage(guestId, "/files/guest.jpg")

        musicDao.hideSongsKeepingUserData(listOf(1L))
        musicDao.clearAllNavidromeSongs()
        assertThat(musicDao.getArtistCustomImage(guestId)).isEqualTo("/files/guest.jpg")

        // The song is back, so from now on only the library decides.
        storeWithGuest(local, "Guest")
        assertThat(musicDao.getHiddenArtists(listOf("1"))).isEmpty()
        musicDao.deleteSongsAndRelatedData(listOf(1L))
        assertThat(musicDao.getAllArtistsListRaw()).isEmpty()
    }

    @Test
    fun removingASwitchedOffAccountDropsOnlyImagesNoOtherAccountNeeds() = runTest {
        store(
            song(-1L, "Shared", SourceType.NAVIDROME),
            song(-2L, "Only First", SourceType.NAVIDROME),
            song(-3L, "Shared", SourceType.NAVIDROME)
        )
        val sharedId = ArtistIds.forName("Shared")
        val onlyFirstId = ArtistIds.forName("Only First")
        musicDao.updateArtistCustomImage(sharedId, "/files/shared.jpg")
        musicDao.updateArtistCustomImage(onlyFirstId, "/files/first.jpg")
        musicDao.hideSongsKeepingUserData(listOf(-1L, -2L), account = "navidrome://first/")
        musicDao.hideSongsKeepingUserData(listOf(-3L), account = "navidrome://second/")
        assertThat(musicDao.getCustomArtistImageUris()).containsExactly("/files/shared.jpg", "/files/first.jpg")

        musicDao.releaseHiddenArtists(listOf("navidrome://first/"))
        assertThat(musicDao.getAllArtistsListRaw().map { it.id }).containsExactly(sharedId)

        musicDao.releaseHiddenArtists(listOf("navidrome://second/"))
        assertThat(musicDao.getAllArtistsListRaw()).isEmpty()
    }

    @Test
    fun hiddenArtistsFollowSongsWhoseIdsOverlap() = runTest {
        store(song(5L, "Artist A"), song(7L, "Artist B"))
        musicDao.hideSongsKeepingUserData(listOf(5L, 7L))

        musicDao.moveHiddenSongArtists(mapOf(5L to 7L, 7L to 9L))

        assertThat(musicDao.getHiddenArtists(listOf("5", "7", "9"))).containsExactly(
            HiddenArtistEntity("7", ArtistIds.forName("Artist A")),
            HiddenArtistEntity("9", ArtistIds.forName("Artist B"))
        )
    }

    @Test
    fun theArtistTakesTheSpellingOfTheSongsThatAreLeft() = runTest {
        suspend fun name() = musicDao.getAllArtistsListRaw().single().name
        store(song(1L, "Artist"))
        val server = arrayOf(
            song(-1L, "ARTIST", SourceType.NAVIDROME),
            song(-2L, "ARTIST", SourceType.NAVIDROME)
        )

        store(*server)
        assertThat(name()).isEqualTo("ARTIST")
        musicDao.hideSongsKeepingUserData(listOf(-1L, -2L), account = "navidrome://first/")
        assertThat(name()).isEqualTo("Artist")

        store(*server)
        assertThat(name()).isEqualTo("ARTIST")
        musicDao.deleteSongsAndRelatedData(listOf(-1L, -2L))
        assertThat(name()).isEqualTo("Artist")

        // A tie goes to the spelling with more lowercase letters.
        store(song(-3L, "aRTIST", SourceType.NAVIDROME))
        assertThat(name()).isEqualTo("Artist")
    }

    @Test
    fun rebuildingTheLocalLibraryKeepsArtistIdsAndCustomImages() = runTest {
        store(song(1L, "Björk"))
        val artistId = musicDao.getAllArtistsListRaw().single().id
        musicDao.updateArtistCustomImage(artistId, "/files/artist_art_$artistId.jpg")

        val rescanned = listOf(song(1L, "BJÖRK"))
        musicDao.rebuildLocalMusicDataWithCrossRefs(
            songs = rescanned,
            albums = albumsOf(rescanned),
            artists = artistsOf(rescanned),
            crossRefs = crossRefsOf(rescanned)
        )

        val artist = musicDao.getAllArtistsListRaw().single()
        assertThat(artist.id).isEqualTo(artistId)
        assertThat(artist.customImageUri).isEqualTo("/files/artist_art_$artistId.jpg")
    }

    @Test
    fun anArtistASongNoLongerCreditsIsRecounted() = runTest {
        store(song(1L, "Artist A"), song(2L, "Artist A"))
        store(song(2L, "Artist B"))

        assertThat(musicDao.getAllArtistsListRaw().associate { it.name to it.trackCount })
            .containsExactly("Artist A", 1, "Artist B", 1)
    }

    @Test
    fun onlyLocalAlbumsWithoutTheirCoverSongTakeAnotherCover() = runTest {
        val deleted = song(1L, "Artist A")
        val remaining = song(2L, "Artist A")
        val server = song(-1L, "Artist A", SourceType.NAVIDROME).copy(albumId = -20L)
        store(deleted, remaining, server)
        val serverAlbum = musicDao.getAlbumsByIds(listOf(-20L)).single()
            .copy(albumArtUriString = "navidrome_cover://account/al-1")
        musicDao.updateAlbums(listOf(serverAlbum))

        musicDao.deleteSongsAndRelatedData(listOf(deleted.id))
        musicDao.replaceMissingLocalAlbumCovers()

        assertThat(musicDao.getAlbumsByIds(listOf(remaining.albumId)).single().albumArtUriString)
            .isEqualTo(remaining.albumArtUriString)
        assertThat(musicDao.getAlbumsByIds(listOf(-20L)).single().albumArtUriString)
            .isEqualTo("navidrome_cover://account/al-1")
    }

    private suspend fun storeWithGuest(song: SongEntity, guest: String) {
        val guestId = ArtistIds.forName(guest)
        musicDao.incrementalSyncMusicData(
            songs = listOf(song),
            albums = albumsOf(listOf(song)),
            artists = artistsOf(listOf(song)) + ArtistEntity(id = guestId, name = guest, trackCount = 0),
            crossRefs = crossRefsOf(listOf(song)) + SongArtistCrossRef(songId = song.id, artistId = guestId),
            deletedSongIds = emptyList()
        )
    }

    private suspend fun store(vararg songs: SongEntity) = musicDao.incrementalSyncMusicData(
        songs = songs.toList(),
        albums = albumsOf(songs.toList()),
        artists = artistsOf(songs.toList()),
        crossRefs = crossRefsOf(songs.toList()),
        deletedSongIds = emptyList()
    )

    private fun albumsOf(songs: List<SongEntity>) = songs.distinctBy { it.albumId }.map { song ->
        AlbumEntity(
            id = song.albumId,
            title = song.albumName,
            artistName = song.artistName,
            artistId = song.artistId,
            albumArtUriString = song.albumArtUriString,
            songCount = 0,
            dateAdded = 0L,
            year = 2020
        )
    }

    private fun artistsOf(songs: List<SongEntity>) = songs.distinctBy { it.artistId }
        .map { ArtistEntity(id = it.artistId, name = it.artistName, trackCount = 0) }

    private fun crossRefsOf(songs: List<SongEntity>) =
        songs.map { SongArtistCrossRef(songId = it.id, artistId = it.artistId, isPrimary = true) }

    private fun song(
        id: Long,
        artist: String,
        sourceType: Int = SourceType.LOCAL,
        artistId: Long = ArtistIds.forName(artist)
    ) = SongEntity(
        id = id,
        title = "Song $id",
        artistName = artist,
        artistId = artistId,
        albumArtistId = artistId,
        albumName = "Album",
        albumId = 10L,
        contentUriString = "content://media/$id",
        albumArtUriString = "pixelplayer_local_art://song/$id",
        duration = 180_000L,
        genre = null,
        filePath = "/music/$id.mp3",
        parentDirectoryPath = "/music",
        sourceType = sourceType
    )
}
