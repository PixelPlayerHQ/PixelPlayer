package com.pixel.player.presentation.radio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.radio.RadioCountry
import com.pixel.player.data.radio.RadioRepository
import com.pixel.player.data.radio.RadioStation
import com.pixel.player.data.radio.RadioTag
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toImmutableSet
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import timber.log.Timber
import javax.inject.Inject

/** A list loaded from the Radio Browser directory. */
@Immutable
sealed interface RadioLoad<out T> {
    data object Idle : RadioLoad<Nothing>
    data object Loading : RadioLoad<Nothing>
    data class Ready<T>(val value: T) : RadioLoad<T>
    data object Failed : RadioLoad<Nothing>
}

/**
 * A [load] with the key it was made for. [found] is the last list with something in it; a
 * failure or an empty answer ends it, a new load does not.
 */
private data class KeyedLoad<K : Any, T>(
    val key: K?,
    val load: RadioLoad<ImmutableList<T>>,
    val found: RadioLoad.Ready<ImmutableList<T>>? =
        (load as? RadioLoad.Ready)?.takeIf { it.value.isNotEmpty() },
)

@HiltViewModel
@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class RadioViewModel @Inject constructor(
    private val repository: RadioRepository,
    private val savedStateHandle: SavedStateHandle,
) : ViewModel() {

    private val refreshToken = MutableStateFlow(0)

    val favorites: StateFlow<ImmutableList<RadioStation>> = repository.favorites
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), persistentListOf())

    val favoriteIds: StateFlow<ImmutableSet<String>> = favorites
        .map { list -> list.mapTo(HashSet(list.size)) { it.uuid }.toImmutableSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), persistentSetOf())

    val recents: StateFlow<ImmutableList<RadioStation>> = repository.recents
        .map { it.toImmutableList() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), persistentListOf())

    /** ISO country code of the "popular in" section; null until the saved one is read. */
    val countryCode: StateFlow<String?> = repository.countryCode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), null)

    val selectedTag: StateFlow<String?> = savedStateHandle.getStateFlow<String?>(KEY_TAG, null)

    val query: StateFlow<String> = savedStateHandle.getStateFlow(KEY_QUERY, "")

    val topStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        section(flowOf(Unit)) { repository.topStations() }

    val trendingStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        section(flowOf(Unit)) { repository.trendingStations() }

    val countryStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        section(countryCode.filterNotNull()) { code -> repository.stationsInCountry(code) }

    val tags: StateFlow<RadioLoad<ImmutableList<RadioTag>>> =
        section(flowOf(Unit)) { repository.popularTags() }

    val tagStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        section(selectedTag) { tag -> repository.stationsWithTag(tag) }

    private val latestSearch: StateFlow<KeyedLoad<String, RadioStation>> =
        loads(
            query.debounce(SEARCH_DEBOUNCE_MS)
                .map { text -> text.trim().takeIf { it.length >= MIN_QUERY_LENGTH } }
                .distinctUntilChanged()
        ) { text -> repository.search(text) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(), KeyedLoad(null, RadioLoad.Idle))

    /**
     * What to show for the text in the search field right now; idle while it is too short. Until
     * its own search has an answer, the stations found last stay, but not a failure or an empty
     * result, which would read as the answer for the new text.
     */
    val searchResults: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        combine(query, latestSearch) { rawText, latest ->
            val text = rawText.trim()
            when {
                text.length < MIN_QUERY_LENGTH -> RadioLoad.Idle
                latest.key == text && latest.load != RadioLoad.Loading -> latest.load
                else -> latest.found ?: RadioLoad.Loading
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RadioLoad.Idle)

    private val _countries = MutableStateFlow<RadioLoad<ImmutableList<RadioCountry>>>(RadioLoad.Idle)
    val countries: StateFlow<RadioLoad<ImmutableList<RadioCountry>>> = _countries

    fun onQueryChange(text: String) {
        savedStateHandle[KEY_QUERY] = text
    }

    fun selectTag(tag: String?) {
        savedStateHandle[KEY_TAG] = tag?.takeIf { it != selectedTag.value }
    }

    fun selectCountry(code: String) {
        viewModelScope.launch { repository.setCountryCode(code) }
    }

    /** Loads the countries for the picker once; a failed load is tried again. */
    fun loadCountries() {
        if (_countries.value is RadioLoad.Ready || _countries.value is RadioLoad.Loading) return
        _countries.value = RadioLoad.Loading
        viewModelScope.launch { _countries.value = request { repository.countries() } }
    }

    fun retry() {
        refreshToken.value++
    }

    fun toggleFavorite(station: RadioStation) {
        viewModelScope.launch { repository.toggleFavorite(station) }
    }

    fun removeRecent(station: RadioStation) {
        viewModelScope.launch { repository.removeRecent(station.uuid) }
    }

    /** Records the start for recents and Radio Browser's click count. */
    fun onStationStarted(station: RadioStation) {
        repository.onStationStarted(station)
    }

    private fun <K : Any, T> section(
        keys: Flow<K?>,
        block: suspend (K) -> List<T>,
    ): StateFlow<RadioLoad<ImmutableList<T>>> =
        loads(keys, block)
            .map { it.load }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RadioLoad.Loading)

    /**
     * Loads a list for every key; a null key has nothing to load.
     *
     * The flow starts over when the user comes back to the screen, and every [retry] runs through
     * all sections. A list that is already there stays both times: loading it again would lose the
     * scroll position, and the list itself when offline. One that failed gets another try.
     */
    private fun <K : Any, T> loads(keys: Flow<K?>, block: suspend (K) -> List<T>): Flow<KeyedLoad<K, T>> {
        var latest: KeyedLoad<K, T>? = null
        return combine(refreshToken, keys) { _, key -> key }
            .transformLatest<K?, KeyedLoad<K, T>> { key ->
                val previous = latest
                when {
                    key == null -> emit(KeyedLoad(null, RadioLoad.Idle))
                    previous != null && previous.key == key && previous.load is RadioLoad.Ready -> emit(previous)
                    else -> {
                        emit(KeyedLoad(key, RadioLoad.Loading, found = previous?.found))
                        emit(KeyedLoad(key, request { block(key) }))
                    }
                }
            }
            .onEach { latest = it }
    }

    private suspend fun <T> request(block: suspend () -> List<T>): RadioLoad<ImmutableList<T>> = try {
        RadioLoad.Ready(block().toImmutableList())
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Timber.tag(TAG).w(e, "Radio directory request failed")
        RadioLoad.Failed
    }

    private companion object {
        const val TAG = "RadioViewModel"
        const val KEY_TAG = "radio_tag"
        const val KEY_QUERY = "radio_query"
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEARCH_DEBOUNCE_MS = 350L
        const val MIN_QUERY_LENGTH = 2
    }
}
