package com.pixel.player.presentation.youtube

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalResources
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.model.Artist
import com.pixel.player.data.model.Song
import com.pixel.player.data.youtube.YouTubeIds
import com.pixel.player.data.youtube.YouTubeLibrary
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.YouTubeRadio
import com.pixel.player.data.youtube.library.toYouTubeTrack
import com.pixel.player.data.youtube.model.YouTubeTrack
import com.pixel.player.presentation.navigation.SongPages
import com.pixel.player.presentation.viewmodel.KeepPlayingViewModel
import com.pixel.player.presentation.viewmodel.PlayerViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch

/** What the menus offer for a song of YouTube Music right now. */
@Immutable
data class YouTubeSongState(
    val isSaved: Boolean,
    /** False while the beta is off: then only what needs no connection to YouTube is offered. */
    val canStream: Boolean,
    val hasAlbumPage: Boolean,
    /** The artists that have a page. */
    val artists: ImmutableList<Artist>,
)

/** The song menus' actions for songs of YouTube Music. */
@HiltViewModel
class YouTubeSongOptionsViewModel @Inject constructor(
    private val library: dagger.Lazy<YouTubeLibrary>,
    private val radio: dagger.Lazy<YouTubeRadio>,
    private val preferences: YouTubeMusicPreferences,
    private val songPages: SongPages,
) : ViewModel() {
    /** Null for a song from anywhere else. */
    fun stateOf(song: Song): Flow<YouTubeSongState?> {
        if (!YouTubeIds.isSongUri(song.contentUriString)) return flowOf(null)
        return combine(savedIds(), preferences.enabled) { savedIds, isOn ->
            YouTubeSongState(
                isSaved = song.id in savedIds,
                canStream = isOn,
                hasAlbumPage = songPages.albumOf(song) != null,
                artists = songPages.artistsOf(song).toImmutableList()
            )
        }.distinctUntilChanged()
    }

    fun savedIds(): Flow<Set<String>> = library.get().observeSavedIds()

    fun save(songs: List<Song>) {
        viewModelScope.launch { library.get().save(songs) }
    }

    fun remove(songs: List<Song>) {
        viewModelScope.launch { library.get().remove(songs.map { it.id }) }
    }

    internal suspend fun radioFrom(song: Song): YouTubeLoad<List<Song>> {
        val track = library.get().trackOf(song) ?: song.toYouTubeTrack()
        return if (track == null) YouTubeLoad.Failed(YouTubeProblem.UNAVAILABLE) else radioFrom(track)
    }

    internal suspend fun radioFrom(track: YouTubeTrack): YouTubeLoad<List<Song>> =
        loadFromYouTube { preferences.whileEnabled { radio.get().start(track) } }
}

/**
 * Starts an endless queue from YouTube Music, as `rememberCollectionRadioStarter` does from the
 * library. One that is still loading when the user plays something else doesn't start any more.
 */
@Stable
class YouTubeRadioStarter internal constructor(
    private val options: YouTubeSongOptionsViewModel,
    private val play: (name: String, load: suspend () -> YouTubeLoad<List<Song>>) -> Unit,
) {
    /** [song] is one of YouTube Music. */
    fun start(song: Song) = play(song.title) { options.radioFrom(song) }

    /** A radio that is called [name] and starts with [track]. */
    fun start(track: YouTubeTrack, name: String) = play(name) { options.radioFrom(track) }
}

@Composable
fun rememberYouTubeRadioStarter(
    playerViewModel: PlayerViewModel,
    options: YouTubeSongOptionsViewModel = hiltViewModel(),
    keepPlayingViewModel: KeepPlayingViewModel = hiltViewModel(),
): YouTubeRadioStarter {
    val resources = LocalResources.current
    return remember(playerViewModel, options, keepPlayingViewModel, resources) {
        YouTubeRadioStarter(options) { name, load ->
            playerViewModel.playWhenLoaded(load) { radio ->
                when (radio) {
                    is YouTubeLoad.Ready -> radio.value.firstOrNull()?.let { first ->
                        keepPlayingViewModel.beginRadio(first)
                        playerViewModel.playSongs(
                            songsToPlay = radio.value,
                            startSong = first,
                            queueName = resources.getString(R.string.keep_playing_radio_queue_name, name),
                            startUnshuffled = true,
                            mixWithLibrary = false
                        )
                    }
                    is YouTubeLoad.Failed -> playerViewModel.sendToast(resources.getString(radio.problem.messageRes))
                    YouTubeLoad.Loading -> Unit
                }
            }
        }
    }
}
