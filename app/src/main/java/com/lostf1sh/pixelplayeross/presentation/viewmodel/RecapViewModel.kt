package com.lostf1sh.pixelplayeross.presentation.viewmodel

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.RecapColorSource
import com.lostf1sh.pixelplayeross.data.preferences.RecapPreferencesRepository
import com.lostf1sh.pixelplayeross.data.preferences.RecapSettings
import com.lostf1sh.pixelplayeross.data.repository.ArtistImageRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.stats.ListeningRecap
import com.lostf1sh.pixelplayeross.data.stats.PlaybackStatsRepository
import com.lostf1sh.pixelplayeross.data.stats.RecapMix
import com.lostf1sh.pixelplayeross.data.stats.RecapMixRepository
import com.lostf1sh.pixelplayeross.data.stats.RecapPeriod
import com.lostf1sh.pixelplayeross.di.DispatcherProvider
import com.lostf1sh.pixelplayeross.presentation.recap.RecapSchedule
import com.lostf1sh.pixelplayeross.presentation.recap.RecapSlide
import com.lostf1sh.pixelplayeross.presentation.recap.RecapUiModel
import com.lostf1sh.pixelplayeross.presentation.recap.RecapUiState
import com.lostf1sh.pixelplayeross.presentation.recap.buildRecapSlides
import com.lostf1sh.pixelplayeross.presentation.stats.resolveStatsArtistImages
import dagger.hilt.android.lifecycle.HiltViewModel
import java.time.LocalDate
import java.util.Locale
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

/** Outcome of saving the recap mix as a playlist. */
sealed interface RecapMixSaveResult {
    data class Saved(val name: String) : RecapMixSaveResult
    data object Failed : RecapMixSaveResult
}

/**
 * Builds the recap story for the period in the `period` navigation argument. The story is a
 * snapshot: plays recorded, or recap settings changed, while it is open do not reshuffle the
 * slides under the reader.
 */
@HiltViewModel
class RecapViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val playbackStatsRepository: PlaybackStatsRepository,
    private val musicRepository: MusicRepository,
    private val artistImageRepository: ArtistImageRepository,
    private val recapPreferencesRepository: RecapPreferencesRepository,
    private val recapMixRepository: RecapMixRepository,
    private val themeStateHolder: ThemeStateHolder,
    private val dispatchers: DispatcherProvider
) : ViewModel() {

    val period: RecapPeriod = RecapPeriod.parse(savedStateHandle.get<String>(PERIOD_ARG))
        ?: RecapPeriod.Year(LocalDate.now().year)

    private val _uiState = MutableStateFlow<RecapUiState>(RecapUiState.Loading)
    val uiState: StateFlow<RecapUiState> = _uiState.asStateFlow()

    /** The period's recap mix ([RecapMix]), favourite first. */
    @Volatile
    var mix: List<Song> = emptyList()
        private set

    init {
        viewModelScope.launch {
            try {
                load()
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (throwable: Exception) {
                Timber.e(throwable, "Failed to build the %s recap", period.id)
                _uiState.value = RecapUiState.NotEnoughData(period)
            }
        }
    }

    private val _mixSaveResults = MutableSharedFlow<RecapMixSaveResult>(extraBufferCapacity = 1)

    /** One result per [saveMix] call, for the screen to announce. */
    val mixSaveResults: SharedFlow<RecapMixSaveResult> = _mixSaveResults.asSharedFlow()

    private var isSavingMix = false

    /** Saves the mix as a playlist called [name] (numbered when taken); repeat taps while saving are ignored. */
    fun saveMix(name: String) {
        val songs = mix
        if (songs.isEmpty() || isSavingMix) return
        isSavingMix = true
        viewModelScope.launch {
            try {
                _mixSaveResults.emit(saveRecapMix(recapMixRepository, period, name, songs))
            } finally {
                isSavingMix = false
            }
        }
    }

    /**
     * Shows the story as soon as the listening data is in, with each artist's most played cover
     * standing in for their picture, then swaps the pictures in: those can wait on the network.
     */
    private suspend fun load() {
        val playedSongIds = playbackStatsRepository.loadRecapSongIds(period)
        if (playedSongIds.isEmpty()) {
            _uiState.value = RecapUiState.NotEnoughData(period)
            return
        }
        val songs = withContext(dispatchers.io) { musicRepository.getSongsByIdsOnce(playedSongIds) }
        val recap = playbackStatsRepository.loadRecap(period, songs)
        if (recap == null || recap.summary.totalDurationMs < RecapSchedule.MIN_RECAP_LISTENING_MS) {
            _uiState.value = RecapUiState.NotEnoughData(period)
            return
        }
        val settings = recapPreferencesRepository.settingsFlow.first()

        val songsById = songs.associateBy { it.id }
        mix = withContext(dispatchers.default) { recapMixRepository.mixFrom(recap.summary.songs, songsById) }

        // The recap ends today while the period is still running; a finished one never reads
        // "so far", even though its last day lies inside it.
        val lastDay = period.firstDay.plusDays(recap.daysInRange - 1L)
        val isSoFar = !recap.isComplete && RecapSchedule.isSoFar(period, lastDay)
        val covers = recap.summary.topArtists
            .mapNotNull { artist -> recap.mostPlayedCoverOf(artist.artist, songsById)?.let { artist.artist to it } }
            .toMap()
        val artworkScheme = if (settings.colorSource == RecapColorSource.TOP_SONG_ARTWORK) loadArtworkScheme(recap) else null
        val model = buildModel(recap, isSoFar, covers, settings, artworkScheme)
        _uiState.value = RecapUiState.Ready(model)

        val shownArtists = model.slides
            .filterIsInstance<RecapSlide.TopArtists>()
            .singleOrNull()
            ?.artists
            ?.map { it.name }
            .orEmpty()
        if (shownArtists.isEmpty()) return
        val pictures = try {
            withContext(dispatchers.io) {
                resolveStatsArtistImages(shownArtists, musicRepository, artistImageRepository)
            }
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Exception) {
            // The story is already up with cover stand-ins; keep it rather than failing it.
            Timber.w(throwable, "Failed to load artist pictures for the %s recap", period.id)
            return
        }
        if (pictures.isNotEmpty()) {
            _uiState.value = RecapUiState.Ready(buildModel(recap, isSoFar, covers + pictures, settings, artworkScheme))
        }
    }

    /** Colours from the top song's cover; null (the app theme) when there is none or it fails. */
    private suspend fun loadArtworkScheme(recap: ListeningRecap): ColorSchemePair? {
        val uri = recap.summary.topSongs.firstNotNullOfOrNull { it.albumArtUri?.takeIf(String::isNotBlank) } ?: return null
        return try {
            themeStateHolder.getOrGenerateColorScheme(uri)
        } catch (cancellation: CancellationException) {
            throw cancellation
        } catch (throwable: Exception) {
            Timber.w(throwable, "No artwork colours for the %s recap", period.id)
            null
        }
    }

    private suspend fun buildModel(
        recap: ListeningRecap,
        isSoFar: Boolean,
        artistImages: Map<String, String>,
        settings: RecapSettings,
        artworkScheme: ColorSchemePair?
    ): RecapUiModel {
        val slides = withContext(dispatchers.default) {
            buildRecapSlides(
                recap = recap,
                isSoFar = isSoFar,
                artistImages = artistImages,
                hasMix = mix.isNotEmpty(),
                hiddenChapters = settings.hiddenChapters
            )
        }
        return RecapUiModel(
            period = period,
            isSoFar = isSoFar,
            slides = slides.toImmutableList(),
            autoAdvance = settings.autoAdvance,
            artworkScheme = artworkScheme
        )
    }

    companion object {
        /** Navigation argument holding the recap's [RecapPeriod.id]. */
        const val PERIOD_ARG = "period"
    }
}

/** Saves [songs] as the recap mix of [period]; failures are logged and reported, never thrown. */
internal suspend fun saveRecapMix(
    repository: RecapMixRepository,
    period: RecapPeriod,
    name: String,
    songs: List<Song>
): RecapMixSaveResult = try {
    RecapMixSaveResult.Saved(repository.saveAsPlaylist(name, songs))
} catch (cancellation: CancellationException) {
    throw cancellation
} catch (throwable: Exception) {
    Timber.e(throwable, "Failed to save the %s recap mix", period.id)
    RecapMixSaveResult.Failed
}

/**
 * Cover of the most played track by [artistName], for artists without a picture of their own.
 * Matches the way stats split multi-artist songs into their separate artists.
 */
private fun ListeningRecap.mostPlayedCoverOf(artistName: String, songsById: Map<String, Song>): String? {
    val key = artistName.trim().lowercase(Locale.ROOT)
    return summary.songs.firstNotNullOfOrNull { played ->
        val cover = played.albumArtUri?.takeIf { it.isNotBlank() } ?: return@firstNotNullOfOrNull null
        val song = songsById[played.songId] ?: return@firstNotNullOfOrNull null
        val songArtists = song.artists.map { it.name }.ifEmpty { listOf(song.displayArtist) }
        cover.takeIf { songArtists.any { it.trim().lowercase(Locale.ROOT) == key } }
    }
}
