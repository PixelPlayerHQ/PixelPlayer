package com.pixel.player.data.service.auto

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.provider.MediaStore
import androidx.annotation.OptIn
import androidx.annotation.StringRes
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaConstants
import com.pixel.player.R
import com.pixel.player.data.database.EngagementDao
import com.pixel.player.data.database.PlaylistEntity
import com.pixel.player.data.keepplaying.KeepPlayingSource
import com.pixel.player.data.model.Album
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Genre
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.SortOption
import com.pixel.player.data.model.StorageFilter
import com.pixel.player.data.navidrome.NavidromeAccountsLoader
import com.pixel.player.data.playlist.PlaylistContents
import com.pixel.player.data.playlist.inCustomOrder
import com.pixel.player.data.preferences.PlaylistPreferencesRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import com.pixel.player.data.provider.PictureKind
import com.pixel.player.data.provider.SharedArtworkContentProvider
import com.pixel.player.data.radio.RadioLibraryStore
import com.pixel.player.data.radio.RadioStationMedia
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.utils.MediaItemBuilder
import com.pixel.player.utils.albumLabel
import com.pixel.player.utils.artistLabel
import com.pixel.player.utils.foldText
import com.pixel.player.utils.titleLabel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Offset and size of one requested page. Larger requests are capped at [MAX_PAGE_SIZE]; [isCut]
 * tells that the browser asked for more than that, and may never ask for the rest.
 */
internal data class AutoPage(val offset: Int, val limit: Int, val isCut: Boolean = false) {

    fun <T> slice(items: List<T>): List<T> {
        if (offset >= items.size) return emptyList()
        val end = (offset.toLong() + limit).coerceAtMost(items.size.toLong()).toInt()
        return items.subList(offset, end)
    }

    companion object {
        /**
         * Legacy browsers such as Android Auto ask for whole folders at once. Larger lists cost
         * a long binder transfer and the car cannot show them while driving anyway.
         */
        const val MAX_PAGE_SIZE = 200

        fun of(page: Int, pageSize: Int): AutoPage {
            val size = if (pageSize in 1..MAX_PAGE_SIZE) pageSize else MAX_PAGE_SIZE
            val offset = (page.coerceAtLeast(0).toLong() * size)
                .coerceAtMost(Int.MAX_VALUE.toLong())
                .toInt()
            return AutoPage(offset = offset, limit = size, isCut = size != pageSize)
        }
    }
}

/** Songs to queue, the one to start from, and the playlist they belong to (if any). */
internal data class AutoQueue(
    val songs: List<Song>,
    val startIndex: Int,
    val playlistId: String? = null,
)

/**
 * The part of a list queued when a song starts from a large folder: at most [maxSize] items,
 * starting up to [leadIn] items before [index] so Previous still works.
 */
internal fun autoQueueWindow(
    size: Int,
    index: Int,
    maxSize: Int = AutoMediaBrowseTree.MAX_QUEUE_SIZE,
    leadIn: Int = AutoMediaBrowseTree.QUEUE_LEAD_IN,
): IntRange {
    if (size <= 0) return IntRange.EMPTY
    val safeIndex = index.coerceIn(0, size - 1)
    val start = (safeIndex - leadIn).coerceIn(0, (size - maxSize).coerceAtLeast(0))
    return start until (start + maxSize).coerceAtMost(size)
}

/** A "play …" voice request, from the search query and the structured MediaStore extras. */
internal data class AutoVoiceRequest(
    val query: String,
    val focus: Focus = Focus.ANY,
    val artist: String? = null,
    val album: String? = null,
    val title: String? = null,
    val playlist: String? = null,
    val genre: String? = null,
) {
    enum class Focus { ANY, SONG, ALBUM, ARTIST, PLAYLIST, GENRE }

    /**
     * This request without what follows the plain names: an assistant names an album as its own
     * catalog does, "Hamilton (Original Broadway Cast Recording)", and the library often doesn't.
     */
    fun withPlainNames(): AutoVoiceRequest = copy(
        album = album?.let(::plainName),
        title = title?.let(::plainName),
        playlist = playlist?.let(::plainName),
    )

    private fun plainName(name: String): String = name.replace(NAME_SUFFIX, "")

    companion object {
        /** From a bracket or a separate dash on, unless the name starts with it. */
        private val NAME_SUFFIX = Regex("""(?<=\S)\s+(?:[(\[]|[-–—]\s).*$""")

        fun from(query: String, extras: Bundle?): AutoVoiceRequest {
            val focus = when (extras?.getString(MediaStore.EXTRA_MEDIA_FOCUS)) {
                MediaStore.Audio.Media.ENTRY_CONTENT_TYPE -> Focus.SONG
                MediaStore.Audio.Albums.ENTRY_CONTENT_TYPE -> Focus.ALBUM
                MediaStore.Audio.Artists.ENTRY_CONTENT_TYPE -> Focus.ARTIST
                MediaStore.Audio.Playlists.ENTRY_CONTENT_TYPE -> Focus.PLAYLIST
                MediaStore.Audio.Genres.ENTRY_CONTENT_TYPE -> Focus.GENRE
                else -> Focus.ANY
            }
            return AutoVoiceRequest(
                query = query,
                focus = focus,
                artist = extras?.getString(MediaStore.EXTRA_MEDIA_ARTIST)?.takeIf { it.isNotBlank() },
                album = extras?.getString(MediaStore.EXTRA_MEDIA_ALBUM)?.takeIf { it.isNotBlank() },
                title = extras?.getString(MediaStore.EXTRA_MEDIA_TITLE)?.takeIf { it.isNotBlank() },
                playlist = extras?.getString(MediaStore.EXTRA_MEDIA_PLAYLIST)?.takeIf { it.isNotBlank() },
                genre = extras?.getString(MediaStore.EXTRA_MEDIA_GENRE)?.takeIf { it.isNotBlank() },
            )
        }
    }
}

/** Reads the children of one folder, a stretch at a time. */
private fun interface FolderReader {
    suspend fun read(page: AutoPage): List<MediaItem>
}

/**
 * The media library browsed from Android Auto and other media browsers: Recently played,
 * Liked songs, Playlists, Albums, Artists and Songs. Local and Navidrome/Jellyfin songs are
 * listed alike; cloud songs play through the engine's usual stream resolution.
 */
@OptIn(UnstableApi::class)
@Singleton
class AutoMediaBrowseTree @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicRepository: MusicRepository,
    private val playlistPreferencesRepository: PlaylistPreferencesRepository,
    private val playlistContents: PlaylistContents,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val engagementDao: EngagementDao,
    private val radioLibraryStore: RadioLibraryStore,
    private val navidromeAccountsLoader: NavidromeAccountsLoader,
) {

    internal fun rootItem(childLimit: Int?): MediaItem = folderItem(
        node = AutoNode.Root(childLimit),
        title = context.getString(R.string.app_name),
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
    )

    /** Children of [parentId], or null when it is not a folder of this tree. */
    internal suspend fun children(parentId: String, page: AutoPage): List<MediaItem>? {
        return when (val node = AutoMediaIds.parse(parentId)) {
            is AutoNode.Root -> page.slice(rootChildren(node.childLimit))
            is AutoNode.More -> page.slice(visibleCategories().drop(node.fromIndex).map(::categoryItem))
            is AutoNode.Category, is AutoNode.Album, is AutoNode.Artist, is AutoNode.Playlist ->
                folderChildren(node, page)
            is AutoNode.Part -> partChildren(node, page)
            is AutoNode.Parts -> page.slice(partItems(node.folder))
            is AutoNode.Track, null -> null
        }
    }

    internal suspend fun item(mediaId: String): MediaItem? {
        return when (val node = AutoMediaIds.parse(mediaId)) {
            is AutoNode.Root -> rootItem(node.childLimit)
            is AutoNode.More -> moreItem(node)
            is AutoNode.Category -> categoryItem(node.category)
            is AutoNode.Album -> musicRepository.getAlbumById(node.albumId).first()?.let(::albumItem)
            is AutoNode.Artist -> musicRepository.getArtistById(node.artistId).first()?.let(::artistItem)
            is AutoNode.Playlist -> playlistPreferencesRepository.getPlaylistOnce(node.playlistId)
                ?.let { playlistItem(it.id, it.name, it.coverImageUri) }
            is AutoNode.Part -> readerOf(node.folder).read(AutoPage(node.offset, limit = 1)).firstOrNull()
                ?.let { partItem(node, first = it) }
            is AutoNode.Parts -> restItem(node, node.folder)
            is AutoNode.Track -> (radioSong(node.songId) ?: musicRepository.getSong(node.songId).first())
                ?.let { songItem(it, parent = node.parent, copy = node.copy) }
            null -> null
        }
    }

    /** Songs, albums, artists and playlists matching [query], each group under its own title. */
    internal suspend fun search(query: String): List<MediaItem> {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return emptyList()

        val storageFilter = storageFilter()
        val songs = musicRepository.searchSongs(trimmed, storageFilter).first()
            .take(MAX_SEARCH_SONGS)
        val albums = musicRepository
            .searchAlbums(trimmed, userPreferencesRepository.minTracksPerAlbumFlow.first(), storageFilter).first()
            .take(MAX_SEARCH_GROUP)
        val artists = musicRepository
            .searchArtists(trimmed, userPreferencesRepository.minTracksPerArtistFlow.first(), storageFilter).first()
            .take(MAX_SEARCH_GROUP)
        val playlists = musicRepository.searchPlaylists(trimmed).take(MAX_SEARCH_GROUP)

        val songsTitle = label(AutoCategory.SONGS)
        val albumsTitle = label(AutoCategory.ALBUMS)
        val artistsTitle = label(AutoCategory.ARTISTS)
        val playlistsTitle = label(AutoCategory.PLAYLISTS)
        return buildList(songs.size + albums.size + artists.size + playlists.size) {
            // A song found by search plays on with the rest of its album.
            songs.forEach { add(songItem(it, AutoNode.Album(it.albumId), groupTitle = songsTitle)) }
            albums.forEach { add(albumItem(it, groupTitle = albumsTitle)) }
            artists.forEach { add(artistItem(it, groupTitle = artistsTitle)) }
            playlists.forEach { add(playlistItem(it.id, it.name, it.coverImageUri, groupTitle = playlistsTitle)) }
        }
    }

    /**
     * Queue for a browse id: a song in a folder queues that folder from the song, a folder
     * queues itself from the start. Plain song ids return null and keep the caller's queue.
     */
    internal suspend fun queueFor(mediaId: String): AutoQueue? {
        return when (val node = AutoMediaIds.parse(mediaId)) {
            is AutoNode.Track -> node.parent?.let { folderQueue(it, node) }
            is AutoNode.Category -> node.takeIf { it.category.holdsSongs }?.let { folderQueue(it, track = null) }
            is AutoNode.Album, is AutoNode.Artist, is AutoNode.Playlist -> folderQueue(node, track = null)
            is AutoNode.Root, is AutoNode.More, is AutoNode.Part, is AutoNode.Parts, null -> null
        }
    }

    /**
     * Queue for what somebody said. When the library doesn't have the names an assistant made of
     * it, the same names without their suffixes are tried, and then the words as they were said.
     */
    internal suspend fun voiceQueue(request: AutoVoiceRequest): AutoQueue? {
        namedQueue(request)?.let { return it }
        if (request.focus == AutoVoiceRequest.Focus.ANY) return null
        val plainRequest = request.withPlainNames()
        if (plainRequest != request) namedQueue(plainRequest, exact = true)?.let { return it }
        return request.query.trim().takeIf { it.isNotEmpty() }?.let { queueForWords(it) }
    }

    /**
     * Queue for the album, artist, playlist, genre or song [request] names, else the closest match
     * unless it has to be [exact]; null when there is none. Without a focus, [queueForWords] decides.
     * An empty query plays recently played songs, or the library when nothing was played yet.
     */
    internal suspend fun namedQueue(request: AutoVoiceRequest, exact: Boolean = false): AutoQueue? {
        val query = request.query.trim()
        return when (request.focus) {
            AutoVoiceRequest.Focus.ARTIST -> artistQueue(request.artist ?: query, exact)
            AutoVoiceRequest.Focus.ALBUM -> albumQueue(request.album ?: query, request.artist, exact)
            AutoVoiceRequest.Focus.PLAYLIST -> playlistQueue(request.playlist ?: query, exact)
            AutoVoiceRequest.Focus.GENRE -> genreQueue(request.genre ?: query)
            AutoVoiceRequest.Focus.SONG -> songQueue(request.title ?: query, request.artist, exact)
            AutoVoiceRequest.Focus.ANY -> if (query.isEmpty()) {
                queueOf(recentSongs(), startIndex = 0) ?: queueOf(
                    musicRepository.getSongsPage(limit = MAX_QUEUE_SIZE, offset = 0, storageFilter = storageFilter()),
                    startIndex = 0
                )
            } else {
                queueForWords(query)
            }
        }
    }

    /**
     * An artist, album or playlist named exactly like [query] first, then matching songs, then the
     * closest artist, album or playlist.
     */
    private suspend fun queueForWords(query: String): AutoQueue? =
        artistQueue(query, exact = true)
            ?: albumQueue(query, artist = null, exact = true)
            ?: playlistQueue(query, exact = true)
            ?: songQueue(query, artist = null)
            ?: artistQueue(query, exact = false)
            ?: albumQueue(query, artist = null, exact = false)
            ?: playlistQueue(query, exact = false)

    /**
     * What has changed in the library since this was collected, for the folders open on a car
     * screen. Waits for a pause, because a sync writes many times in a row.
     */
    @OptIn(FlowPreview::class)
    internal fun changes(): Flow<AutoChange> {
        fun Flow<*>.signal(change: AutoChange): Flow<AutoChange> =
            distinctUntilChanged().drop(1).debounce(CHANGE_SETTLE_MS).map { change }

        return merge(
            combine(
                musicRepository.libraryVersion,
                userPreferencesRepository.hideLocalMediaFlow,
                userPreferencesRepository.minTracksPerAlbumFlow,
                userPreferencesRepository.minTracksPerArtistFlow,
                userPreferencesRepository.groupByAlbumArtistFlow
            ) { version, hidesLocal, minPerAlbum, minPerArtist, groupsByAlbumArtist ->
                listOf(version, hidesLocal, minPerAlbum, minPerArtist, groupsByAlbumArtist)
            }.signal(AutoChange.LIBRARY),
            combine(
                playlistPreferencesRepository.userPlaylistsFlow,
                playlistPreferencesRepository.playlistSongOrderModesFlow,
                navidromeAccountsLoader.observeSwitchedOffPlaylists(),
                playlistPreferencesRepository.playlistsSortOptionFlow,
                playlistPreferencesRepository.playlistsCustomOrderFlow
            ) { playlists, orderModes, isSwitchedOff, sortOption, customOrder ->
                // The check itself stays equal when an account is switched; what it hides doesn't.
                listOf(playlists.filterNot { isSwitchedOff(it.id) }, orderModes, sortOption, customOrder)
            }.signal(AutoChange.PLAYLISTS),
            combine(
                musicRepository.getFavoriteSongOrderFlow(),
                userPreferencesRepository.likedSongsSortOptionFlow
            ) { songIds, sortOption -> songIds to sortOption }.signal(AutoChange.FAVORITES),
            engagementDao.observeLastPlayedTimestamp().signal(AutoChange.HISTORY),
            radioLibraryStore.favorites.signal(AutoChange.RADIO),
        )
    }

    // --- Folders ---

    /** Local files are left out while the user has the app show only the songs of servers. */
    private suspend fun storageFilter(): StorageFilter =
        if (userPreferencesRepository.hideLocalMediaFlow.first()) StorageFilter.ONLINE else StorageFilter.ALL

    private suspend fun rootChildren(childLimit: Int?): List<MediaItem> {
        val categories = visibleCategories()
        if (childLimit == null || childLimit >= categories.size) return categories.map(::categoryItem)
        // Browsers that show only a few root folders (Android Auto tabs) get the rest in Library.
        val shown = (childLimit - 1).coerceAtLeast(0)
        return categories.take(shown).map(::categoryItem) + moreItem(AutoNode.More(shown))
    }

    /** Every category, Radio only once there are favorite stations to list. */
    private suspend fun visibleCategories(): List<AutoCategory> {
        if (radioStations().isNotEmpty()) return AutoCategory.entries
        return AutoCategory.entries.filter { it != AutoCategory.RADIO }
    }

    private suspend fun radioStations(): List<Song> =
        radioLibraryStore.favoritesOnce().map(RadioStationMedia::toSong)

    private suspend fun radioSong(songId: String): Song? {
        if (!RadioStationMedia.isStation(songId)) return null
        return radioStations().firstOrNull { it.id == songId }
    }

    /**
     * A [page] of [folder]. A browser that asked for the whole folder gets the first children and,
     * as the last one, a folder that leads to the rest.
     */
    private suspend fun folderChildren(folder: AutoNode, page: AutoPage): List<MediaItem> {
        val reader = readerOf(folder)
        val children = reader.read(page)
        if (!page.isCut || page.offset > 0 || children.size < page.limit) return children
        if (reader.read(AutoPage(AutoPage.MAX_PAGE_SIZE, limit = 1)).isEmpty()) return children
        val hasSeveralParts = reader.read(AutoPage(2 * AutoPage.MAX_PAGE_SIZE, limit = 1)).isNotEmpty()
        val rest = if (hasSeveralParts) AutoNode.Parts(folder) else AutoNode.Part(folder, AutoPage.MAX_PAGE_SIZE)
        return children + restItem(rest, folder)
    }

    private suspend fun partChildren(part: AutoNode.Part, page: AutoPage): List<MediaItem> {
        val limit = page.limit.coerceAtMost(AutoPage.MAX_PAGE_SIZE - page.offset)
        if (limit <= 0) return emptyList()
        return readerOf(part.folder).read(AutoPage(part.offset + page.offset, limit))
    }

    /** A folder for every part of [folder] behind the first, so that none is more than two taps away. */
    private suspend fun partItems(folder: AutoNode): List<MediaItem> {
        val reader = readerOf(folder)
        return buildList {
            while (size < AutoPage.MAX_PAGE_SIZE) {
                val part = AutoNode.Part(folder, offset = (size + 1) * AutoPage.MAX_PAGE_SIZE)
                val first = reader.read(AutoPage(part.offset, limit = 1)).firstOrNull() ?: break
                add(partItem(part, first))
            }
        }
    }

    /** What can't be queried by page is loaded once, when the reader is made. */
    private suspend fun readerOf(folder: AutoNode): FolderReader {
        if (folder !is AutoNode.Category) return songsReader(songsIn(folder), folder)
        val storageFilter = storageFilter()
        return when (folder.category) {
            AutoCategory.RECENT, AutoCategory.RADIO -> songsReader(songsIn(folder), folder)
            AutoCategory.FAVORITES -> {
                val sortOption = favoritesSortOption()
                FolderReader { page ->
                    musicRepository
                        .getFavoriteSongsPage(page.limit, page.offset, sortOption, storageFilter)
                        .map { songItem(it, parent = folder) }
                }
            }
            AutoCategory.PLAYLISTS -> {
                val isSwitchedOff = navidromeAccountsLoader.observeSwitchedOffPlaylists().first()
                val rows = playlistPreferencesRepository.getPlaylistRowsOnce().filterNot { isSwitchedOff(it.id) }
                    .inOrderOfApp()
                FolderReader { page -> page.slice(rows).map { playlistItem(it.id, it.name, it.coverImageUri) } }
            }
            AutoCategory.ALBUMS -> {
                val minTracks = userPreferencesRepository.minTracksPerAlbumFlow.first()
                FolderReader { page ->
                    musicRepository.getAlbumsPage(
                        limit = page.limit,
                        offset = page.offset,
                        storageFilter = storageFilter,
                        minTracks = minTracks
                    ).map(::albumItem)
                }
            }
            AutoCategory.ARTISTS -> FolderReader { page ->
                musicRepository
                    .getArtistsPage(limit = page.limit, offset = page.offset, storageFilter = storageFilter)
                    .map(::artistItem)
            }
            AutoCategory.SONGS -> FolderReader { page ->
                musicRepository
                    .getSongsPage(limit = page.limit, offset = page.offset, storageFilter = storageFilter)
                    .map { songItem(it, parent = folder) }
            }
        }
    }

    /** Playlists are listed by their last change, or in the user's own order when the app shows them so. */
    private suspend fun List<PlaylistEntity>.inOrderOfApp(): List<PlaylistEntity> {
        val sortKey = playlistPreferencesRepository.playlistsSortOptionFlow.first()
        if (sortKey != SortOption.PlaylistCustomOrder.storageKey) return this
        return inCustomOrder(playlistPreferencesRepository.playlistsCustomOrderFlow.first(), { it.id }, { it.createdAt })
    }

    /** Liked songs are listed by title, or in the user's own order when the app shows them so. */
    private suspend fun favoritesSortOption(): SortOption {
        val sortKey = userPreferencesRepository.likedSongsSortOptionFlow.first()
        return if (sortKey == SortOption.LikedSongCustomOrder.storageKey) SortOption.LikedSongCustomOrder
        else SortOption.LikedSongTitleAZ
    }

    private fun songsReader(songs: List<Song>, folder: AutoNode): FolderReader {
        val copiesSeen = HashMap<String, Int>()
        val songsWithCopy = songs.map { song ->
            val copy = copiesSeen[song.id] ?: 0
            copiesSeen[song.id] = copy + 1
            song to copy
        }
        return FolderReader { page -> page.slice(songsWithCopy).map { (song, copy) -> songItem(song, folder, copy) } }
    }

    private suspend fun songsIn(folder: AutoNode): List<Song> = when (folder) {
        is AutoNode.Album -> albumSongs(folder.albumId)
        is AutoNode.Artist -> artistSongs(folder.artistId)
        is AutoNode.Playlist -> playlistContents.songsOf(folder.playlistId)?.songs.orEmpty()
        is AutoNode.Category -> when (folder.category) {
            AutoCategory.RECENT -> recentSongs()
            AutoCategory.RADIO -> radioStations()
            else -> emptyList()
        }
        else -> emptyList()
    }

    private suspend fun albumSongs(albumId: Long): List<Song> =
        musicRepository.getSongsForAlbum(albumId).first().shownBy(storageFilter())

    private suspend fun artistSongs(artistId: Long): List<Song> =
        musicRepository.getSongsForArtist(artistId).first().shownBy(storageFilter())

    private fun List<Song>.shownBy(storageFilter: StorageFilter): List<Song> =
        filter { KeepPlayingSource.of(it).isShownBy(storageFilter) }

    private suspend fun recentSongs(): List<Song> {
        val ids = engagementDao.getRecentlyPlayedSongs(MAX_RECENT_SONGS).map { it.songId }
        return songsByIds(ids)
    }

    /** Songs for [ids] in the order of [ids]; ids missing from the library are skipped. */
    private suspend fun songsByIds(ids: List<String>): List<Song> {
        if (ids.isEmpty()) return emptyList()
        val byId = musicRepository.getSongsByIdsOnce(ids).associateBy { it.id }
        return ids.mapNotNull(byId::get)
    }

    // --- Queues ---

    /** The songs of [folder], from [track] on when one was picked. */
    private suspend fun folderQueue(folder: AutoNode, track: AutoNode.Track?): AutoQueue? {
        val sortedIds = when ((folder as? AutoNode.Category)?.category) {
            AutoCategory.SONGS -> musicRepository.getSongIdsSorted(SortOption.SongDefaultOrder, storageFilter())
            AutoCategory.FAVORITES ->
                musicRepository.getFavoriteSongIdsSorted(favoritesSortOption(), storageFilter())
            else -> null
        }
        if (sortedIds != null) {
            return sortedIdsQueue(sortedIds.map(Long::toString), track?.songId) ?: track?.let { singleSongQueue(it.songId) }
        }

        val playlist = (folder as? AutoNode.Playlist)?.let {
            // The picked song is in the list as it was shown, which may not be the one its rule makes now.
            playlistContents.songsOf(it.playlistId, refresh = track == null)
        }
        val songs = playlist?.songs ?: songsIn(folder)
        val index = track?.let { indexOf(it, songs) } ?: 0
        if (index < 0) return track?.let { singleSongQueue(it.songId) }
        return queueOf(songs, index, playlistId = playlist?.playlist?.id)
    }

    /** Where [track] is in [songs]: the copy that was picked, or the last one when there are fewer by now. */
    private fun indexOf(track: AutoNode.Track, songs: List<Song>): Int {
        var index = -1
        var copy = 0
        songs.forEachIndexed { position, song ->
            if (song.id == track.songId) {
                index = position
                if (copy++ == track.copy) return index
            }
        }
        return index
    }

    /** Loads only the window around [songId] so a large library never becomes one huge queue. */
    private suspend fun sortedIdsQueue(sortedIds: List<String>, songId: String?): AutoQueue? {
        val index = songId?.let(sortedIds::indexOf) ?: 0
        if (index < 0) return null
        val window = autoQueueWindow(sortedIds.size, index)
        if (window.isEmpty()) return null
        val songs = songsByIds(sortedIds.subList(window.first, window.last + 1))
        val startIndex = songId?.let { id -> songs.indexOfFirst { it.id == id } } ?: 0
        if (startIndex < 0) return null
        return AutoQueue(songs, startIndex)
    }

    private suspend fun singleSongQueue(songId: String): AutoQueue? =
        queueOf(songsByIds(listOf(songId)), startIndex = 0)

    private fun queueOf(songs: List<Song>, startIndex: Int, playlistId: String? = null): AutoQueue? {
        if (songs.isEmpty()) return null
        val window = autoQueueWindow(songs.size, startIndex)
        return AutoQueue(
            songs = songs.subList(window.first, window.last + 1),
            startIndex = startIndex - window.first,
            playlistId = playlistId,
        )
    }

    private suspend fun artistQueue(name: String, exact: Boolean): AutoQueue? {
        val artist = pickByName(
            musicRepository.searchArtists(name.trim(), storageFilter = storageFilter()).first(), name, exact
        ) { it.name } ?: return null
        return queueOf(artistSongs(artist.id), startIndex = 0)
    }

    /**
     * Of several albums with the same name, the one by [artist]. An album that is hidden for having
     * few tracks still plays when it is named, but is not offered as the closest match.
     */
    private suspend fun albumQueue(name: String, artist: String?, exact: Boolean): AutoQueue? {
        val foldedName = foldText(name.trim())
        if (foldedName.isEmpty()) return null
        val foldedArtist = artist?.let { foldText(it.trim()) }.orEmpty()

        fun List<Album>.preferredByArtist(): Album? = firstOrNull { album ->
            foldedArtist.isNotEmpty() && foldedArtist in foldText("${album.albumArtist.orEmpty()} ${album.artist}")
        } ?: firstOrNull()

        val storageFilter = storageFilter()
        val named = musicRepository.searchAlbums(name.trim(), storageFilter = storageFilter).first()
            .filter { foldText(it.title) == foldedName }
        val album = named.preferredByArtist()
            ?: if (exact) {
                null
            } else {
                val minTracks = userPreferencesRepository.minTracksPerAlbumFlow.first()
                musicRepository.searchAlbums(name.trim(), minTracks, storageFilter).first().preferredByArtist()
            }
        return album?.let { queueOf(albumSongs(it.id), startIndex = 0) }
    }

    private suspend fun playlistQueue(name: String, exact: Boolean): AutoQueue? {
        val found = pickByName(musicRepository.searchPlaylists(name.trim()), name, exact) { it.name }
            ?: return null
        val contents = playlistContents.songsOf(found.id) ?: return null
        return queueOf(contents.songs, startIndex = 0, playlistId = contents.playlist.id)
    }

    /** Songs of the genre called [name], else of the largest one whose name contains it, in random order. */
    private suspend fun genreQueue(name: String): AutoQueue? {
        // "Hip hop" is "Hip-Hop" in most tags.
        fun lettersOf(text: String) = foldText(text).filter(Char::isLetterOrDigit)

        val letters = lettersOf(name)
        if (letters.isEmpty()) return null
        val genre = musicRepository.getGenres().first()
            .filter { letters in lettersOf(it.name) }
            .maxWithOrNull(compareBy<Genre>({ lettersOf(it.name) == letters }, { it.songCount }))
            ?: return null
        val songs = musicRepository.getMusicByGenre(genre.name).first().shownBy(storageFilter())
        return queueOf(songs.shuffled().take(MAX_QUEUE_SIZE), startIndex = 0)
    }

    /** Matching songs, the exact title and requested artist first. */
    private suspend fun songQueue(title: String, artist: String?, exact: Boolean = false): AutoQueue? {
        val trimmedTitle = title.trim()
        if (trimmedTitle.isEmpty()) return null
        val foldedTitle = foldText(trimmedTitle)
        val foldedArtist = artist?.let(::foldText)
        val results = musicRepository.searchSongs(trimmedTitle, storageFilter = storageFilter()).first()
        if (exact && results.none { foldText(it.title) == foldedTitle }) return null
        val ranked = results.sortedByDescending { song ->
            var score = 0
            if (foldText(song.title) == foldedTitle) score += 2
            if (!foldedArtist.isNullOrBlank() && foldedArtist in foldText(song.displayArtist)) score += 1
            score
        }
        return queueOf(ranked, startIndex = 0)
    }

    private fun <T> pickByName(candidates: List<T>, name: String, exact: Boolean, nameOf: (T) -> String): T? {
        val folded = foldText(name.trim())
        if (folded.isEmpty()) return null
        return candidates.firstOrNull { foldText(nameOf(it)) == folded }
            ?: if (exact) null else candidates.firstOrNull()
    }

    // --- MediaItems ---

    private fun label(category: AutoCategory): String = context.getString(labelRes(category))

    @StringRes
    private fun labelRes(category: AutoCategory): Int = when (category) {
        AutoCategory.RECENT -> R.string.presentation_batch_g_recently_played_title
        AutoCategory.FAVORITES -> R.string.queue_name_liked_songs
        AutoCategory.PLAYLISTS -> R.string.library_tab_playlists
        AutoCategory.ALBUMS -> R.string.library_tab_albums
        AutoCategory.ARTISTS -> R.string.library_tab_artists
        AutoCategory.SONGS -> R.string.library_tab_songs
        AutoCategory.RADIO -> R.string.radio_title
    }

    private fun categoryItem(category: AutoCategory): MediaItem {
        val mediaType = when (category) {
            AutoCategory.PLAYLISTS -> MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS
            AutoCategory.ALBUMS -> MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS
            AutoCategory.ARTISTS -> MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS
            AutoCategory.RECENT, AutoCategory.FAVORITES, AutoCategory.SONGS ->
                MediaMetadata.MEDIA_TYPE_FOLDER_MIXED
            AutoCategory.RADIO -> MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS
        }
        val node = AutoNode.Category(category)
        return folderItem(
            node = node,
            title = label(category),
            mediaType = mediaType,
            browsableChildStyle = childStyleOf(node),
        )
    }

    private fun childStyleOf(folder: AutoNode): Int =
        if (folder == AutoNode.Category(AutoCategory.ALBUMS)) {
            MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_GRID_ITEM
        } else {
            MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        }

    /** Leads from the first children of [folder] to the ones after them: [node] is one part or lists them all. */
    private fun restItem(node: AutoNode, folder: AutoNode): MediaItem = folderItem(
        node = node,
        title = context.getString(R.string.radio_show_more),
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        browsableChildStyle = if (node is AutoNode.Part) {
            childStyleOf(folder)
        } else {
            MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
        },
    )

    /** Named after its [first] child, like the guide words of a dictionary. */
    private fun partItem(node: AutoNode.Part, first: MediaItem): MediaItem = folderItem(
        node = node,
        title = "${first.mediaMetadata.title} …",
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
        browsableChildStyle = childStyleOf(node.folder),
    )

    private fun moreItem(node: AutoNode.More): MediaItem = folderItem(
        node = node,
        title = context.getString(R.string.tab_library),
        mediaType = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED,
    )

    private fun albumItem(album: Album, groupTitle: String? = null): MediaItem = folderItem(
        node = AutoNode.Album(album.id),
        title = context.resources.albumLabel(album.title),
        subtitle = context.resources.artistLabel(album.albumArtist?.takeIf { it.isNotBlank() } ?: album.artist),
        artworkUri = MediaItemBuilder.externalControllerArtworkUri(context, album.albumArtUriString),
        mediaType = MediaMetadata.MEDIA_TYPE_ALBUM,
        groupTitle = groupTitle,
    )

    private fun artistItem(artist: Artist, groupTitle: String? = null): MediaItem = folderItem(
        node = AutoNode.Artist(artist.id),
        title = context.resources.artistLabel(artist.name),
        artworkUri = pictureUri(PictureKind.ARTIST, artist.id.toString(), artist.effectiveImageUrl),
        mediaType = MediaMetadata.MEDIA_TYPE_ARTIST,
        groupTitle = groupTitle,
    )

    private fun playlistItem(
        id: String,
        name: String,
        coverImageUri: String?,
        groupTitle: String? = null
    ): MediaItem = folderItem(
        node = AutoNode.Playlist(id),
        title = name,
        artworkUri = pictureUri(PictureKind.PLAYLIST, id, coverImageUri),
        mediaType = MediaMetadata.MEDIA_TYPE_PLAYLIST,
        groupTitle = groupTitle,
    )

    /**
     * Car screens load `content` addresses only, so a picture the app has as a web address or a
     * file goes through its provider.
     */
    private fun pictureUri(kind: PictureKind, id: String, source: String?): Uri? =
        source?.takeIf { it.isNotBlank() }
            ?.let { SharedArtworkContentProvider.buildPictureUri(context, kind, id, it) }

    private fun songArtworkUri(song: Song): Uri? =
        RadioStationMedia.stationUuid(song.id)
            ?.let { uuid -> pictureUri(PictureKind.STATION, uuid, song.albumArtUriString) }
            ?: MediaItemBuilder.externalControllerArtworkUri(context, song.albumArtUriString)

    private fun folderItem(
        node: AutoNode,
        title: String,
        mediaType: Int,
        subtitle: String? = null,
        artworkUri: Uri? = null,
        browsableChildStyle: Int = MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM,
        groupTitle: String? = null,
    ): MediaItem {
        val extras = Bundle().apply {
            putInt(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_BROWSABLE, browsableChildStyle)
            putInt(
                MediaConstants.EXTRAS_KEY_CONTENT_STYLE_PLAYABLE,
                MediaConstants.EXTRAS_VALUE_CONTENT_STYLE_LIST_ITEM
            )
            groupTitle?.let { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, it) }
        }
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(subtitle)
            .setArtworkUri(artworkUri)
            .setIsBrowsable(true)
            .setIsPlayable(false)
            .setMediaType(mediaType)
            .setExtras(extras)
            .build()
        return MediaItem.Builder()
            .setMediaId(AutoMediaIds.idOf(node))
            .setMediaMetadata(metadata)
            .build()
    }

    private fun songItem(song: Song, parent: AutoNode?, copy: Int = 0, groupTitle: String? = null): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(context.resources.titleLabel(song.title))
            .setArtist(context.resources.artistLabel(song.displayArtist))
            .setAlbumTitle(context.resources.albumLabel(song.album))
            .setDurationMs(song.duration.takeIf { it > 0L })
            .setArtworkUri(songArtworkUri(song))
            .setIsBrowsable(false)
            .setIsPlayable(true)
            .setMediaType(
                if (RadioStationMedia.isStation(song.id)) {
                    MediaMetadata.MEDIA_TYPE_RADIO_STATION
                } else {
                    MediaMetadata.MEDIA_TYPE_MUSIC
                }
            )
        if (groupTitle != null) {
            metadata.setExtras(
                Bundle().apply { putString(MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, groupTitle) }
            )
        }
        return MediaItem.Builder()
            .setMediaId(AutoMediaIds.idOf(AutoNode.Track(song.id, parent, copy)))
            .setMediaMetadata(metadata.build())
            .build()
    }

    internal companion object {
        const val MAX_QUEUE_SIZE = 500
        const val QUEUE_LEAD_IN = 100
        private const val MAX_RECENT_SONGS = 50
        private const val MAX_SEARCH_SONGS = 50
        private const val MAX_SEARCH_GROUP = 20
        private const val CHANGE_SETTLE_MS = 1_500L
    }
}
