package com.pixel.player.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.pixel.player.data.database.toEntity
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Playlist
import com.pixel.player.data.model.PlaylistPreview
import com.pixel.player.data.model.Song
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.preferences.HomePin
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.presentation.components.HomeMediaItem
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

class HomePinResolverTest {

    private val songs = MutableStateFlow(listOf(song("1"), song("2"), song(SERVER_SONG_ID)))
    private val albums = MutableStateFlow(listOf(album(10), album(SERVER_ALBUM_ID)))
    private val playlists = MutableStateFlow<List<Playlist>>(emptyList())
    private val switchedOffPlaylistIds = MutableStateFlow(emptySet<String>())

    private val musicRepository = mockk<MusicRepository> {
        every { getSongsByIds(any()) } answers {
            val ids = firstArg<List<String>>()
            songs.map { library -> ids.mapNotNull { id -> library.find { it.id == id } } }
        }
        every { getAlbumsByIds(any()) } answers {
            val ids = firstArg<Collection<Long>>()
            albums.map { library -> library.filter { it.id in ids } }
        }
    }
    private val playlistStore = mockk<PlaylistPreferencesRepository> {
        every { playlistRowsFlow } returns playlists.map { all -> all.map { it.toEntity() } }
        every { playlistPreviewsFlow } returns playlists.map { all ->
            all.associate { playlist ->
                val shown = playlist.songIds.filter { id -> songs.value.any { it.id == id } }
                playlist.id to PlaylistPreview(shown.size, shown.take(4))
            }
        }
    }
    private val accountsLoader = mockk<NavidromeAccountsLoader> {
        every { observeSwitchedOffPlaylists() } returns
            switchedOffPlaylistIds.map { ids -> { id: String -> id in ids } }
    }

    private val resolver = HomePinResolver(musicRepository, playlistStore, accountsLoader)

    @Test
    fun `items of every kind keep the order of their pins`() = runTest {
        playlists.value = listOf(playlist("p"))
        val pins = listOf(
            HomePin.Album(SERVER_ALBUM_ID),
            HomePin.Song("2"),
            HomePin.Playlist("p"),
            HomePin.Song(SERVER_SONG_ID),
            HomePin.Album(10),
            HomePin.Song("1"),
        )

        assertThat(resolver.observe(pins).first().map { it.pin }).containsExactlyElementsIn(pins).inOrder()
    }

    @Test
    fun `an item missing from the library comes back in its place`() = runTest {
        val library = songs.value
        val pins = listOf(HomePin.Song("1"), HomePin.Song("2"), HomePin.Album(10))

        resolver.observe(pins).test {
            assertThat(awaitItem().map { it.pin }).containsExactlyElementsIn(pins).inOrder()

            songs.value = library.filterNot { it.id == "1" }
            assertThat(awaitItem().map { it.pin }).containsExactly(HomePin.Song("2"), HomePin.Album(10)).inOrder()

            songs.value = library
            assertThat(awaitItem().map { it.pin }).containsExactlyElementsIn(pins).inOrder()
        }
    }

    @Test
    fun `changed tags of a pinned album show up, other albums change nothing`() = runTest {
        resolver.observe(listOf(HomePin.Album(10))).test {
            assertThat((awaitItem().single() as HomeMediaItem.AlbumEntry).subtitle).isEqualTo("Artist")

            albums.update { it + album(11) }
            expectNoEvents()

            albums.value = listOf(album(10).copy(title = "Renamed", albumArtist = "Album artist"))
            val changed = awaitItem().single() as HomeMediaItem.AlbumEntry
            assertThat(changed.title).isEqualTo("Renamed")
            assertThat(changed.subtitle).isEqualTo("Album artist")
        }
    }

    @Test
    fun `an empty playlist stays and takes the cover of the first song it gets`() = runTest {
        playlists.value = listOf(playlist("p"))

        resolver.observe(listOf(HomePin.Playlist("p"))).test {
            assertThat(awaitItem().single().artwork()).isNull()

            playlists.value = listOf(playlist("p", "2", "1"))
            assertThat(awaitItem().single().artwork()).isEqualTo("art://2")
        }
    }

    @Test
    fun `the cover comes from the first song the library has`() = runTest {
        playlists.value = listOf(playlist("p", "gone", SERVER_SONG_ID, "1"))

        assertThat(resolver.observe(listOf(HomePin.Playlist("p"))).first().single().artwork())
            .isEqualTo("art://$SERVER_SONG_ID")
    }

    @Test
    fun `a chosen playlist cover wins over the songs`() = runTest {
        playlists.value = listOf(playlist("p", "1").copy(coverImageUri = "cover://p"), playlist("q", "2"))

        val items = resolver.observe(listOf(HomePin.Playlist("p"), HomePin.Playlist("q"))).first()

        assertThat(items.map { it.artwork() }).containsExactly("cover://p", "art://2").inOrder()
    }

    @Test
    fun `a playlist is left out while its server is off`() = runTest {
        playlists.value = listOf(playlist("server", "1"), playlist("local", "2"))
        val pins = listOf(HomePin.Playlist("server"), HomePin.Playlist("local"))

        resolver.observe(pins).test {
            assertThat(awaitItem().map { it.pin }).containsExactlyElementsIn(pins).inOrder()

            switchedOffPlaylistIds.value = setOf("server")
            assertThat(awaitItem().map { it.pin }).containsExactly(HomePin.Playlist("local"))

            switchedOffPlaylistIds.value = emptySet()
            assertThat(awaitItem().map { it.pin }).containsExactlyElementsIn(pins).inOrder()
        }
    }

    private fun HomeMediaItem.artwork(): String? = (this as HomeMediaItem.PlaylistEntry).artworkModel

    private fun song(id: String) = Song.emptySong().copy(id = id, title = "Song $id", albumArtUriString = "art://$id")

    private fun album(id: Long) = Album.empty().copy(id = id, title = "Album $id", artist = "Artist")

    private fun playlist(id: String, vararg songIds: String) =
        Playlist(id = id, name = "Playlist $id", songIds = songIds.toList(), createdAt = 0, lastModified = 0)

    private companion object {
        const val SERVER_SONG_ID = "-7000000000001"
        const val SERVER_ALBUM_ID = -7_000_000_000_010L
    }
}
