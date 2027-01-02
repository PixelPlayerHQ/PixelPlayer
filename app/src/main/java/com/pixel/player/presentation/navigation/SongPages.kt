package com.pixel.player.presentation.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.navigation.NavController
import com.pixel.player.data.database.ArtistIds
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.ArtistRef
import com.pixel.player.data.model.Song
import com.pixel.player.data.model.isInLibrary
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.presentation.viewmodel.PlaybackQueueSource
import com.pixel.player.presentation.viewmodel.PlaylistViewModel
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** A page to open. The back stack keeps one page of each [pattern]. */
@Immutable
data class MusicPage(val route: String, val pattern: String) {
    companion object {
        fun libraryAlbum(albumId: Long) = MusicPage(Screen.AlbumDetail.createRoute(albumId), Screen.AlbumDetail.route)

        fun libraryArtist(artistId: Long) =
            MusicPage(Screen.ArtistDetail.createRoute(artistId), Screen.ArtistDetail.route)

        fun youTubeCollection(browseId: String) =
            MusicPage(Screen.YouTubeCollection.createRoute(browseId), Screen.YouTubeCollection.route)

        fun youTubeArtist(browseId: String) =
            MusicPage(Screen.YouTubeArtist.createRoute(browseId), Screen.YouTubeArtist.route)

        fun playlist(playlistId: String) =
            MusicPage(Screen.PlaylistDetail.createRoute(playlistId), Screen.PlaylistDetail.route)

        fun genre(genreName: String) =
            MusicPage(Screen.GenreDetail.createRoute(genreName), Screen.GenreDetail.route)
    }
}

/** Opens [page] in place of an earlier one of its kind. */
fun NavController.open(page: MusicPage): Boolean = navigateSafelyReplacing(page.route, page.pattern)

/**
 * Where a song leads: to the album and artists of the library, or to their pages on YouTube Music
 * for a song from there that isn't saved. Null where there is no page, which is then not offered.
 */
class SongPages @Inject constructor(
    private val musicRepository: MusicRepository,
    private val youTubeLibrary: dagger.Lazy<YouTubeLibrary>,
    private val youTubePreferences: YouTubeMusicPreferences,
) {
    suspend fun albumOf(song: Song): MusicPage? {
        val isFromYouTube = YouTubeIds.isSongUri(song.contentUriString)
        // A queue can hold a song from before a sync that gave its album another id.
        val stored = if (isFromYouTube || (song.id.toLongOrNull() ?: 0L) > 0L) songOf(song.id) else null
        if (isFromYouTube && stored?.isInLibrary != true) {
            return youTubePage(song) { track -> track.album?.let { MusicPage.youTubeCollection(it.browseId) } }
        }
        val albumId = (stored ?: song).albumId
        return if (albumId == UNKNOWN_ID) null else MusicPage.libraryAlbum(albumId)
    }

    /** The page of the artist [artistId] of [song]. */
    suspend fun artistOf(song: Song, artistId: Long = song.artistId): MusicPage? {
        if (!YouTubeIds.isSongUri(song.contentUriString)) {
            val storedId = if (artistId == UNKNOWN_ID) musicRepository.getArtistIdByName(song.artist) else artistId
            return storedId?.takeIf(::isKnownId)?.let(MusicPage::libraryArtist)
        }
        val id = if (isKnownId(artistId)) artistId else ArtistIds.forName(song.artist)
        if (libraryArtist(id) != null) return MusicPage.libraryArtist(id)
        return youTubePage(song) { track ->
            track.artists.firstOrNull { it.browseId != null && ArtistIds.forName(it.name) == id }
                ?.browseId?.let(MusicPage::youTubeArtist)
        }
    }

    /** The artists of a [song] from YouTube Music that have a page. */
    suspend fun artistsOf(song: Song): List<Artist> =
        song.artists.ifEmpty { listOf(ArtistRef(song.artistId, song.artist, isPrimary = true)) }.mapNotNull { ref ->
            libraryArtist(ref.id)
                ?: if (artistOf(song, ref.id) != null) Artist(id = ref.id, name = ref.name, songCount = 0) else null
        }

    /** The page a queue was started from. [currentSong] tells where an album or artist without one in the library is. */
    suspend fun pageOf(source: PlaybackQueueSource, currentSong: Song?): MusicPage? {
        val youTubeSong = currentSong?.takeIf { YouTubeIds.isSongUri(it.contentUriString) }
        return when (source) {
            is PlaybackQueueSource.Album -> {
                val song = source.songIdHint?.let { songOf(it) } ?: youTubeSong?.takeIf { it.albumId == source.albumId }
                if (song != null) albumOf(song) else MusicPage.libraryAlbum(source.albumId)
            }
            is PlaybackQueueSource.Artist -> {
                val song = youTubeSong?.takeIf { song ->
                    song.artistId == source.artistId || song.artists.any { it.id == source.artistId }
                }
                if (song != null) artistOf(song, source.artistId) else MusicPage.libraryArtist(source.artistId)
            }
            is PlaybackQueueSource.YouTubeCollection ->
                if (isYouTubeOn()) MusicPage.youTubeCollection(source.browseId) else null
            is PlaybackQueueSource.YouTubeArtist ->
                if (isYouTubeOn()) MusicPage.youTubeArtist(source.browseId) else null
            is PlaybackQueueSource.Playlist -> MusicPage.playlist(source.playlistId)
            // Folders open as a playlist, as from the Library's folder view.
            is PlaybackQueueSource.Folder ->
                MusicPage.playlist(PlaylistViewModel.FOLDER_PLAYLIST_PREFIX + source.path)
            is PlaybackQueueSource.Genre -> MusicPage.genre(source.genreName)
        }
    }

    /** The ids of those [songs] whose album has no page. Only songs of YouTube Music can be among them. */
    suspend fun withoutAlbumPage(songs: List<Song>): Set<String> = songs
        .filter { YouTubeIds.isSongUri(it.contentUriString) && albumOf(it) == null }
        .mapTo(HashSet()) { it.id }

    private suspend fun youTubePage(song: Song, pageIn: (YouTubeTrack) -> MusicPage?): MusicPage? {
        if (!isYouTubeOn()) return null
        return youTubeLibrary.get().trackOf(song)?.let(pageIn)
    }

    private suspend fun isYouTubeOn(): Boolean = youTubePreferences.enabled.first()

    private suspend fun songOf(songId: String): Song? = musicRepository.getSongsByIdsOnce(listOf(songId)).firstOrNull()

    /** Null also for an artist whose row is only kept for its picture. */
    private suspend fun libraryArtist(artistId: Long): Artist? =
        musicRepository.getArtistById(artistId).first()?.takeIf { it.songCount > 0 }

    private fun isKnownId(id: Long): Boolean = id != 0L && id != UNKNOWN_ID

    private companion object {
        const val UNKNOWN_ID = -1L
    }
}

/** Opens the pages of [SongPages] from a screen. Nothing happens for a song without one. */
@Stable
class SongPageNavigator internal constructor(
    private val navController: NavController,
    private val pages: SongPages,
    private val scope: CoroutineScope,
) {
    fun openAlbum(song: Song) = open { pages.albumOf(song) }

    fun openArtist(song: Song, artistId: Long = song.artistId) = open { pages.artistOf(song, artistId) }

    private fun open(find: suspend () -> MusicPage?) {
        scope.launch { find()?.let { navController.open(it) } }
    }
}

@Composable
fun rememberSongPageNavigator(navController: NavController, pages: SongPages): SongPageNavigator {
    val scope = rememberCoroutineScope()
    return remember(navController, pages, scope) { SongPageNavigator(navController, pages, scope) }
}
