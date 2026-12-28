package com.pixel.player.data.service.auto

import android.content.Context
import androidx.media3.common.MediaMetadata
import com.google.common.truth.Truth.assertThat
import com.pixel.player.R
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.database.SongEngagementEntity
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class AutoMediaBrowseTreeTest {

    private val localizedLabels = mapOf(
        R.string.app_name to "PixelPlayer",
        R.string.presentation_batch_g_recently_played_title to "Escuchado recientemente",
        R.string.queue_name_liked_songs to "Canciones que te gustan",
        R.string.library_tab_playlists to "Listas",
        R.string.library_tab_albums to "Álbumes",
        R.string.library_tab_artists to "Artistas",
        R.string.library_tab_songs to "Canciones",
        R.string.tab_library to "Biblioteca",
        R.string.radio_title to "Radio",
        R.string.radio_show_more to "Mostrar más",
    )
    private val context = mockk<Context> {
        every { getString(any()) } answers { localizedLabels.getValue(firstArg()) }
        every { resources } returns mockk()
    }
    private val musicRepository = mockk<MusicRepository>()
    private val playlistOrderModes = MutableStateFlow(emptyMap<String, String>())
    private val playlistsSort = MutableStateFlow(SortOption.PlaylistNameAZ.storageKey)
    private val likedSort = MutableStateFlow(SortOption.LikedSongDateLiked.storageKey)
    private val playlistRepository = mockk<PlaylistPreferencesRepository> {
        every { playlistSongOrderModesFlow } returns playlistOrderModes
        every { playlistsSortOptionFlow } returns playlistsSort
        every { playlistsCustomOrderFlow } returns flowOf(listOf("b", "a"))
    }
    private val hideLocalMedia = MutableStateFlow(false)
    private val userPreferences = mockk<UserPreferencesRepository> {
        every { hideLocalMediaFlow } returns hideLocalMedia
        every { likedSongsSortOptionFlow } returns likedSort
        every { minTracksPerAlbumFlow } returns flowOf(1)
        every { minTracksPerArtistFlow } returns flowOf(1)
    }
    private val engagementDao = mockk<EngagementDao>()
    private val radioLibrary = mockk<RadioLibraryStore> {
        coEvery { favoritesOnce() } returns emptyList()
    }
    private val switchedOffPlaylistIds = mutableSetOf<String>()
    private val accountsLoader = mockk<NavidromeAccountsLoader> {
        every { observeSwitchedOffPlaylists() } returns flowOf({ id: String -> id in switchedOffPlaylistIds })
    }
    private val tree = AutoMediaBrowseTree(
        context,
        musicRepository,
        playlistRepository,
        PlaylistContents(playlistRepository, musicRepository, mockk()),
        userPreferences,
        engagementDao,
        radioLibrary,
        accountsLoader
    )

    @Test
    fun `root lists the six folders with localized titles`() = runTest {
        val children = tree.children(AutoMediaIds.idOf(AutoNode.Root(null)), AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(children.map { it.mediaId }).containsExactly(
            "auto/recent", "auto/favorites", "auto/playlists", "auto/albums", "auto/artists", "auto/songs"
        ).inOrder()
        assertThat(children.map { it.mediaMetadata.title.toString() }).containsExactly(
            "Escuchado recientemente", "Canciones que te gustan", "Listas", "Álbumes", "Artistas", "Canciones"
        ).inOrder()
        assertThat(children.all { it.mediaMetadata.isBrowsable == true && it.mediaMetadata.isPlayable == false })
            .isTrue()
        assertThat(tree.rootItem(childLimit = null).mediaMetadata.title.toString()).isEqualTo("PixelPlayer")
    }

    @Test
    fun `a limited root moves the remaining folders into Library`() = runTest {
        val rootId = tree.rootItem(childLimit = 4).mediaId
        val children = tree.children(rootId, AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(children.map { it.mediaId })
            .containsExactly("auto/recent", "auto/favorites", "auto/playlists", "auto/more/3").inOrder()
        assertThat(children.last().mediaMetadata.title.toString()).isEqualTo("Biblioteca")

        val more = tree.children("auto/more/3", AutoPage.of(0, Int.MAX_VALUE))!!
        assertThat(more.map { it.mediaId }).containsExactly("auto/albums", "auto/artists", "auto/songs").inOrder()
    }

    @Test
    fun `songs folder reads the requested page and tags songs with the folder`() = runTest {
        coEvery { musicRepository.getSongsPage(limit = 2, offset = 4) } returns listOf(song("5"), song("6"))

        val children = tree.children("auto/songs", AutoPage.of(page = 2, pageSize = 2))!!

        assertThat(children.map { it.mediaId }).containsExactly("auto/songs#5", "auto/songs#6").inOrder()
        assertThat(children.all { it.mediaMetadata.isPlayable == true }).isTrue()
    }

    @Test
    fun `unbounded requests for large folders are capped`() = runTest {
        coEvery { musicRepository.getAlbumsPage(limit = AutoPage.MAX_PAGE_SIZE, offset = 0) } returns
            listOf(album(3L, "Abbey Road"))

        val children = tree.children("auto/albums", AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(children.single().mediaId).isEqualTo("auto/album/3")
        assertThat(children.single().mediaMetadata.isBrowsable).isTrue()
    }

    @Test
    fun `album folder pages its songs`() = runTest {
        every { musicRepository.getSongsForAlbum(7L) } returns flowOf((1..5).map { song("$it", albumId = 7L) })

        val secondPage = tree.children("auto/album/7", AutoPage.of(page = 1, pageSize = 2))!!
        val pastTheEnd = tree.children("auto/album/7", AutoPage.of(page = 3, pageSize = 2))!!

        assertThat(secondPage.map { it.mediaId }).containsExactly("auto/album/7#3", "auto/album/7#4").inOrder()
        assertThat(pastTheEnd).isEmpty()
    }

    @Test
    fun `recently played keeps play order and skips songs no longer in the library`() = runTest {
        coEvery { engagementDao.getRecentlyPlayedSongs(any()) } returns
            listOf(SongEngagementEntity("9"), SongEngagementEntity("gone"), SongEngagementEntity("4"))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("9", "gone", "4")) } returns listOf(song("4"), song("9"))

        val children = tree.children("auto/recent", AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(children.map { it.mediaId }).containsExactly("auto/recent#9", "auto/recent#4").inOrder()
    }

    @Test
    fun `songs and unknown ids have no children`() = runTest {
        assertThat(tree.children("auto/album/7#3", AutoPage.of(0, 10))).isNull()
        assertThat(tree.children("auto/nothing", AutoPage.of(0, 10))).isNull()
    }

    @Test
    fun `a browsed song resolves to the same id and its library metadata`() = runTest {
        every { musicRepository.getSong("3") } returns flowOf(song("3", title = "Something"))

        val item = tree.item("auto/album/7#3")!!

        assertThat(item.mediaId).isEqualTo("auto/album/7#3")
        assertThat(item.mediaMetadata.title.toString()).isEqualTo("Something")
        assertThat(item.mediaMetadata.isPlayable).isTrue()
    }

    @Test
    fun `search groups songs albums artists and playlists, songs keep their album`() = runTest {
        every { musicRepository.searchSongs("road") } returns flowOf(listOf(song("1", albumId = 3L)))
        every { musicRepository.searchAlbums("road", any()) } returns flowOf(listOf(album(3L, "Abbey Road")))
        every { musicRepository.searchArtists("road") } returns flowOf(listOf(artist(8L, "Road Band")))
        coEvery { musicRepository.searchPlaylists("road") } returns listOf(playlist("p1", "Road trip"))

        val results = tree.search("  road ")

        assertThat(results.map { it.mediaId })
            .containsExactly("auto/album/3#1", "auto/album/3", "auto/artist/8", "auto/playlist/p1").inOrder()
        assertThat(tree.search(" ")).isEmpty()
    }

    @Test
    fun `starting a song in an album queues the album from that song`() = runTest {
        every { musicRepository.getSongsForAlbum(7L) } returns flowOf((1..4).map { song("$it", albumId = 7L) })

        val queue = tree.queueFor("auto/album/7#3")!!

        assertThat(queue.songs.map { it.id }).containsExactly("1", "2", "3", "4").inOrder()
        assertThat(queue.startIndex).isEqualTo(2)
    }

    @Test
    fun `starting a song from the whole library loads only a window around it`() = runTest {
        val sortedIds = (1L..2_000L).toList()
        coEvery { musicRepository.getSongIdsSorted(SortOption.SongDefaultOrder, StorageFilter.ALL) } returns sortedIds
        coEvery { musicRepository.getSongsByIdsOnce(any()) } answers {
            firstArg<Collection<String>>().map { song(it) }
        }

        val queue = tree.queueFor("auto/songs#1500")!!

        assertThat(queue.songs).hasSize(AutoMediaBrowseTree.MAX_QUEUE_SIZE)
        assertThat(queue.songs[queue.startIndex].id).isEqualTo("1500")
        assertThat(queue.startIndex).isEqualTo(AutoMediaBrowseTree.QUEUE_LEAD_IN)
    }

    @Test
    fun `a song that left its folder still plays on its own`() = runTest {
        every { musicRepository.getSongsForAlbum(7L) } returns flowOf(listOf(song("1", albumId = 7L)))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("99")) } returns listOf(song("99"))

        val queue = tree.queueFor("auto/album/7#99")!!

        assertThat(queue.songs.map { it.id }).containsExactly("99")
        assertThat(queue.startIndex).isEqualTo(0)
    }

    @Test
    fun `favorite stations add a Radio folder whose stations queue the favorites`() = runTest {
        coEvery { radioLibrary.favoritesOnce() } returns listOf(station("a"), station("b"), station("c"))

        val root = tree.children(AutoMediaIds.idOf(AutoNode.Root(null)), AutoPage.of(0, Int.MAX_VALUE))!!
        assertThat(root.last().mediaId).isEqualTo("auto/radio")
        assertThat(root.last().mediaMetadata.title.toString()).isEqualTo("Radio")

        val stations = tree.children("auto/radio", AutoPage.of(0, Int.MAX_VALUE))!!
        assertThat(stations.map { it.mediaId })
            .containsExactly("auto/radio#radio:a", "auto/radio#radio:b", "auto/radio#radio:c").inOrder()
        assertThat(stations.all { it.mediaMetadata.mediaType == MediaMetadata.MEDIA_TYPE_RADIO_STATION }).isTrue()

        val queue = tree.queueFor("auto/radio#radio:b")!!
        assertThat(queue.songs.map { it.contentUriString })
            .containsExactly("https://a.example/live", "https://b.example/live", "https://c.example/live")
            .inOrder()
        assertThat(queue.startIndex).isEqualTo(1)
    }

    @Test
    fun `plain song ids keep the caller's own queue`() = runTest {
        assertThat(tree.queueFor("99")).isNull()
        assertThat(tree.queueFor("auto/albums")).isNull()
    }

    @Test
    fun `voice request naming an artist plays that artist`() = runTest {
        every { musicRepository.searchArtists("Queen") } returns
            flowOf(listOf(artist(1L, "Queens of the Stone Age"), artist(2L, "Queen")))
        every { musicRepository.getSongsForArtist(2L) } returns flowOf(listOf(song("20"), song("21")))

        val queue = tree.voiceQueue(AutoVoiceRequest(query = "Queen"))!!

        assertThat(queue.songs.map { it.id }).containsExactly("20", "21").inOrder()
        coVerify(exactly = 0) { musicRepository.searchSongs(any()) }
    }

    @Test
    fun `voice request for a song puts the exact title by the requested artist first`() = runTest {
        every { musicRepository.searchSongs("yesterday") } returns flowOf(
            listOf(
                song("1", title = "Yesterday Once More", artist = "Carpenters"),
                song("2", title = "Yesterday", artist = "Cover Band"),
                song("3", title = "Yesterday", artist = "The Beatles"),
            )
        )

        val queue = tree.voiceQueue(
            AutoVoiceRequest(
                query = "yesterday",
                focus = AutoVoiceRequest.Focus.SONG,
                artist = "beatles",
            )
        )!!

        assertThat(queue.songs.map { it.id }).containsExactly("3", "2", "1").inOrder()
        assertThat(queue.startIndex).isEqualTo(0)
    }

    @Test
    fun `an empty voice request plays recently played songs`() = runTest {
        coEvery { engagementDao.getRecentlyPlayedSongs(any()) } returns listOf(SongEngagementEntity("4"))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("4")) } returns listOf(song("4"))

        val queue = tree.voiceQueue(AutoVoiceRequest(query = ""))!!

        assertThat(queue.songs.map { it.id }).containsExactly("4")
    }

    @Test
    fun `a voice request that matches nothing plays nothing`() = runTest {
        every { musicRepository.searchArtists(any()) } returns flowOf(emptyList())
        every { musicRepository.searchAlbums(any(), any()) } returns flowOf(emptyList())
        every { musicRepository.searchSongs(any()) } returns flowOf(emptyList())
        coEvery { musicRepository.searchPlaylists(any()) } returns emptyList()

        assertThat(tree.voiceQueue(AutoVoiceRequest(query = "zzz"))).isNull()
    }

    @Test
    fun `playlist folder keeps playlist order and preserves playlist id on queue`() = runTest {
        coEvery { playlistRepository.getPlaylistOnce("p#1") } returns playlist("p#1", "Mix", listOf("8", "2"))
        coEvery { musicRepository.getSongsByIdsOnce(listOf("8", "2")) } returns listOf(song("2"), song("8"))

        val playlistId = AutoMediaIds.idOf(AutoNode.Playlist("p#1"))
        val children = tree.children(playlistId, AutoPage.of(0, 50))!!
        val queue = tree.queueFor(children[1].mediaId)!!
        val folderQueue = tree.queueFor(playlistId)!!

        assertThat(children.map { AutoMediaIds.parse(it.mediaId) }).containsExactly(
            AutoNode.Track("8", AutoNode.Playlist("p#1")),
            AutoNode.Track("2", AutoNode.Playlist("p#1")),
        ).inOrder()
        assertThat(queue.songs.map { it.id }).containsExactly("8", "2").inOrder()
        assertThat(queue.startIndex).isEqualTo(1)
        assertThat(queue.playlistId).isEqualTo("p#1")
        assertThat(folderQueue.playlistId).isEqualTo("p#1")
    }

    @Test
    fun `playlists of a switched-off server are not listed`() = runTest {
        switchedOffPlaylistIds += "off"
        coEvery { playlistRepository.getPlaylistRowsOnce() } returns
            listOf(PlaylistEntity(id = "off", name = "Hidden"), PlaylistEntity(id = "on", name = "Shown"))

        val children = tree.children(AutoMediaIds.idOf(AutoNode.Category(AutoCategory.PLAYLISTS)), AutoPage.of(0, 50))!!

        assertThat(children.map { it.mediaMetadata.title.toString() }).containsExactly("Shown")
    }

    @Test
    fun `playlists are listed in the custom order only while the app shows them so`() = runTest {
        coEvery { playlistRepository.getPlaylistRowsOnce() } returns
            listOf("a", "b", "new").map { PlaylistEntity(id = it, name = it) }
        suspend fun titles() = tree.children("auto/playlists", AutoPage.of(0, 50))!!.map { it.mediaMetadata.title.toString() }

        assertThat(titles()).containsExactly("a", "b", "new").inOrder()

        playlistsSort.value = SortOption.PlaylistCustomOrder.storageKey
        assertThat(titles()).containsExactly("new", "b", "a").inOrder()
    }

    @Test
    fun `liked songs are listed and played in the custom order while the app shows them so`() = runTest {
        coEvery { musicRepository.getFavoriteSongsPage(any(), any(), SortOption.LikedSongTitleAZ, any()) } returns
            listOf(song("1"), song("2"))
        coEvery { musicRepository.getFavoriteSongsPage(any(), any(), SortOption.LikedSongCustomOrder, any()) } returns
            listOf(song("2"), song("1"))
        coEvery { musicRepository.getFavoriteSongIdsSorted(SortOption.LikedSongCustomOrder, any()) } returns listOf(2L, 1L)
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns listOf(song("1"), song("2"))
        suspend fun ids() = tree.children("auto/favorites", AutoPage.of(0, 50))!!.map { it.mediaId }

        assertThat(ids()).containsExactly("auto/favorites#1", "auto/favorites#2").inOrder()

        likedSort.value = SortOption.LikedSongCustomOrder.storageKey
        assertThat(ids()).containsExactly("auto/favorites#2", "auto/favorites#1").inOrder()
        assertThat(tree.queueFor("auto/favorites#1")!!.songs.map { it.id }).containsExactly("2", "1").inOrder()
    }

    @Test
    fun `playlist pages count only the songs the library has`() = runTest {
        val libraryIds = (4..20).map(Int::toString)
        coEvery { playlistRepository.getPlaylistOnce("big") } returns
            playlist("big", "Big Mix", (1..20).map(Int::toString))
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns libraryIds.map { song(it) }

        val children = tree.children(AutoMediaIds.idOf(AutoNode.Playlist("big")), AutoPage.of(page = 1, pageSize = 5))!!

        assertThat(children.map { it.mediaId }).containsExactly(
            "auto/playlist/big#9",
            "auto/playlist/big#10",
            "auto/playlist/big#11",
            "auto/playlist/big#12",
            "auto/playlist/big#13",
        ).inOrder()
    }

    @Test
    fun `a playlist opens and plays in the order picked in the app`() = runTest {
        playlistOrderModes.value = mapOf("p" to SortOption.SongArtist.storageKey)
        coEvery { playlistRepository.getPlaylistOnce("p") } returns playlist("p", "Mix", listOf("1", "2", "3"))
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns
            listOf(song("1", artist = "Zoe"), song("2", artist = "Émile"), song("3", artist = "Adam"))

        val children = tree.children("auto/playlist/p", AutoPage.of(0, Int.MAX_VALUE))!!
        val queue = tree.queueFor(children[1].mediaId)!!

        assertThat(children.map { it.mediaId })
            .containsExactly("auto/playlist/p#3", "auto/playlist/p#2", "auto/playlist/p#1").inOrder()
        assertThat(queue.songs.map { it.id }).containsExactly("3", "2", "1").inOrder()
        assertThat(queue.startIndex).isEqualTo(1)
    }

    @Test
    fun `the picked copy of a song that is in a playlist several times starts`() = runTest {
        coEvery { playlistRepository.getPlaylistOnce("p") } returns
            playlist("p", "Mix", listOf("7", "1", "7", "2", "7"))
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns listOf(song("1"), song("2"), song("7"))

        val children = tree.children("auto/playlist/p", AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(children.map { it.mediaId }).containsNoDuplicates()
        assertThat(children.map { tree.queueFor(it.mediaId)!!.startIndex }).containsExactly(0, 1, 2, 3, 4).inOrder()
        // One copy was removed after the car read the list.
        assertThat(tree.queueFor("auto/playlist/p@5#7")!!.startIndex).isEqualTo(4)
    }

    @Test
    fun `every song of a folder with 500 songs can be reached`() = runTest {
        val library = (1..500).map { song("$it") }
        coEvery { musicRepository.getSongsPage(any(), any(), any(), any()) } answers {
            library.drop(secondArg()).take(firstArg())
        }

        val firstScreen = tree.children("auto/songs", AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(firstScreen).hasSize(AutoPage.MAX_PAGE_SIZE + 1)
        assertThat(firstScreen.last().mediaMetadata.title.toString()).isEqualTo("Mostrar más")
        assertThat(songsBelow("auto/songs")).isEqualTo((1..500).map { "auto/songs#$it" })
        val parts = tree.children(firstScreen.last().mediaId, AutoPage.of(0, Int.MAX_VALUE))!!
        assertThat(parts.map { it.mediaMetadata.title.toString() }).containsExactly("Song 201 …", "Song 401 …").inOrder()
        assertThat(tree.item(parts[1].mediaId)!!.mediaMetadata.title.toString()).isEqualTo("Song 401 …")
    }

    @Test
    fun `a playlist that is a little too long leads straight to its last songs`() = runTest {
        val ids = (1..230).map(Int::toString)
        coEvery { playlistRepository.getPlaylistOnce("long") } returns playlist("long", "Long", ids)
        coEvery { musicRepository.getSongsByIdsOnce(any()) } returns ids.map { song(it) }

        val rest = tree.children("auto/playlist/long", AutoPage.of(0, Int.MAX_VALUE))!!.last()
        val lastSongs = tree.children(rest.mediaId, AutoPage.of(0, Int.MAX_VALUE))!!

        assertThat(lastSongs.map { it.mediaId }).isEqualTo((201..230).map { "auto/playlist/long#$it" })
        // A song from there plays with the whole playlist around it.
        val queue = tree.queueFor(lastSongs.first().mediaId)!!
        assertThat(queue.songs).hasSize(230)
        assertThat(queue.startIndex).isEqualTo(200)
    }

    @Test
    fun `a folder that just fits or is read page by page has no extra entry`() = runTest {
        val library = (1..200).map { song("$it") }
        every { musicRepository.getSongsForArtist(9L) } returns flowOf(library)
        every { musicRepository.getSongsForArtist(10L) } returns flowOf(library + song("201"))

        assertThat(tree.children("auto/artist/9", AutoPage.of(0, Int.MAX_VALUE))).hasSize(200)
        assertThat(tree.children("auto/artist/10", AutoPage.of(0, 200))).hasSize(200)
        assertThat(tree.children("auto/artist/10", AutoPage.of(1, 200))).hasSize(1)
    }

    @Test
    fun `voice request naming a playlist preserves playlist id for EQ and transitions`() = runTest {
        every { musicRepository.searchArtists("Road trip") } returns flowOf(emptyList())
        every { musicRepository.searchAlbums("Road trip", any()) } returns flowOf(emptyList())
        val roadTrip = playlist("pl-road", "Road trip", listOf("10", "11"))
        coEvery { musicRepository.searchPlaylists("Road trip") } returns listOf(roadTrip)
        coEvery { playlistRepository.getPlaylistOnce("pl-road") } returns roadTrip
        coEvery { musicRepository.getSongsByIdsOnce(listOf("10", "11")) } returns listOf(song("10"), song("11"))

        val queue = tree.voiceQueue(AutoVoiceRequest(query = "Road trip"))!!

        assertThat(queue.playlistId).isEqualTo("pl-road")
        assertThat(queue.songs.map { it.id }).containsExactly("10", "11").inOrder()
    }

    @Test
    fun `an album request with an artist picks that artist's album of the same name`() = runTest {
        every { musicRepository.searchAlbums("Greatest Hits", any()) } returns flowOf(
            listOf(
                album(1L, "Greatest Hits II", artist = "Queen"),
                album(2L, "Greatest Hits", artist = "ABBA"),
                album(3L, "Greatest Hits", artist = "Queen"),
            )
        )
        every { musicRepository.getSongsForAlbum(any()) } answers { flowOf(listOf(song("of ${firstArg<Long>()}"))) }

        suspend fun albumPlayedFor(artist: String?) = tree.namedQueue(
            AutoVoiceRequest(
                query = "",
                focus = AutoVoiceRequest.Focus.ALBUM,
                album = "Greatest Hits",
                artist = artist
            )
        )!!.songs.single().id

        assertThat(albumPlayedFor("queen")).isEqualTo("of 3")
        assertThat(albumPlayedFor("ABBA")).isEqualTo("of 2")
        // An artist nobody has the album of doesn't make a worse match win.
        assertThat(albumPlayedFor("Blondie")).isEqualTo("of 2")
        assertThat(albumPlayedFor(null)).isEqualTo("of 2")
    }

    @Test
    fun `an album under the assistant's longer name is found by its plain name`() = runTest {
        nothingMatches()
        every { musicRepository.searchAlbums("Hamilton", any()) } returns
            flowOf(listOf(album(1L, "Hamilton Mixtape"), album(4L, "Hamilton")))
        every { musicRepository.getSongsForAlbum(4L) } returns flowOf(listOf(song("40")))

        val queue = tree.voiceQueue(
            AutoVoiceRequest(
                query = "",
                focus = AutoVoiceRequest.Focus.ALBUM,
                album = "Hamilton (Original Broadway Cast Recording)"
            )
        )!!

        assertThat(queue.songs.map { it.id }).containsExactly("40")
    }

    @Test
    fun `a title the library doesn't have falls back to the spoken words for voice only`() = runTest {
        nothingMatches()
        every { musicRepository.searchArtists("queen") } returns flowOf(listOf(artist(2L, "Queen")))
        every { musicRepository.getSongsForArtist(2L) } returns flowOf(listOf(song("20")))
        val request = AutoVoiceRequest(
            query = "queen",
            focus = AutoVoiceRequest.Focus.SONG,
            title = "Another Song - Remastered 2011"
        )

        assertThat(tree.voiceQueue(request)!!.songs.map { it.id }).containsExactly("20")
        // An automation command that matches nothing leaves the music alone.
        assertThat(tree.namedQueue(request)).isNull()
        assertThat(tree.voiceQueue(request.copy(query = " "))).isNull()
    }

    @Test
    fun `a genre request plays songs of that genre, whatever its spelling`() = runTest {
        nothingMatches()
        every { musicRepository.getGenres() } returns flowOf(
            listOf(
                Genre(id = "hip-hop", name = "Hip-Hop", songCount = 2),
                Genre(id = "acid_jazz", name = "Acid Jazz", songCount = 90),
                Genre(id = "jazz", name = "Jazz", songCount = 3),
            )
        )
        every { musicRepository.getMusicByGenre("Jazz") } returns flowOf(listOf(song("1"), song("2"), song("3")))
        every { musicRepository.getMusicByGenre("Hip-Hop") } returns flowOf(listOf(song("8"), song("9")))

        suspend fun genre(name: String) =
            tree.voiceQueue(AutoVoiceRequest(query = name, focus = AutoVoiceRequest.Focus.GENRE, genre = name))
                ?.songs?.map { it.id }

        assertThat(genre("jazz")).containsExactly("1", "2", "3")
        assertThat(genre("hip hop")).containsExactly("8", "9")
        assertThat(genre("polka")).isNull()
    }

    @Test
    fun `cloud only holds for searches, voice requests and the folders they open`() = runTest {
        nothingMatches()
        hideLocalMedia.value = true
        val server = song("2").copy(navidromeId = "nd-2")
        every { musicRepository.searchSongs("aurora", StorageFilter.ONLINE) } returns flowOf(emptyList())
        every { musicRepository.searchAlbums("aurora", any(), StorageFilter.ONLINE) } returns
            flowOf(listOf(album(7L, "Aurora")))
        every { musicRepository.searchArtists("aurora", any(), StorageFilter.ONLINE) } returns
            flowOf(listOf(artist(8L, "Aurora")))
        every { musicRepository.getSongsForAlbum(7L) } returns flowOf(listOf(song("1"), server))
        every { musicRepository.getSongsForArtist(8L) } returns flowOf(listOf(song("1"), server))

        assertThat(tree.search("aurora").map { it.mediaId }).containsExactly("auto/album/7", "auto/artist/8").inOrder()
        listOf(AutoVoiceRequest.Focus.ALBUM, AutoVoiceRequest.Focus.ARTIST).forEach { focus ->
            assertThat(tree.voiceQueue(AutoVoiceRequest("aurora", focus))!!.songs.map { it.id }).containsExactly("2")
        }
        assertThat(tree.children("auto/artist/8", AutoPage.of(0, 50))!!.map { it.mediaId })
            .containsExactly("auto/artist/8#2")
    }

    /** Ids of the songs a browser that asks for whole folders finds in [folderId], in order. */
    private suspend fun songsBelow(folderId: String): List<String> =
        tree.children(folderId, AutoPage.of(0, Int.MAX_VALUE))!!.flatMap { child ->
            if (child.mediaMetadata.isBrowsable == true) songsBelow(child.mediaId) else listOf(child.mediaId)
        }

    private fun nothingMatches() {
        every { musicRepository.searchArtists(any()) } returns flowOf(emptyList())
        every { musicRepository.searchAlbums(any(), any()) } returns flowOf(emptyList())
        every { musicRepository.searchSongs(any()) } returns flowOf(emptyList())
        every { musicRepository.getGenres() } returns flowOf(emptyList())
        coEvery { musicRepository.searchPlaylists(any()) } returns emptyList()
    }

    private fun song(
        id: String,
        title: String = "Song $id",
        artist: String = "Artist",
        albumId: Long = 1L,
    ) = Song(
        id = id,
        title = title,
        artist = artist,
        artistId = 1L,
        album = "Album",
        albumId = albumId,
        path = "/music/$id.mp3",
        contentUriString = "content://media/external/audio/media/$id",
        albumArtUriString = null,
        duration = 180_000L,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )

    private fun station(id: String) = RadioStation(uuid = id, name = "Station $id", streamUrl = "https://$id.example/live")

    private fun album(id: Long, title: String, artist: String = "Artist") = Album(
        id = id,
        title = title,
        artist = artist,
        year = 1969,
        dateAdded = 0L,
        albumArtUriString = null,
        songCount = 10,
    )

    private fun artist(id: Long, name: String) = Artist(id = id, name = name, songCount = 3)

    private fun playlist(id: String, name: String, songIds: List<String> = emptyList()) =
        Playlist(id = id, name = name, songIds = songIds)
}
