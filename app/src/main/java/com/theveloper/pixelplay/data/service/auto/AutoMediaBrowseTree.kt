package com.theveloper.pixelplay.data.service.auto

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.DrawableRes
import androidx.annotation.OptIn
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.theveloper.pixelplay.R
import com.theveloper.pixelplay.data.DailyMixManager
import com.theveloper.pixelplay.data.database.EngagementDao
import com.theveloper.pixelplay.data.model.Album
import com.theveloper.pixelplay.data.model.Artist
import com.theveloper.pixelplay.data.model.MusicFolder
import com.theveloper.pixelplay.data.model.Playlist
import com.theveloper.pixelplay.data.model.Song
import com.theveloper.pixelplay.data.model.StorageFilter
import com.theveloper.pixelplay.data.preferences.PlaylistPreferencesRepository
import com.theveloper.pixelplay.data.preferences.UserPreferencesRepository
import com.theveloper.pixelplay.data.repository.MusicRepository
import com.theveloper.pixelplay.utils.MediaItemBuilder
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

@OptIn(UnstableApi::class)
@Singleton
class AutoMediaBrowseTree @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val dailyMixManager: DailyMixManager,
    private val engagementDao: EngagementDao
) {

    data class PlaybackQueueSelection(
        val songs: List<Song>,
        val startIndex: Int = 0,
        val enableShuffle: Boolean = false
    )

    companion object {
        const val ROOT_ID = "ROOT"
        const val HOME_ID = "HOME"
        const val FOLDERS_ID = "FOLDERS"
        const val YOUR_MIX_ID = "YOUR_MIX"
        const val DAILY_MIX_ID = "DAILY_MIX"
        const val RECENT_ID = "RECENT"
        const val FAVORITES_ID = "FAVORITES"
        const val PLAYLISTS_ID = "PLAYLISTS"
        const val ALBUMS_ID = "ALBUMS"
        const val ARTISTS_ID = "ARTISTS"
        const val SONGS_ID = "SONGS"
        const val SHUFFLE_ALL_ID = "SHUFFLE_ALL"

        const val FOLDER_PREFIX = "FOLDER_"
        const val ALBUM_PREFIX = "ALBUM_"
        const val ARTIST_PREFIX = "ARTIST_"
        const val PLAYLIST_PREFIX = "PLAYLIST_"

        const val CONTEXT_TYPE_EXTRA = "com.theveloper.pixelplay.auto.extra.CONTEXT_TYPE"
        const val CONTEXT_ID_EXTRA = "com.theveloper.pixelplay.auto.extra.CONTEXT_ID"
        const val CONTEXT_PARENT_ID_EXTRA = "com.theveloper.pixelplay.auto.extra.CONTEXT_PARENT_ID"

        const val BROWSER_SEARCH_SUPPORTED_KEY = "android.media.browse.SEARCH_SUPPORTED"

        const val CONTEXT_TYPE_FOLDER = "folder"
        const val CONTEXT_TYPE_YOUR_MIX = "your_mix"
        const val CONTEXT_TYPE_DAILY_MIX = "daily_mix"
        const val CONTEXT_TYPE_RECENT = "recent"
        const val CONTEXT_TYPE_FAVORITES = "favorites"
        const val CONTEXT_TYPE_ALL_SONGS = "all_songs"
        const val CONTEXT_TYPE_SHUFFLE_ALL = "shuffle_all"
        const val CONTEXT_TYPE_ALBUM = "album"
        const val CONTEXT_TYPE_ARTIST = "artist"
        const val CONTEXT_TYPE_PLAYLIST = "playlist"

        private const val MAX_RECENT_SONGS = 50
        private const val MAX_HOME_DAILY_MIX_PREVIEWS = 4
        private const val MAX_HOME_LIST_ITEMS = 6
        private const val MAX_SEARCH_SONGS = 20
        private const val MAX_SEARCH_COLLECTIONS = 10
        private const val MAX_SEARCH_RESULTS = 40
        private const val DEFAULT_SHUFFLE_QUEUE_LIMIT = 150
        private const val DEFAULT_APP_PACKAGE = "com.theveloper.pixelplay"
        private const val PLAYLIST_FOCUS_MIME_TYPE = "vnd.android.cursor.item/playlist"
    }

    fun buildRootLibraryExtras(existingExtras: Bundle? = null): Bundle {
        return Bundle().apply {
            existingExtras?.let { putAll(it) }
            putBoolean(BROWSER_SEARCH_SUPPORTED_KEY, true)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
    }

    fun buildRootItem(): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        }
        return buildBrowsableItem(
            mediaId = ROOT_ID,
            title = safeString(R.string.app_name, "PixelPlayer"),
            artworkUri = resourceDrawableUri(R.mipmap.ic_launcher),
            mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
            extras = extras
        )
    }

    fun getRootItems(): List<MediaItem> {
        return listOf(
            buildCategoryRootItem(
                mediaId = HOME_ID,
                title = safeString(R.string.nav_bar_home, "Home"),
                iconResId = R.drawable.rounded_home_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM,
                playableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildCategoryRootItem(
                mediaId = FOLDERS_ID,
                title = safeString(R.string.library_tab_folders, "Folders"),
                iconResId = R.drawable.rounded_folder_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                browsableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
                playableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildCategoryRootItem(
                mediaId = RECENT_ID,
                title = safeString(R.string.recently_played_title, "Recently Played"),
                iconResId = R.drawable.rounded_schedule_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildCategoryRootItem(
                mediaId = FAVORITES_ID,
                title = safeString(R.string.library_tab_liked, "Liked"),
                iconResId = R.drawable.rounded_favorite_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildCategoryRootItem(
                mediaId = PLAYLISTS_ID,
                title = safeString(R.string.library_tab_playlists, "Playlists"),
                iconResId = R.drawable.rounded_queue_music_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS,
                browsableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            ),
            buildCategoryRootItem(
                mediaId = ALBUMS_ID,
                title = safeString(R.string.library_tab_albums, "Albums"),
                iconResId = R.drawable.rounded_album_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS,
                browsableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            ),
            buildCategoryRootItem(
                mediaId = ARTISTS_ID,
                title = safeString(R.string.library_tab_artists, "Artists"),
                iconResId = R.drawable.rounded_artist_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS,
                browsableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            ),
            buildCategoryRootItem(
                mediaId = SONGS_ID,
                title = safeString(R.string.library_tab_songs, "Songs"),
                iconResId = R.drawable.rounded_music_note_24,
                mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
                playableChildrenStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
        )
    }

    suspend fun getChildren(parentId: String, page: Int, pageSize: Int): List<MediaItem> {
        val effectivePage = page.coerceAtLeast(0)
        val effectivePageSize = if (pageSize > 0) pageSize else Int.MAX_VALUE
        val offset = (effectivePage.toLong() * effectivePageSize.toLong())
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

        return when (parentId) {
            ROOT_ID -> getRootItems().drop(offset).take(effectivePageSize)
            HOME_ID -> getHomeItems(offset, effectivePageSize)
            FOLDERS_ID -> getFolderItems(offset, effectivePageSize)
            YOUR_MIX_ID -> getYourMixSongs(offset, effectivePageSize)
            DAILY_MIX_ID -> getDailyMixSongs(offset, effectivePageSize)
            RECENT_ID -> getRecentSongs(offset, effectivePageSize)
            FAVORITES_ID -> getFavoriteSongs(offset, effectivePageSize)
            PLAYLISTS_ID -> getPlaylists(offset, effectivePageSize)
            ALBUMS_ID -> getAlbums(offset, effectivePageSize)
            ARTISTS_ID -> getArtists(offset, effectivePageSize)
            SONGS_ID -> getAllSongs(offset, effectivePageSize)
            else -> getChildrenForPrefix(parentId, offset, effectivePageSize)
        }
    }

    suspend fun getItem(mediaId: String): MediaItem? {
        return when {
            mediaId == ROOT_ID -> buildRootItem()
            mediaId == SHUFFLE_ALL_ID -> buildShuffleAllActionItem()
            mediaId == HOME_ID || mediaId == FOLDERS_ID || mediaId == RECENT_ID || mediaId == FAVORITES_ID ||
                mediaId == PLAYLISTS_ID || mediaId == ALBUMS_ID || mediaId == ARTISTS_ID ||
                mediaId == SONGS_ID -> {
                getRootItems().find { it.mediaId == mediaId }
            }
            mediaId == YOUR_MIX_ID -> buildYourMixHeroItem()
            mediaId == DAILY_MIX_ID -> buildDailyMixCardItem()
            mediaId.startsWith(FOLDER_PREFIX) -> {
                val folderPath = decodePath(mediaId.removePrefix(FOLDER_PREFIX))
                val folder = findMusicFolder(folderPath) ?: return null
                buildBrowsableFolderItem(folder)
            }
            mediaId.startsWith(ALBUM_PREFIX) -> {
                val albumId = mediaId.removePrefix(ALBUM_PREFIX).toLongOrNull() ?: return null
                val album = musicRepository.getAlbumById(albumId).first() ?: return null
                buildBrowsableAlbumItem(album)
            }
            mediaId.startsWith(ARTIST_PREFIX) -> {
                val artistId = mediaId.removePrefix(ARTIST_PREFIX).toLongOrNull() ?: return null
                val artist = musicRepository.getArtistById(artistId).first() ?: return null
                buildBrowsableArtistItem(artist)
            }
            mediaId.startsWith(PLAYLIST_PREFIX) -> {
                val playlistId = mediaId.removePrefix(PLAYLIST_PREFIX)
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .find { it.id == playlistId } ?: return null
                buildBrowsablePlaylistItem(playlist)
            }
            else -> {
                val song = musicRepository.getSong(mediaId).first() ?: return null
                buildPlayableSongItem(song)
            }
        }
    }

    suspend fun search(query: String): List<MediaItem> {
        if (query.isBlank()) return emptyList()

        val results = mutableListOf<MediaItem>()
        val trimmedQuery = query.trim()

        val songsGroupTitle = safeString(R.string.library_tab_songs, "Songs")
        val albumsGroupTitle = safeString(R.string.library_tab_albums, "Albums")
        val artistsGroupTitle = safeString(R.string.library_tab_artists, "Artists")
        val playlistsGroupTitle = safeString(R.string.library_tab_playlists, "Playlists")

        val songs = musicRepository.searchSongs(trimmedQuery).first()
        results.addAll(
            songs.take(MAX_SEARCH_SONGS).map {
                buildPlayableSongItem(song = it, groupTitle = songsGroupTitle)
            }
        )

        val albums = musicRepository.searchAlbums(trimmedQuery).first()
        results.addAll(
            albums.take(MAX_SEARCH_COLLECTIONS).map {
                buildBrowsableAlbumItem(album = it, groupTitle = albumsGroupTitle)
            }
        )

        val artists = musicRepository.searchArtists(trimmedQuery).first()
        results.addAll(
            artists.take(MAX_SEARCH_COLLECTIONS).map {
                buildBrowsableArtistItem(artist = artistWithFallback(it), groupTitle = artistsGroupTitle)
            }
        )

        val playlists = runCatching { musicRepository.searchPlaylists(trimmedQuery) }
            .getOrElse { emptyList() }
            .ifEmpty {
                playlistPreferencesRepository.userPlaylistsFlow.first().filter { playlist ->
                    playlist.name.contains(trimmedQuery, ignoreCase = true)
                }
            }
        results.addAll(
            playlists.take(MAX_SEARCH_COLLECTIONS).map {
                buildBrowsablePlaylistItem(playlist = it, groupTitle = playlistsGroupTitle)
            }
        )

        return results.take(MAX_SEARCH_RESULTS)
    }

    /**
     * Resolves an Android Auto / Google Assistant `onPlayFromSearch` voice request into a playable
     * song queue. Handles structured `MediaStore.EXTRA_MEDIA_FOCUS` intents (artist, album,
     * playlist, genre, title) as well as free-form queries and empty "Play music" requests.
     */
    suspend fun resolveVoiceSearchQueue(
        query: String?,
        extras: Bundle?
    ): PlaybackQueueSelection? {
        val trimmedQuery = query?.trim().orEmpty()
        val mediaFocus = extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)
        val artistQuery = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.trim().orEmpty()
        val albumQuery = extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)?.trim().orEmpty()
        val titleQuery = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.trim().orEmpty()
        val genreQuery = extras?.getString(MediaStore.EXTRA_MEDIA_GENRE)?.trim().orEmpty()
        @Suppress("DEPRECATION")
        val playlistQuery = extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST)?.trim().orEmpty()

        when (mediaFocus) {
            MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> {
                val targetArtist = artistQuery.ifEmpty { trimmedQuery }
                resolveArtistSongs(targetArtist)?.let { return PlaybackQueueSelection(it) }
            }
            MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> {
                val targetAlbum = albumQuery.ifEmpty { trimmedQuery }
                resolveAlbumSongs(targetAlbum, artistQuery)?.let { return PlaybackQueueSelection(it) }
            }
            PLAYLIST_FOCUS_MIME_TYPE -> {
                val targetPlaylist = playlistQuery.ifEmpty { trimmedQuery }
                resolvePlaylistSongs(targetPlaylist)?.let { return PlaybackQueueSelection(it) }
            }
            MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE -> {
                val targetGenre = genreQuery.ifEmpty { trimmedQuery }
                resolveGenreSongs(targetGenre)?.let { return PlaybackQueueSelection(it) }
            }
            MediaStore.Audio.Media.ENTRY_CONTENT_TYPE -> {
                val targetTitle = titleQuery.ifEmpty { trimmedQuery }
                resolveFocusedSongQueue(targetTitle, artistQuery, albumQuery)?.let { return it }
            }
        }

        if (trimmedQuery.isBlank()) {
            val defaultSongs = getDefaultPlaybackSongs()
            return defaultSongs.takeIf { it.isNotEmpty() }?.let {
                PlaybackQueueSelection(songs = it, startIndex = 0, enableShuffle = false)
            }
        }

        // Unfocused / fallback search across songs, albums, artists, playlists, and genres
        val matchedSongs = musicRepository.searchSongs(trimmedQuery).first()
        if (matchedSongs.isNotEmpty()) {
            val exactIndex = matchedSongs.indexOfFirst {
                it.title.equals(trimmedQuery, ignoreCase = true)
            }.takeIf { it >= 0 } ?: 0
            return PlaybackQueueSelection(songs = matchedSongs, startIndex = exactIndex)
        }

        resolveAlbumSongs(trimmedQuery, artistQuery)?.let {
            return PlaybackQueueSelection(songs = it)
        }
        resolveArtistSongs(trimmedQuery)?.let {
            return PlaybackQueueSelection(songs = it)
        }
        resolvePlaylistSongs(trimmedQuery)?.let {
            return PlaybackQueueSelection(songs = it)
        }
        resolveGenreSongs(trimmedQuery)?.let {
            return PlaybackQueueSelection(songs = it)
        }

        return null
    }

    /**
     * Provides a smart fallback queue when Android Auto requests playback resumption or generic
     * "Play music" and no saved queue snapshot is available.
     */
    suspend fun getDefaultPlaybackSongs(): List<Song> {
        val yourMix = getYourMixSongList()
        if (yourMix.isNotEmpty()) return yourMix

        val recent = getRecentSongList()
        if (recent.isNotEmpty()) return recent

        val favorites = musicRepository.getFavoriteSongsOnce()
        if (favorites.isNotEmpty()) return favorites

        val random = musicRepository.getRandomSongs(MAX_RECENT_SONGS)
        if (random.isNotEmpty()) return random

        return musicRepository.getSongsPage(limit = MAX_RECENT_SONGS, offset = 0)
    }

    // --- Private helpers ---

    private suspend fun resolveArtistSongs(artistName: String): List<Song>? {
        if (artistName.isBlank()) return null
        val artists = musicRepository.searchArtists(artistName).first()
        val bestArtist = artists.firstOrNull { it.name.equals(artistName, ignoreCase = true) }
            ?: artists.firstOrNull()
            ?: return null
        return musicRepository.getSongsForArtist(bestArtist.id).first().takeIf { it.isNotEmpty() }
    }

    private suspend fun resolveAlbumSongs(albumTitle: String, artistHint: String = ""): List<Song>? {
        if (albumTitle.isBlank()) return null
        val albums = musicRepository.searchAlbums(albumTitle).first()
        val bestAlbum = albums.firstOrNull { album ->
            album.title.equals(albumTitle, ignoreCase = true) &&
                (artistHint.isBlank() || album.artist.contains(artistHint, ignoreCase = true))
        } ?: albums.firstOrNull { album ->
            artistHint.isNotBlank() && album.artist.contains(artistHint, ignoreCase = true)
        } ?: albums.firstOrNull() ?: return null

        return musicRepository.getSongsForAlbum(bestAlbum.id).first().takeIf { it.isNotEmpty() }
    }

    private suspend fun resolvePlaylistSongs(playlistName: String): List<Song>? {
        if (playlistName.isBlank()) return null
        val searched = runCatching { musicRepository.searchPlaylists(playlistName) }
            .getOrElse { emptyList() }
        val allPlaylists = searched.ifEmpty { playlistPreferencesRepository.userPlaylistsFlow.first() }
        val bestPlaylist = allPlaylists.firstOrNull { it.name.equals(playlistName, ignoreCase = true) }
            ?: allPlaylists.firstOrNull { it.name.contains(playlistName, ignoreCase = true) }
            ?: return null

        return getSongsForContext(CONTEXT_TYPE_PLAYLIST, bestPlaylist.id).takeIf { it.isNotEmpty() }
    }

    private suspend fun resolveGenreSongs(genreName: String): List<Song>? {
        if (genreName.isBlank()) return null
        val genreSongs = runCatching { musicRepository.getMusicByGenre(genreName).first() }
            .getOrElse { emptyList() }
        if (genreSongs.isNotEmpty()) return genreSongs

        return musicRepository.getAllSongsOnce().filter { song ->
            song.genre?.contains(genreName, ignoreCase = true) == true
        }.takeIf { it.isNotEmpty() }
    }

    private suspend fun resolveFocusedSongQueue(
        titleQuery: String,
        artistHint: String,
        albumHint: String
    ): PlaybackQueueSelection? {
        if (titleQuery.isBlank()) return null
        val candidates = musicRepository.searchSongs(titleQuery).first()
        if (candidates.isEmpty()) return null

        val bestMatchIndex = candidates.indexOfFirst { song ->
            song.title.equals(titleQuery, ignoreCase = true) &&
                (artistHint.isBlank() || song.displayArtist.contains(artistHint, ignoreCase = true)) &&
                (albumHint.isBlank() || song.album.contains(albumHint, ignoreCase = true))
        }.takeIf { it >= 0 } ?: candidates.indexOfFirst { song ->
            (artistHint.isBlank() || song.displayArtist.contains(artistHint, ignoreCase = true)) &&
                (albumHint.isBlank() || song.album.contains(albumHint, ignoreCase = true))
        }.takeIf { it >= 0 } ?: 0

        val targetSong = candidates[bestMatchIndex]
        if (targetSong.albumId > 0L) {
            val albumSongs = musicRepository.getSongsForAlbum(targetSong.albumId).first()
            val indexInAlbum = albumSongs.indexOfFirst { it.id == targetSong.id }
            if (indexInAlbum >= 0) {
                return PlaybackQueueSelection(songs = albumSongs, startIndex = indexInAlbum)
            }
        }
        return PlaybackQueueSelection(songs = candidates, startIndex = bestMatchIndex)
    }

    private suspend fun getHomeItems(offset: Int, limit: Int): List<MediaItem> {
        val items = mutableListOf<MediaItem>()

        val yourMixTitle = safeString(R.string.auto_home_your_mix, "Your Mix")
        val dailyMixTitle = safeString(R.string.home_daily_mix_title, "Daily Mix")
        val recentTitle = safeString(R.string.home_recently_played_title, "Recently Played")
        val favoritesTitle = safeString(R.string.auto_home_favorites, "Favorites")

        // 1. "Your mix" graphic hero card
        items.add(buildYourMixHeroItem(groupTitle = yourMixTitle))

        // 2. "Daily mix" panel: collection card + preview songs (GRID_ITEMs)
        val dailyMixSongs = getDailyMixSongList()
        items.add(buildDailyMixCardItem(groupTitle = dailyMixTitle))
        dailyMixSongs.take(MAX_HOME_DAILY_MIX_PREVIEWS).forEach { song ->
            items.add(
                buildPlayableSongItem(
                    song = song,
                    contextType = CONTEXT_TYPE_DAILY_MIX,
                    contextId = null,
                    parentId = DAILY_MIX_ID,
                    groupTitle = dailyMixTitle,
                    contentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
                )
            )
        }

        // 3. Recently played list (LIST_ITEMs)
        val recentSongs = getRecentSongList()
        recentSongs.take(MAX_HOME_LIST_ITEMS).forEach { song ->
            items.add(
                buildPlayableSongItem(
                    song = song,
                    contextType = CONTEXT_TYPE_RECENT,
                    contextId = null,
                    parentId = RECENT_ID,
                    groupTitle = recentTitle,
                    contentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            )
        }

        // 4. Favorites list (LIST_ITEMs, instead of Listening stats)
        val favoriteSongs = musicRepository.getFavoriteSongsOnce()
        favoriteSongs.take(MAX_HOME_LIST_ITEMS).forEach { song ->
            items.add(
                buildPlayableSongItem(
                    song = song,
                    contextType = CONTEXT_TYPE_FAVORITES,
                    contextId = null,
                    parentId = FAVORITES_ID,
                    groupTitle = favoritesTitle,
                    contentStyle = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
                )
            )
        }

        // 5. Folders shortcut card
        val foldersTitle = safeString(R.string.library_tab_folders, "Folders")
        items.add(buildHomeFoldersCardItem(groupTitle = foldersTitle))

        return items.drop(offset).take(limit)
    }

    private suspend fun buildYourMixHeroItem(groupTitle: String? = null): MediaItem {
        val yourMixSongs = getYourMixSongList()
        val artworkUri = yourMixSongs.firstOrNull()?.let {
            MediaItemBuilder.externalControllerArtworkUri(context, it.albumArtUriString)
        } ?: resourceDrawableUri(R.drawable.ic_auto_your_mix)

        val extras = Bundle().apply {
            putString(CONTEXT_TYPE_EXTRA, CONTEXT_TYPE_YOUR_MIX)
            putString(CONTEXT_PARENT_ID_EXTRA, HOME_ID)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }

        val subtitle = if (yourMixSongs.isNotEmpty()) {
            safeString(R.string.auto_home_your_mix_desc, "Personalized mix based on your listening")
        } else {
            safeString(R.string.home_empty_placeholder_subtitle, "Your mix will appear here when PixelPlayer finds songs")
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(safeString(R.string.auto_home_your_mix, "Your Mix"))
            .setSubtitle(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(YOUR_MIX_ID)
            .setMediaMetadata(metadata)
            .build()
    }

    private suspend fun buildDailyMixCardItem(groupTitle: String? = null): MediaItem {
        val dailyMixSongs = getDailyMixSongList()
        val artworkUri = dailyMixSongs.firstOrNull()?.let {
            MediaItemBuilder.externalControllerArtworkUri(context, it.albumArtUriString)
        } ?: resourceDrawableUri(R.drawable.ic_auto_daily_mix)

        val extras = Bundle().apply {
            putString(CONTEXT_TYPE_EXTRA, CONTEXT_TYPE_DAILY_MIX)
            putString(CONTEXT_PARENT_ID_EXTRA, HOME_ID)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(safeString(R.string.home_daily_mix_title, "Daily Mix"))
            .setSubtitle(safeString(R.string.auto_home_daily_mix_desc, "Updated daily based on history"))
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(DAILY_MIX_ID)
            .setMediaMetadata(metadata)
            .build()
    }

    private suspend fun getYourMixSongs(offset: Int, limit: Int): List<MediaItem> {
        val songs = getYourMixSongList()
        return songs.drop(offset)
            .take(limit)
            .map { song ->
                buildPlayableSongItem(
                    song = song,
                    contextType = CONTEXT_TYPE_YOUR_MIX,
                    contextId = null,
                    parentId = YOUR_MIX_ID
                )
            }
    }

    private suspend fun getDailyMixSongs(offset: Int, limit: Int): List<MediaItem> {
        val songs = getDailyMixSongList()
        return songs.drop(offset)
            .take(limit)
            .map { song ->
                buildPlayableSongItem(
                    song = song,
                    contextType = CONTEXT_TYPE_DAILY_MIX,
                    contextId = null,
                    parentId = DAILY_MIX_ID
                )
            }
    }

    private suspend fun getYourMixSongList(): List<Song> {
        val persistedIds = userPreferencesRepository.yourMixSongIdsFlow.first()
        if (persistedIds.isNotEmpty()) {
            val songs = musicRepository.getSongsByIds(persistedIds).first()
            if (songs.isNotEmpty()) {
                val songMap = songs.associateBy { it.id }
                val ordered = persistedIds.mapNotNull { songMap[it] }
                if (ordered.isNotEmpty()) return ordered
            }
        }
        val allSongs = musicRepository.getAllSongsOnce()
        if (allSongs.isEmpty()) return emptyList()
        val favIds = musicRepository.getFavoriteSongsOnce().map { it.id }.toSet()
        val generated = dailyMixManager.generateYourMix(allSongs, favIds)
        if (generated.isNotEmpty()) {
            userPreferencesRepository.saveYourMixSongIds(generated.map { it.id })
        }
        return generated
    }

    private suspend fun getDailyMixSongList(): List<Song> {
        val persistedIds = userPreferencesRepository.dailyMixSongIdsFlow.first()
        if (persistedIds.isNotEmpty()) {
            val songs = musicRepository.getSongsByIds(persistedIds).first()
            if (songs.isNotEmpty()) {
                val songMap = songs.associateBy { it.id }
                val ordered = persistedIds.mapNotNull { songMap[it] }
                if (ordered.isNotEmpty()) return ordered
            }
        }
        val allSongs = musicRepository.getAllSongsOnce()
        if (allSongs.isEmpty()) return emptyList()
        val favIds = musicRepository.getFavoriteSongsOnce().map { it.id }.toSet()
        val generated = dailyMixManager.generateDailyMix(allSongs, favIds)
        if (generated.isNotEmpty()) {
            userPreferencesRepository.saveDailyMixSongIds(generated.map { it.id })
        }
        return generated
    }

    private suspend fun getRecentSongs(offset: Int, limit: Int): List<MediaItem> {
        return getRecentSongList()
            .drop(offset)
            .take(limit)
            .map { buildPlayableSongItem(it, CONTEXT_TYPE_RECENT, null, RECENT_ID) }
    }

    private suspend fun getFavoriteSongs(offset: Int, limit: Int): List<MediaItem> {
        val songs = musicRepository.getFavoriteSongsPage(limit = limit, offset = offset)
        return songs
            .map { buildPlayableSongItem(it, CONTEXT_TYPE_FAVORITES, null, FAVORITES_ID) }
    }

    private suspend fun getPlaylists(offset: Int, limit: Int): List<MediaItem> {
        val playlists = playlistPreferencesRepository.userPlaylistsFlow.first()
        return playlists
            .drop(offset)
            .take(limit)
            .map { buildBrowsablePlaylistItem(it) }
    }

    private suspend fun getAlbums(offset: Int, limit: Int): List<MediaItem> {
        val albums = musicRepository.getAlbumsPage(limit = limit, offset = offset, minTracks = 1)
        return albums
            .map { buildBrowsableAlbumItem(it) }
    }

    private suspend fun getArtists(offset: Int, limit: Int): List<MediaItem> {
        val artists = musicRepository.getArtistsPage(limit = limit, offset = offset)
        return artists
            .map { buildBrowsableArtistItem(it) }
    }

    private suspend fun getAllSongs(offset: Int, limit: Int): List<MediaItem> {
        if (limit <= 0) return emptyList()
        if (offset == 0) {
            val songLimit = (limit - 1).coerceAtLeast(1)
            val songs = musicRepository.getSongsPage(limit = songLimit, offset = 0)
            if (songs.isEmpty()) return emptyList()
            val mappedSongs = if (limit == 1) {
                emptyList()
            } else {
                songs.map { buildPlayableSongItem(it, CONTEXT_TYPE_ALL_SONGS, null, SONGS_ID) }
            }
            return listOf(buildShuffleAllActionItem()) + mappedSongs
        }

        val adjustedOffset = offset - 1
        val songs = musicRepository.getSongsPage(limit = limit, offset = adjustedOffset)
        return songs
            .map { buildPlayableSongItem(it, CONTEXT_TYPE_ALL_SONGS, null, SONGS_ID) }
    }

    private suspend fun getFolderItems(offset: Int, limit: Int): List<MediaItem> {
        val folders = runCatching {
            musicRepository.getMusicFolders(StorageFilter.ALL).first()
        }.getOrElse { emptyList() }
        return folders.drop(offset).take(limit).map { folder ->
            buildBrowsableFolderItem(folder)
        }
    }

    private suspend fun getFolderChildren(parentId: String, offset: Int, limit: Int): List<MediaItem> {
        val folderPath = decodePath(parentId.removePrefix(FOLDER_PREFIX))
        val folder = findMusicFolder(folderPath) ?: return emptyList()

        val subFolders = folder.subFolders.map { subFolder ->
            buildBrowsableFolderItem(subFolder)
        }
        val rawSongs = if (folder.songs.any { it.contentUriString.isBlank() }) {
            musicRepository.getSongsByIds(folder.songs.map { it.id }).first()
        } else {
            folder.songs
        }
        val songs = rawSongs.map { song ->
            buildPlayableSongItem(
                song = song,
                contextType = CONTEXT_TYPE_FOLDER,
                contextId = encodePath(folder.path),
                parentId = parentId
            )
        }
        val allChildren = subFolders + songs
        return allChildren.drop(offset).take(limit)
    }

    private suspend fun getChildrenForPrefix(parentId: String, offset: Int, limit: Int): List<MediaItem> {
        if (parentId.startsWith(FOLDER_PREFIX)) {
            return getFolderChildren(parentId, offset, limit)
        }
        val context = resolveContextFromParent(parentId) ?: return emptyList()
        val songs = getSongsForContext(context.first, context.second)
        return songs.drop(offset)
            .take(limit)
            .map { song ->
                buildPlayableSongItem(
                    song = song,
                    contextType = context.first,
                    contextId = context.second,
                    parentId = parentId
                )
            }
    }

    suspend fun getSongsForContext(contextType: String, contextId: String?): List<Song> {
        return when (contextType) {
            CONTEXT_TYPE_YOUR_MIX -> getYourMixSongList()
            CONTEXT_TYPE_DAILY_MIX -> getDailyMixSongList()
            CONTEXT_TYPE_RECENT -> getRecentSongList()
            CONTEXT_TYPE_FAVORITES -> musicRepository.getFavoriteSongsOnce()
            CONTEXT_TYPE_ALL_SONGS -> musicRepository.getAllSongsOnce()
            CONTEXT_TYPE_SHUFFLE_ALL -> {
                musicRepository.getRandomSongs(DEFAULT_SHUFFLE_QUEUE_LIMIT)
                    .ifEmpty { musicRepository.getAllSongsOnce().shuffled() }
            }
            CONTEXT_TYPE_FOLDER -> {
                val folderPath = contextId?.let { decodePath(it) } ?: return emptyList()
                val folder = findMusicFolder(folderPath) ?: return emptyList()
                val rawSongs = if (folder.songs.isNotEmpty()) {
                    folder.songs
                } else {
                    folder.collectAllSongs()
                }
                if (rawSongs.any { it.contentUriString.isBlank() }) {
                    musicRepository.getSongsByIds(rawSongs.map { it.id }).first()
                } else {
                    rawSongs
                }
            }
            CONTEXT_TYPE_ALBUM -> {
                val albumId = contextId?.toLongOrNull() ?: return emptyList()
                musicRepository.getSongsForAlbum(albumId).first()
            }
            CONTEXT_TYPE_ARTIST -> {
                val artistId = contextId?.toLongOrNull() ?: return emptyList()
                musicRepository.getSongsForArtist(artistId).first()
            }
            CONTEXT_TYPE_PLAYLIST -> {
                val playlistId = contextId ?: return emptyList()
                val playlist = playlistPreferencesRepository.userPlaylistsFlow.first()
                    .find { it.id == playlistId } ?: return emptyList()
                val songs = musicRepository.getSongsByIds(playlist.songIds).first()
                val songsById = songs.associateBy { it.id }
                playlist.songIds.mapNotNull { id -> songsById[id] }
            }
            else -> emptyList()
        }
    }

    fun resolveContextFromContainerMediaId(mediaId: String): Pair<String, String?>? {
        return when {
            mediaId == YOUR_MIX_ID -> CONTEXT_TYPE_YOUR_MIX to null
            mediaId == DAILY_MIX_ID -> CONTEXT_TYPE_DAILY_MIX to null
            mediaId == RECENT_ID -> CONTEXT_TYPE_RECENT to null
            mediaId == FAVORITES_ID -> CONTEXT_TYPE_FAVORITES to null
            mediaId == SONGS_ID -> CONTEXT_TYPE_ALL_SONGS to null
            mediaId == SHUFFLE_ALL_ID -> CONTEXT_TYPE_SHUFFLE_ALL to null
            mediaId == FOLDERS_ID -> CONTEXT_TYPE_ALL_SONGS to null
            mediaId.startsWith(FOLDER_PREFIX) -> {
                CONTEXT_TYPE_FOLDER to mediaId.removePrefix(FOLDER_PREFIX)
            }
            else -> resolveContextFromParent(mediaId)
        }
    }

    private fun resolveContextFromParent(parentId: String): Pair<String, String?>? {
        return when {
            parentId == YOUR_MIX_ID -> CONTEXT_TYPE_YOUR_MIX to null
            parentId == DAILY_MIX_ID -> CONTEXT_TYPE_DAILY_MIX to null
            parentId == RECENT_ID -> CONTEXT_TYPE_RECENT to null
            parentId == FAVORITES_ID -> CONTEXT_TYPE_FAVORITES to null
            parentId == SONGS_ID -> CONTEXT_TYPE_ALL_SONGS to null
            parentId.startsWith(FOLDER_PREFIX) -> {
                CONTEXT_TYPE_FOLDER to parentId.removePrefix(FOLDER_PREFIX)
            }
            parentId.startsWith(ALBUM_PREFIX) -> {
                CONTEXT_TYPE_ALBUM to parentId.removePrefix(ALBUM_PREFIX)
            }
            parentId.startsWith(ARTIST_PREFIX) -> {
                CONTEXT_TYPE_ARTIST to parentId.removePrefix(ARTIST_PREFIX)
            }
            parentId.startsWith(PLAYLIST_PREFIX) -> {
                CONTEXT_TYPE_PLAYLIST to parentId.removePrefix(PLAYLIST_PREFIX)
            }
            else -> null
        }
    }

    private suspend fun getRecentSongList(): List<Song> {
        val engagements = engagementDao.getRecentlyPlayedSongs(MAX_RECENT_SONGS)
        if (engagements.isEmpty()) return emptyList()

        val songIds = engagements.map { it.songId }
        val songs = musicRepository.getSongsByIds(songIds).first()
        val songsById = songs.associateBy { it.id }
        return songIds.mapNotNull { id -> songsById[id] }
    }

    // --- MediaItem builders ---

    private fun buildCategoryRootItem(
        mediaId: String,
        title: String,
        @DrawableRes iconResId: Int,
        mediaType: Int,
        browsableChildrenStyle: Int? = null,
        playableChildrenStyle: Int? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
            browsableChildrenStyle?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, it)
            }
            playableChildrenStyle?.let {
                putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE, it)
            }
        }
        return buildBrowsableItem(
            mediaId = mediaId,
            title = title,
            artworkUri = resourceDrawableUri(iconResId),
            mediaType = mediaType,
            extras = extras
        )
    }

    private fun buildShuffleAllActionItem(): MediaItem {
        val extras = Bundle().apply {
            putString(CONTEXT_TYPE_EXTRA, CONTEXT_TYPE_SHUFFLE_ALL)
            putString(CONTEXT_PARENT_ID_EXTRA, SONGS_ID)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_CATEGORY_LIST_ITEM
            )
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(safeString(R.string.tile_shuffle_all, "Shuffle All"))
            .setSubtitle(safeString(R.string.shortcut_shuffle_long, "Shuffle all songs"))
            .setArtworkUri(resourceDrawableUri(R.drawable.rounded_shuffle_24))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(SHUFFLE_ALL_ID)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildBrowsableItem(
        mediaId: String,
        title: String,
        artworkUri: Uri?,
        mediaType: Int,
        extras: Bundle? = null
    ): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
        artworkUri?.let { metadata.setArtworkUri(it) }
        extras?.takeIf { !it.isEmpty }?.let { metadata.setExtras(it) }

        return MediaItem.Builder()
            .setMediaId(mediaId)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildPlayableSongItem(
        song: Song,
        contextType: String? = null,
        contextId: String? = null,
        parentId: String? = null,
        groupTitle: String? = null,
        contentStyle: Int? = null
    ): MediaItem {
        val baseMetadata = MediaItemBuilder.buildMediaMetadataForExternalController(context, song)
        val mergedExtras = Bundle().apply {
            baseMetadata.extras?.let { putAll(it) }
            contextType?.let { putString(CONTEXT_TYPE_EXTRA, it) }
            contextId?.let { putString(CONTEXT_ID_EXTRA, it) }
            parentId?.let { putString(CONTEXT_PARENT_ID_EXTRA, it) }
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
            contentStyle?.let { putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM, it) }
        }
        val metadata = baseMetadata.buildUpon()
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .setExtras(mergedExtras)
            .build()

        return MediaItem.Builder()
            .setMediaId(song.id)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun buildBrowsableAlbumItem(
        album: Album,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }
        val artworkUri = MediaItemBuilder.externalControllerArtworkUri(context, album.albumArtUriString)
            ?: resourceDrawableUri(R.drawable.rounded_album_24)
        val metadata = MediaMetadata.Builder()
            .setTitle(album.title)
            .setArtist(album.artist)
            .setSubtitle(album.artist)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS)
            .setExtras(extras)

        return MediaItem.Builder()
            .setMediaId(ALBUM_PREFIX + album.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildBrowsableArtistItem(
        artist: Artist,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }
        val artworkUri = MediaItemBuilder.externalControllerArtworkUri(context, artist.effectiveImageUrl)
            ?: resourceDrawableUri(R.drawable.rounded_artist_24)
        val metadata = MediaMetadata.Builder()
            .setTitle(artist.name)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS)
            .setExtras(extras)

        return MediaItem.Builder()
            .setMediaId(ARTIST_PREFIX + artist.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun buildBrowsablePlaylistItem(
        playlist: Playlist,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }
        val artworkUri = MediaItemBuilder.externalControllerArtworkUri(context, playlist.coverImageUri)
            ?: resourceDrawableUri(R.drawable.rounded_queue_music_24)
        val metadata = MediaMetadata.Builder()
            .setTitle(playlist.name)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS)
            .setExtras(extras)

        return MediaItem.Builder()
            .setMediaId(PLAYLIST_PREFIX + playlist.id)
            .setMediaMetadata(metadata.build())
            .build()
    }

    private fun artistWithFallback(artist: Artist): Artist = artist

    private fun resourceDrawableUri(@DrawableRes drawableResId: Int): Uri? {
        val pkg = runCatching { context.packageName }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: DEFAULT_APP_PACKAGE
        return Uri.parse("${ContentResolver.SCHEME_ANDROID_RESOURCE}://$pkg/$drawableResId")
    }

    private fun safeString(resId: Int, fallback: String): String {
        return runCatching { context.getString(resId) }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: fallback
    }

    private suspend fun findMusicFolder(targetPath: String): MusicFolder? {
        val folders = runCatching {
            musicRepository.getMusicFolders(StorageFilter.ALL).first()
        }.getOrElse { emptyList() }
        return findFolderRecursively(targetPath, folders)
    }

    private fun findFolderRecursively(targetPath: String, folders: List<MusicFolder>): MusicFolder? {
        val queue = ArrayDeque(folders)
        while (queue.isNotEmpty()) {
            val folder = queue.removeFirst()
            if (folder.path == targetPath) {
                return folder
            }
            folder.subFolders.forEach(queue::addLast)
        }
        return null
    }

    private fun MusicFolder.collectAllSongs(): List<Song> {
        return songs + subFolders.flatMap { it.collectAllSongs() }
    }

    private fun formatFolderSubtitle(folder: MusicFolder): String {
        val count = folder.totalSongCount
        return runCatching {
            if (count == 1) {
                context.getString(R.string.song_count_singular, count)
            } else {
                context.getString(R.string.song_count_plural, count)
            }
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: if (count == 1) "$count song" else "$count songs"
    }

    private fun buildHomeFoldersCardItem(groupTitle: String? = null): MediaItem {
        val extras = Bundle().apply {
            putString(CONTEXT_TYPE_EXTRA, CONTEXT_TYPE_FOLDER)
            putString(CONTEXT_PARENT_ID_EXTRA, HOME_ID)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }

        val metadata = MediaMetadata.Builder()
            .setTitle(safeString(R.string.library_tab_folders, "Folders"))
            .setSubtitle(safeString(R.string.library_storage_internal, "Internal storage"))
            .setArtworkUri(resourceDrawableUri(R.drawable.rounded_folder_24))
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(FOLDERS_ID)
            .setMediaMetadata(metadata)
            .build()
    }

    private fun encodePath(path: String): String {
        return runCatching { Uri.encode(path) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: java.net.URLEncoder.encode(path, "UTF-8")
    }

    private fun decodePath(encoded: String): String {
        return runCatching { Uri.decode(encoded) }.getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: runCatching { java.net.URLDecoder.decode(encoded, "UTF-8") }.getOrDefault(encoded)
    }

    private fun buildBrowsableFolderItem(
        folder: MusicFolder,
        groupTitle: String? = null
    ): MediaItem {
        val extras = Bundle().apply {
            putString(CONTEXT_TYPE_EXTRA, CONTEXT_TYPE_FOLDER)
            putString(CONTEXT_ID_EXTRA, encodePath(folder.path))
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_SINGLE_ITEM,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }
        val firstSongArt = folder.songs.firstOrNull { it.albumArtUriString?.isNotBlank() == true }?.albumArtUriString
            ?: folder.subFolders.firstNotNullOfOrNull { sub ->
                sub.songs.firstOrNull { it.albumArtUriString?.isNotBlank() == true }?.albumArtUriString
            }
        val artworkUri = firstSongArt?.let {
            MediaItemBuilder.externalControllerArtworkUri(context, it)
        } ?: resourceDrawableUri(R.drawable.rounded_folder_24)

        val metadata = MediaMetadata.Builder()
            .setTitle(folder.name.ifBlank { safeString(R.string.library_folder_name_fallback, "Folder") })
            .setSubtitle(formatFolderSubtitle(folder))
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
            .setExtras(extras)
            .build()

        return MediaItem.Builder()
            .setMediaId(FOLDER_PREFIX + encodePath(folder.path))
            .setMediaMetadata(metadata)
            .build()
    }
}
