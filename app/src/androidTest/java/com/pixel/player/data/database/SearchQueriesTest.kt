package com.pixel.player.data.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.pixel.player.utils.foldText
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * The search queries against Android's own SQLite: its full-text query syntax differs from the one
 * in desktop builds, so a JVM test would not notice words joined by an operator it doesn't know.
 */
@RunWith(AndroidJUnit4::class)
class SearchQueriesTest {

    private lateinit var db: PixelPlayerDatabase
    private lateinit var musicDao: MusicDao

    @Before
    fun createDb() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        db = Room.inMemoryDatabaseBuilder(context, PixelPlayerDatabase::class.java)
            .addCallback(PixelPlayerDatabase.createRuntimeArtifactsCallback())
            .allowMainThreadQueries()
            .build()
        musicDao = db.musicDao()
    }

    @After
    fun closeDb() = db.close()

    @Test
    fun songsAreFoundByWordsOfTitleAndArtistInAnyOrder() = runTest {
        insert(
            track("Bohemian Rhapsody", "Queen"),
            track("Bohemian Like You", "The Dandy Warhols"),
            track("Killer Queen", "Queen")
        )

        assertEquals(listOf("Bohemian Rhapsody"), songTitles("queen bohemian"))
        assertEquals(listOf("Bohemian Rhapsody"), songTitles("rhapsody bohemian"))
        assertEquals(listOf("Bohemian Rhapsody"), songTitles("Bohem Rhap QUEEN"))
        // The one with the word in its title is ahead of the one found by its artist.
        assertEquals(listOf("Killer Queen", "Bohemian Rhapsody"), songTitles("queen"))
    }

    @Test
    fun songsAreFoundByTextInsideAWord() = runTest {
        insert(track("Bohemian Rhapsody", "Queen"), track("Yellow", "Coldplay"))

        assertEquals(listOf("Bohemian Rhapsody"), songTitles("hemian rhap"))
        assertEquals(listOf("Yellow"), songTitles("dplay"))
    }

    @Test
    fun wordsThatAreOperatorsInFullTextQueriesAreOnlyWords() = runTest {
        insert(
            track("Love", "Someone"),
            track("Hate", "Someone"),
            track("Not Like Us", "Kendrick Lamar"),
            track("Trouble or Nothing", "Nearly There")
        )

        assertEquals(emptyList<String>(), songTitles("love OR hate"))
        assertEquals(emptyList<String>(), songTitles("love AND someone"))
        assertEquals(emptyList<String>(), songTitles("love NOT hate"))
        assertEquals(listOf("Not Like Us"), songTitles("NOT like"))
        assertEquals(listOf("Trouble or Nothing"), songTitles("nothing OR trouble"))
        assertEquals(listOf("Trouble or Nothing"), songTitles("trouble NEAR nothing"))
        assertEquals(emptyList<String>(), songTitles("title:hate"))
        assertEquals(listOf("Love"), songTitles("\"love"))
        assertEquals(listOf("Love"), songTitles("(love* -someone"))
    }

    @Test
    fun accentsDoNotMatterInAnyKindOfResult() = runTest {
        insert(
            track("Pour que tu m'aimes encore", "Céline Dion", album = "D'eux"),
            track("Halo", "Beyoncé", album = "Déjà Vu"),
            track("Jóga", "Björk", album = "Homogenic")
        )

        assertEquals(listOf("Pour que tu m'aimes encore"), songTitles("celine dion"))
        assertEquals(listOf("Pour que tu m'aimes encore"), songTitles("Céline Dion"))
        assertEquals(listOf("Halo"), songTitles("beyonce"))
        assertEquals(listOf("Jóga"), songTitles("joga"))
        assertEquals(listOf("Beyoncé"), artistNames("beyonce"))
        assertEquals(listOf("Beyoncé"), artistNames("BEYONCÉ"))
        assertEquals(listOf("Björk"), artistNames("bjork"))
        assertEquals(listOf("Déjà Vu"), albumTitles("deja vu"))
        assertEquals(listOf("Homogenic"), albumTitles("bjork"))
    }

    @Test
    fun dottedAndDotlessTurkishIAreTheSameLetter() = runTest {
        insert(
            track("Haydi Söyle", "İbrahim Tatlıses", album = "Işık"),
            track("ışıklı yol", "Sezen Aksu", album = "Yaz")
        )

        for (query in listOf("ibrahim tatlises", "İBRAHİM TATLISES", "ıbrahım", "Tatlıses")) {
            assertEquals(query, listOf("Haydi Söyle"), songTitles(query))
            assertEquals(query, listOf("İbrahim Tatlıses"), artistNames(query))
        }
        for (query in listOf("isikli", "IŞIKLI", "ışıklı")) {
            assertEquals(query, listOf("ışıklı yol"), songTitles(query))
        }
        assertEquals(listOf("Işık"), albumTitles("isik"))
    }

    @Test
    fun percentAndUnderscoreAreOrdinaryCharacters() = runTest {
        insert(
            track("100% Pure Love", "Crystal Waters", album = "Storyteller"),
            track("100 Years", "Five for Fighting", album = "snake_case"),
            track("Plain", "Nobody", album = "Nothing")
        )

        assertEquals(listOf("100% Pure Love"), songTitles("%"))
        assertEquals(emptyList<String>(), songTitles("_"))
        assertEquals(listOf("snake_case"), albumTitles("_"))
        assertEquals(emptyList<String>(), albumTitles("%"))
        assertEquals(emptyList<String>(), artistNames("%"))
        assertEquals(emptyList<String>(), artistNames("_"))
    }

    @Test
    fun theExactTitleLeadsWhenMoreSongsMatchThanAreListed() = runTest {
        val others = (1..120).map { track("A you ${it.toString().padStart(3, '0')}", "Someone") }
        insert(*others.toTypedArray(), track("You", "Someone"), track("Your Song", "Someone"))

        val titles = songTitles("you")

        assertEquals(100, titles.size)
        assertEquals(listOf("You", "Your Song", "A you 001", "A you 002"), titles.take(4))
    }

    @Test
    fun betterMatchesComeFirstInEveryKindOfResult() = runTest {
        val names = listOf("Midsummer", "The Last Summer", "Summer Nights", "Summer")
        insert(*names.map { track(it, "Band $it", album = "$it") }.toTypedArray(), track("A Song", "Summer Band", album = "A"))

        val best = listOf("Summer", "Summer Nights", "The Last Summer", "Midsummer")
        assertEquals(best + "A Song", songTitles("summer"))
        assertEquals(best + "A", albumTitles("summer"))
        assertEquals(
            listOf("Summer Band", "Band Summer", "Band Summer Nights", "Band The Last Summer", "Band Midsummer"),
            artistNames("summer")
        )
    }

    @Test
    fun wildcardsAreOrdinaryCharactersWhenRanking() = runTest {
        insert(track("Dance Party", "Someone"), track("Big D*nce", "Someone"), track("Bad*nce", "Someone"))

        assertEquals(listOf("Big D*nce", "Bad*nce"), songTitles("d*nce"))
    }

    @Test
    fun filtersApplyBeforeTheLimit() = runTest {
        val others = (1..120).map { track("Rain ${it.toString().padStart(3, '0')}", "Someone") }
        insert(
            *others.toTypedArray(),
            track("Singing in the Rain", "Someone", sourceType = SourceType.JELLYFIN),
            track("Yesterday's Rain", "Someone")
        )
        db.favoritesDao().setFavorite(FavoritesEntity(songId = 122L))

        assertEquals(listOf("Singing in the Rain"), songTitles("rain", filterMode = 2))
        assertEquals(listOf("Yesterday's Rain"), songTitles("rain", favoritesOnly = true))
        assertEquals(emptyList<String>(), songTitles("rain", filterMode = 2, favoritesOnly = true))
        assertEquals(121, songTitles("rain", filterMode = 1, limit = 1_000).size)
    }

    @Test
    fun albumsAndArtistsAreFoundByTheSongsTheFilterShows() = runTest {
        insert(
            track("One", "Aurora Fields", album = "Aurora Local"),
            track("Two", "Aurora Borealis", album = "Aurora Server", sourceType = SourceType.JELLYFIN)
        )

        assertEquals(listOf("Aurora Server"), albumTitles("aurora", filterMode = 2))
        assertEquals(listOf("Aurora Local"), albumTitles("aurora", filterMode = 1))
        assertEquals(listOf("Aurora Borealis"), artistNames("aurora", filterMode = 2))
        assertEquals(listOf("Aurora Fields"), artistNames("aurora", filterMode = 1))
        assertEquals(emptyList<String>(), albumTitles("aurora", minTracks = 2, filterMode = 2))
    }

    @Test
    fun songsAreFoundByLinkedArtistsAndHiddenWithTheirFolder() = runTest {
        insert(track("Dawn", "Aurora Fields", folder = "/a"), track("Dusk", "Someone", folder = "/b"))
        musicDao.insertArtists(listOf(ArtistEntity(id = 900L, name = "t+pazolite", trackCount = 1)))
        musicDao.insertSongArtistCrossRefs(listOf(SongArtistCrossRef(songId = 2L, artistId = 900L)))

        assertEquals(listOf("Dusk"), songTitles("t+pazolite"))
        assertEquals(listOf("t+pazolite"), artistNames("t+pazolite"))

        db.localSongDao().setExcludedFolders(setOf("/b"))

        assertEquals(emptyList<String>(), songTitles("t+pazolite"))
        assertEquals(emptyList<String>(), artistNames("t+pazolite"))
        assertEquals(listOf("Dawn"), songTitles("aurora fields"))
    }

    @Test
    fun aRenamedSongIsFoundByItsNewTitleOnly() = runTest {
        insert(track("Untitled", "Someone"))

        musicDao.updateSongs(listOf(musicDao.getSongById(1L).first()!!.copy(title = "Déjà Vu")))

        assertEquals(listOf("Déjà Vu"), songTitles("vu deja"))
        assertEquals(emptyList<String>(), songTitles("untitled"))
    }

    @Test
    fun artistsWithTooFewSongsAreLeftOut() = runTest {
        insert(
            track("One", "Aurora Fields"),
            track("Two", "Aurora Fields"),
            track("Three", "Aurora Borealis")
        )

        assertEquals(listOf("Aurora Borealis", "Aurora Fields"), artistNames("aurora", minTracks = 1))
        assertEquals(listOf("Aurora Fields"), artistNames("aurora", minTracks = 2))
    }

    @Test
    fun songsOnAnArtistsAlbumsCountWhenTheLibraryIsGroupedByAlbumArtist() = runTest {
        insert(
            track("One", "Aurora Fields"),
            track("Two", "Guest", albumArtist = "Aurora Fields"),
            track("Three", "Other Guest", albumArtist = "Aurora Fields")
        )

        assertEquals(emptyList<String>(), artistNames("aurora", minTracks = 3))
        assertEquals(listOf("Aurora Fields"), artistNames("aurora", minTracks = 3, groupByAlbumArtist = true))
    }

    @Test
    fun recentSearchesKeepTheNewestAndEachTextOnce() = runTest {
        val dao = db.searchHistoryDao()
        listOf("queen", "abba", "Queen", "beyoncé", "muse").forEachIndexed { index, query ->
            dao.add(SearchHistoryEntity(query = query, timestamp = 1_000L + index), count = 3)
        }

        assertEquals(listOf("muse", "beyoncé", "Queen"), dao.getAll().map { it.query })
    }

    private suspend fun songTitles(
        query: String,
        filterMode: Int = 0,
        favoritesOnly: Boolean = false,
        limit: Int = 100
    ): List<String> =
        musicDao.searchSongs(foldText(query), filterMode, favoritesOnly, limit).first().map { it.title }

    private suspend fun albumTitles(query: String, minTracks: Int = 1, filterMode: Int = 0): List<String> =
        musicDao.searchAlbums(foldText(query), minTracks, filterMode).first().map { it.title }

    private suspend fun artistNames(
        query: String,
        minTracks: Int = 1,
        groupByAlbumArtist: Boolean = false,
        filterMode: Int = 0
    ): List<String> =
        musicDao.searchArtists(foldText(query), minTracks, groupByAlbumArtist, filterMode).first().map { it.name }

    private class Track(
        val title: String,
        val artist: String,
        val album: String,
        val albumArtist: String,
        val folder: String,
        val sourceType: Int
    )

    private fun track(
        title: String,
        artist: String,
        album: String = "Album",
        albumArtist: String = artist,
        folder: String = "/music",
        sourceType: Int = SourceType.LOCAL
    ) = Track(title, artist, album, albumArtist, folder, sourceType)

    /** Adds [tracks] with the ids 1, 2, 3 and so on. */
    private suspend fun insert(vararg tracks: Track) {
        val artistIds = tracks.flatMap { listOf(it.artist, it.albumArtist) }.distinct()
            .withIndex().associate { (index, name) -> name to 100L + index }
        val albumIds = tracks.map { it.album to it.albumArtist }.distinct()
            .withIndex().associate { (index, album) -> album to 500L + index }
        val songs = tracks.mapIndexed { index, track ->
            SongEntity(
                id = index + 1L,
                title = track.title,
                artistName = track.artist,
                artistId = artistIds.getValue(track.artist),
                albumArtist = track.albumArtist,
                albumArtistId = artistIds.getValue(track.albumArtist),
                albumName = track.album,
                albumId = albumIds.getValue(track.album to track.albumArtist),
                contentUriString = "content://songs/${index + 1}",
                albumArtUriString = null,
                duration = 180_000L,
                genre = null,
                filePath = "${track.folder}/${index + 1}.mp3",
                parentDirectoryPath = track.folder,
                sourceType = track.sourceType
            )
        }
        musicDao.insertMusicDataWithCrossRefs(
            songs = songs,
            albums = albumIds.map { (album, id) ->
                AlbumEntity(
                    id = id,
                    title = album.first,
                    artistName = album.second,
                    artistId = artistIds.getValue(album.second),
                    albumArtUriString = null,
                    songCount = 0,
                    dateAdded = 0L,
                    year = 0
                )
            },
            artists = artistIds.map { (name, id) -> ArtistEntity(id = id, name = name, trackCount = 0) },
            crossRefs = songs.map { SongArtistCrossRef(songId = it.id, artistId = it.artistId, isPrimary = true) }
        )
    }
}
