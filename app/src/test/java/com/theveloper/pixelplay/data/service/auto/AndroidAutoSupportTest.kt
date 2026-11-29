package com.theveloper.pixelplay.data.service.auto

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.session.CommandButton
import com.google.common.truth.Truth.assertThat
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.DailyMixManager
import com.theveloper.pixelplay.data.database.EngagementDao
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import kotlinx.collections.immutable.persistentListOf
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.data.service.MusicNotificationProvider
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

class AndroidAutoSupportTest {

    private lateinit var context: Context
    private lateinit var musicRepository: MusicRepository
    private lateinit var playlistPreferencesRepository: PlaylistPreferencesRepository
    private lateinit var userPreferencesRepository: UserPreferencesRepository
    private lateinit var dailyMixManager: DailyMixManager
    private lateinit var engagementDao: EngagementDao
    private lateinit var browseTree: AutoMediaBrowseTree

    @BeforeEach
    fun setUp() {
        mockkStatic(Uri::class)
        every { Uri.encode(any()) } answers { java.net.URLEncoder.encode(firstArg(), "UTF-8") }
        every { Uri.decode(any()) } answers { java.net.URLDecoder.decode(firstArg(), "UTF-8") }
        every { Uri.parse(any()) } returns mockk(relaxed = true)

        context = mockk(relaxed = true) {
            every { packageName } returns "com.theveloper.pixelplay"
            every { getString(any()) } returns ""
        }
        musicRepository = mockk(relaxed = true)
        playlistPreferencesRepository = mockk(relaxed = true) {
            every { userPlaylistsFlow } returns flowOf(emptyList())
        }
        userPreferencesRepository = mockk(relaxed = true) {
            every { yourMixSongIdsFlow } returns flowOf(emptyList())
            every { dailyMixSongIdsFlow } returns flowOf(emptyList())
        }
        dailyMixManager = mockk(relaxed = true)
        engagementDao = mockk(relaxed = true) {
            coEvery { getRecentlyPlayedSongs(any()) } returns emptyList()
        }
        browseTree = AutoMediaBrowseTree(
            context = context,
            musicRepository = musicRepository,
            playlistPreferencesRepository = playlistPreferencesRepository,
            userPreferencesRepository = userPreferencesRepository,
            dailyMixManager = dailyMixManager,
            engagementDao = engagementDao
        )
    }

    @Test
    fun `isAndroidAutoController detects gearhead, gms car, automotive packages and car hints`() {
        assertThat(
            AutoPlaybackUiProvider.isAndroidAutoController(
                packageName = "com.google.android.projection.gearhead",
                connectionHintKeys = emptySet()
            )
        ).isTrue()

        assertThat(
            AutoPlaybackUiProvider.isAndroidAutoController(
                packageName = "com.google.android.gms.car",
                connectionHintKeys = emptySet()
            )
        ).isTrue()

        assertThat(
            AutoPlaybackUiProvider.isAndroidAutoController(
                packageName = "com.oem.headunit",
                connectionHintKeys = setOf("androidx.media.browse.AUTO_AUTOMOTIVE_HINT")
            )
        ).isTrue()

        assertThat(
            AutoPlaybackUiProvider.isAndroidAutoController(
                packageName = "com.android.systemui",
                connectionHintKeys = emptySet()
            )
        ).isFalse()
    }

    @Test
    fun `buildAutoMediaButtonPreferences mirrors mobile playback layout with shuffle left, repeat right, and favorite`() {
        val inactiveButtons = AutoPlaybackUiProvider.buildAutoMediaButtonPreferences(
            isFavorite = false,
            isShuffleEnabled = false,
            repeatMode = Player.REPEAT_MODE_OFF,
            favoriteLabel = "Add to favorites",
            shuffleLabel = "Shuffle",
            repeatLabel = "Repeat"
        )

        assertThat(inactiveButtons).hasSize(3)
        // Order mirrors mobile transport controls: Shuffle (left), Repeat (right), Favorite
        assertThat(inactiveButtons.map { it.sessionCommand?.customAction }).containsExactly(
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_ON,
            MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
            MusicNotificationProvider.CUSTOM_COMMAND_LIKE
        ).inOrder()
        assertThat(inactiveButtons.map { it.sessionCommand?.customAction })
            .doesNotContain(MusicNotificationProvider.CUSTOM_COMMAND_CLOSE_PLAYER)

        // Slots
        assertThat(inactiveButtons[0].slots.contains(CommandButton.SLOT_BACK_SECONDARY)).isTrue()
        assertThat(inactiveButtons[1].slots.contains(CommandButton.SLOT_FORWARD_SECONDARY)).isTrue()
        assertThat(inactiveButtons[2].slots.contains(CommandButton.SLOT_OVERFLOW)).isTrue()

        // Icons: standard icons and Pixel rounded fallback drawables
        assertThat(inactiveButtons[0].icon).isEqualTo(CommandButton.ICON_SHUFFLE_OFF)
        assertThat(inactiveButtons[1].icon).isEqualTo(CommandButton.ICON_REPEAT_OFF)
        assertThat(inactiveButtons[2].icon).isEqualTo(CommandButton.ICON_HEART_UNFILLED)
        assertThat(inactiveButtons.map { it.iconResId }).containsExactly(
            R.drawable.rounded_shuffle_24,
            R.drawable.rounded_repeat_24,
            R.drawable.rounded_favorite_24
        ).inOrder()

        val activeButtons = AutoPlaybackUiProvider.buildAutoMediaButtonPreferences(
            isFavorite = true,
            isShuffleEnabled = true,
            repeatMode = Player.REPEAT_MODE_ONE,
            favoriteLabel = "Remove from favorites",
            shuffleLabel = "Shuffle",
            repeatLabel = "Repeat"
        )

        assertThat(activeButtons.map { it.sessionCommand?.customAction }).containsExactly(
            MusicNotificationProvider.CUSTOM_COMMAND_SHUFFLE_OFF,
            MusicNotificationProvider.CUSTOM_COMMAND_CYCLE_REPEAT_MODE,
            MusicNotificationProvider.CUSTOM_COMMAND_LIKE
        ).inOrder()
        assertThat(activeButtons[0].icon).isEqualTo(CommandButton.ICON_SHUFFLE_ON)
        assertThat(activeButtons[1].icon).isEqualTo(CommandButton.ICON_REPEAT_ONE)
        assertThat(activeButtons[2].icon).isEqualTo(CommandButton.ICON_HEART_FILLED)
        assertThat(activeButtons.map { it.iconResId }).containsExactly(
            R.drawable.rounded_shuffle_on_24,
            R.drawable.rounded_repeat_one_on_24,
            R.drawable.rounded_favorite_on_24
        ).inOrder()
    }

    @Test
    fun `isVoiceOrGenericPlayRequest detects search query and empty generic play items`() {
        val voiceItem = MediaItem.Builder()
            .setMediaId("")
            .setRequestMetadata(
                MediaItem.RequestMetadata.Builder()
                    .setSearchQuery("Daft Punk")
                    .build()
            )
            .build()

        val genericPlayItem = MediaItem.Builder()
            .setMediaId("")
            .build()

        val songItem = MediaItem.Builder()
            .setMediaId("song-42")
            .build()

        assertThat(AutoPlaybackUiProvider.isVoiceOrGenericPlayRequest(voiceItem)).isTrue()
        assertThat(AutoPlaybackUiProvider.isVoiceOrGenericPlayRequest(genericPlayItem)).isTrue()
        assertThat(AutoPlaybackUiProvider.isVoiceOrGenericPlayRequest(songItem)).isFalse()
    }

    @Test
    fun `getRootItems exposes eight browsable categories for Android Auto tabs with Home first and Folders second`() {
        val rootItems = browseTree.getRootItems()

        assertThat(rootItems.map { it.mediaId }).containsExactly(
            AutoMediaBrowseTree.HOME_ID,
            AutoMediaBrowseTree.FOLDERS_ID,
            AutoMediaBrowseTree.RECENT_ID,
            AutoMediaBrowseTree.FAVORITES_ID,
            AutoMediaBrowseTree.PLAYLISTS_ID,
            AutoMediaBrowseTree.ALBUMS_ID,
            AutoMediaBrowseTree.ARTISTS_ID,
            AutoMediaBrowseTree.SONGS_ID
        ).inOrder()
        assertThat(rootItems.all { it.mediaMetadata.isBrowsable == true }).isTrue()
        assertThat(rootItems.all { it.mediaMetadata.isPlayable == false }).isTrue()
    }

    @Test
    fun `getChildren for HOME returns Your Mix, Daily Mix panel, Recently Played, Favorites, and Folders card`() = runTest {
        val yourSong = testSong("ym-1", "Your Mix Song")
        val dailySong1 = testSong("dm-1", "Daily Song 1")
        val recentSong1 = testSong("rec-1", "Recent Song 1")
        val favSong1 = testSong("fav-1", "Fav Song 1")

        coEvery { userPreferencesRepository.yourMixSongIdsFlow } returns flowOf(listOf(yourSong.id))
        coEvery { userPreferencesRepository.dailyMixSongIdsFlow } returns flowOf(listOf(dailySong1.id))
        coEvery { musicRepository.getSongsByIds(listOf(yourSong.id)) } returns flowOf(listOf(yourSong))
        coEvery { musicRepository.getSongsByIds(listOf(dailySong1.id)) } returns flowOf(listOf(dailySong1))
        coEvery { engagementDao.getRecentlyPlayedSongs(any()) } returns listOf(
            com.theveloper.pixelplay.data.database.SongEngagementEntity(songId = recentSong1.id, lastPlayedTimestamp = 1000L)
        )
        coEvery { musicRepository.getSongsByIds(listOf(recentSong1.id)) } returns flowOf(listOf(recentSong1))
        coEvery { musicRepository.getFavoriteSongsOnce() } returns listOf(favSong1)

        val homeItems = browseTree.getChildren(AutoMediaBrowseTree.HOME_ID, page = 0, pageSize = 20)

        assertThat(homeItems.map { it.mediaId }).containsExactly(
            AutoMediaBrowseTree.YOUR_MIX_ID,
            AutoMediaBrowseTree.DAILY_MIX_ID,
            dailySong1.id,
            recentSong1.id,
            favSong1.id,
            AutoMediaBrowseTree.FOLDERS_ID
        ).inOrder()

        // 1. "Your mix" hero card is browsable & playable container
        val yourMixItem = homeItems[0]
        assertThat(yourMixItem.mediaId).isEqualTo(AutoMediaBrowseTree.YOUR_MIX_ID)
        assertThat(yourMixItem.mediaMetadata.isBrowsable).isTrue()
        assertThat(yourMixItem.mediaMetadata.isPlayable).isTrue()
        assertThat(yourMixItem.mediaMetadata.extras).isNotNull()

        // 2. "Daily mix" panel items
        val dailyMixCard = homeItems[1]
        assertThat(dailyMixCard.mediaId).isEqualTo(AutoMediaBrowseTree.DAILY_MIX_ID)
        assertThat(dailyMixCard.mediaMetadata.isBrowsable).isTrue()
        assertThat(dailyMixCard.mediaMetadata.isPlayable).isTrue()
        assertThat(dailyMixCard.mediaMetadata.extras).isNotNull()

        val dailyPreviewSong = homeItems[2]
        assertThat(dailyPreviewSong.mediaId).isEqualTo(dailySong1.id)
        assertThat(dailyPreviewSong.mediaMetadata.isPlayable).isTrue()
        assertThat(dailyPreviewSong.mediaMetadata.extras).isNotNull()

        // 3. Recently played item is playable
        val recentItem = homeItems[3]
        assertThat(recentItem.mediaId).isEqualTo(recentSong1.id)
        assertThat(recentItem.mediaMetadata.isPlayable).isTrue()
        assertThat(recentItem.mediaMetadata.extras).isNotNull()

        // 4. Favorites item is playable
        val favItem = homeItems[4]
        assertThat(favItem.mediaId).isEqualTo(favSong1.id)
        assertThat(favItem.mediaMetadata.isPlayable).isTrue()
        assertThat(favItem.mediaMetadata.extras).isNotNull()

        // 5. Folders shortcut card is browsable container
        val foldersCard = homeItems[5]
        assertThat(foldersCard.mediaId).isEqualTo(AutoMediaBrowseTree.FOLDERS_ID)
        assertThat(foldersCard.mediaMetadata.isBrowsable).isTrue()
        assertThat(foldersCard.mediaMetadata.isPlayable).isFalse()
        assertThat(foldersCard.mediaMetadata.extras).isNotNull()
    }

    @Test
    fun `getChildren for SONGS prepends Shuffle All on first page and offsets subsequent pages`() = runTest {
        val s1 = testSong("1", "One")
        val s2 = testSong("2", "Two")
        val s3 = testSong("3", "Three")
        coEvery { musicRepository.getSongsPage(limit = 2, offset = 0) } returns listOf(s1, s2)
        coEvery { musicRepository.getSongsPage(limit = 3, offset = 2) } returns listOf(s3)

        val firstPage = browseTree.getChildren(AutoMediaBrowseTree.SONGS_ID, page = 0, pageSize = 3)
        val secondPage = browseTree.getChildren(AutoMediaBrowseTree.SONGS_ID, page = 1, pageSize = 3)

        assertThat(firstPage.map { it.mediaId }).containsExactly(
            AutoMediaBrowseTree.SHUFFLE_ALL_ID,
            "1",
            "2"
        ).inOrder()
        assertThat(firstPage.first().mediaMetadata.isPlayable).isTrue()
        assertThat(secondPage.map { it.mediaId }).containsExactly("3")
    }

    @Test
    fun `search includes songs albums artists and playlists`() = runTest {
        val song = testSong("10", "Midnight City")
        val album = Album(
            id = 20L,
            title = "Hurry Up, We're Dreaming",
            artist = "M83",
            albumArtUriString = null,
            songCount = 22,
            dateAdded = 0L,
            year = 2011
        )
        val artist = Artist(id = 30L, name = "M83", songCount = 22)
        val playlist = Playlist(id = "pl-1", name = "Midnight Drive", songIds = listOf("10"))

        every { musicRepository.searchSongs("Midnight") } returns flowOf(listOf(song))
        every { musicRepository.searchAlbums("Midnight") } returns flowOf(listOf(album))
        every { musicRepository.searchArtists("Midnight") } returns flowOf(listOf(artist))
        coEvery { musicRepository.searchPlaylists("Midnight") } returns listOf(playlist)

        val results = browseTree.search("Midnight")

        assertThat(results.map { it.mediaId }).containsExactly(
            "10",
            "ALBUM_20",
            "ARTIST_30",
            "PLAYLIST_pl-1"
        ).inOrder()
    }

    @Test
    fun `resolveVoiceSearchQueue handles artist focus album focus song focus and blank fallback`() = runTest {
        val track1 = testSong("101", "Digital Love", artist = "Daft Punk", album = "Discovery", albumId = 7L)
        val track2 = testSong("102", "Harder, Better, Faster, Stronger", artist = "Daft Punk", album = "Discovery", albumId = 7L)

        // 1. Artist focus
        val artistExtras = mockk<Bundle> {
            every { getString(MediaStore.EXTRA_MEDIA_FOCUS) } returns MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE
            every { getString(MediaStore.EXTRA_MEDIA_ARTIST) } returns "Daft Punk"
            every { getString(MediaStore.EXTRA_MEDIA_ALBUM) } returns null
            every { getString(MediaStore.EXTRA_MEDIA_TITLE) } returns null
            every { getString(MediaStore.EXTRA_MEDIA_GENRE) } returns null
            @Suppress("DEPRECATION")
            every { getString(MediaStore.EXTRA_MEDIA_PLAYLIST) } returns null
        }
        every { musicRepository.searchArtists("Daft Punk") } returns flowOf(
            listOf(Artist(id = 5L, name = "Daft Punk", songCount = 2))
        )
        every { musicRepository.getSongsForArtist(5L) } returns flowOf(listOf(track1, track2))

        val artistSelection = browseTree.resolveVoiceSearchQueue("Daft Punk", artistExtras)
        assertThat(artistSelection?.songs).containsExactly(track1, track2).inOrder()
        assertThat(artistSelection?.startIndex).isEqualTo(0)

        // 2. Song focus jumps to exact track index within album queue
        val songExtras = mockk<Bundle> {
            every { getString(MediaStore.EXTRA_MEDIA_FOCUS) } returns MediaStore.Audio.Media.ENTRY_CONTENT_TYPE
            every { getString(MediaStore.EXTRA_MEDIA_TITLE) } returns "Harder, Better, Faster, Stronger"
            every { getString(MediaStore.EXTRA_MEDIA_ARTIST) } returns "Daft Punk"
            every { getString(MediaStore.EXTRA_MEDIA_ALBUM) } returns "Discovery"
            every { getString(MediaStore.EXTRA_MEDIA_GENRE) } returns null
            @Suppress("DEPRECATION")
            every { getString(MediaStore.EXTRA_MEDIA_PLAYLIST) } returns null
        }
        every { musicRepository.searchSongs("Harder, Better, Faster, Stronger") } returns flowOf(listOf(track2))
        every { musicRepository.getSongsForAlbum(7L) } returns flowOf(listOf(track1, track2))

        val songSelection = browseTree.resolveVoiceSearchQueue(
            "Harder, Better, Faster, Stronger",
            songExtras
        )
        assertThat(songSelection?.songs).containsExactly(track1, track2).inOrder()
        assertThat(songSelection?.startIndex).isEqualTo(1)

        // 3. Blank query falls back to favorites/random when recent is empty
        coEvery { musicRepository.getFavoriteSongsOnce() } returns listOf(track1)
        val blankSelection = browseTree.resolveVoiceSearchQueue("", null)
        assertThat(blankSelection?.songs).containsExactly(track1)
    }

    @Test
    fun `resolveContextFromContainerMediaId maps shuffle and container prefixes`() {
        assertThat(browseTree.resolveContextFromContainerMediaId(AutoMediaBrowseTree.YOUR_MIX_ID))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_YOUR_MIX to null)
        assertThat(browseTree.resolveContextFromContainerMediaId(AutoMediaBrowseTree.DAILY_MIX_ID))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_DAILY_MIX to null)
        assertThat(browseTree.resolveContextFromContainerMediaId(AutoMediaBrowseTree.SHUFFLE_ALL_ID))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_SHUFFLE_ALL to null)
        assertThat(browseTree.resolveContextFromContainerMediaId(AutoMediaBrowseTree.FOLDERS_ID))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_ALL_SONGS to null)
        assertThat(browseTree.resolveContextFromContainerMediaId("FOLDER_%2Fstorage%2Femulated%2F0%2FMusic"))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_FOLDER to "%2Fstorage%2Femulated%2F0%2FMusic")
        assertThat(browseTree.resolveContextFromContainerMediaId("ALBUM_42"))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_ALBUM to "42")
        assertThat(browseTree.resolveContextFromContainerMediaId("ARTIST_9"))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_ARTIST to "9")
        assertThat(browseTree.resolveContextFromContainerMediaId("PLAYLIST_chill"))
            .isEqualTo(AutoMediaBrowseTree.CONTEXT_TYPE_PLAYLIST to "chill")
        assertThat(browseTree.resolveContextFromContainerMediaId("song-999")).isNull()
    }

    @Test
    fun `getChildren for FOLDERS and subfolder returns browsable folders and playable songs`() = runTest {
        val songInSubFolder = testSong("sub-1", "Sub Song")
        val songInRootFolder = testSong("root-1", "Root Song")

        val subFolder = MusicFolder(
            path = "/storage/emulated/0/Music/Rock",
            name = "Rock",
            songs = persistentListOf(songInSubFolder),
            subFolders = persistentListOf()
        )
        val rootMusicFolder = MusicFolder(
            path = "/storage/emulated/0/Music",
            name = "Music",
            songs = persistentListOf(songInRootFolder),
            subFolders = persistentListOf(subFolder)
        )

        every { musicRepository.getMusicFolders(any()) } returns flowOf(listOf(rootMusicFolder))

        // 1. Browse FOLDERS_ID -> returns top-level folder
        val rootFolderItems = browseTree.getChildren(AutoMediaBrowseTree.FOLDERS_ID, page = 0, pageSize = 10)
        assertThat(rootFolderItems).hasSize(1)
        val rootFolderItem = rootFolderItems.first()
        val expectedRootMediaId = "${AutoMediaBrowseTree.FOLDER_PREFIX}${Uri.encode(rootMusicFolder.path)}"
        assertThat(rootFolderItem.mediaId).isEqualTo(expectedRootMediaId)
        assertThat(rootFolderItem.mediaMetadata.isBrowsable).isTrue()
        assertThat(rootFolderItem.mediaMetadata.isPlayable).isFalse()

        // 2. Browse FOLDER_{encodedPath} -> returns subfolder and direct song
        val folderChildren = browseTree.getChildren(expectedRootMediaId, page = 0, pageSize = 10)
        assertThat(folderChildren).hasSize(2)

        val browsableSubFolder = folderChildren[0]
        val expectedSubMediaId = "${AutoMediaBrowseTree.FOLDER_PREFIX}${Uri.encode(subFolder.path)}"
        assertThat(browsableSubFolder.mediaId).isEqualTo(expectedSubMediaId)
        assertThat(browsableSubFolder.mediaMetadata.isBrowsable).isTrue()
        assertThat(browsableSubFolder.mediaMetadata.isPlayable).isFalse()

        val playableSong = folderChildren[1]
        assertThat(playableSong.mediaId).isEqualTo(songInRootFolder.id)
        assertThat(playableSong.mediaMetadata.isPlayable).isTrue()

        // 3. Resolve songs for folder context
        val contextSongs = browseTree.getSongsForContext(
            AutoMediaBrowseTree.CONTEXT_TYPE_FOLDER,
            Uri.encode(rootMusicFolder.path)
        )
        assertThat(contextSongs).containsExactly(songInRootFolder)
    }

    private fun testSong(
        id: String,
        title: String,
        artist: String = "Artist",
        album: String = "Album",
        albumId: Long = 1L
    ): Song = Song.emptySong().copy(
        id = id,
        title = title,
        artist = artist,
        artistId = 1L,
        album = album,
        albumId = albumId,
        path = "/storage/emulated/0/Music/$id.flac",
        contentUriString = "content://media/external/audio/media/$id",
        mimeType = "audio/flac",
        sampleRate = 48_000
    )
}
