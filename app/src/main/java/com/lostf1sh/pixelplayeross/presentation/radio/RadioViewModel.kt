package com.lostf1sh.pixelplayeross.presentation.radio

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.lostf1sh.pixelplayeross.data.radio.RadioCountry
import com.lostf1sh.pixelplayeross.data.radio.RadioRepository
import com.lostf1sh.pixelplayeross.data.radio.RadioStation
import com.lostf1sh.pixelplayeross.data.radio.RadioTag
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
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.launch
import timber.log.Timber
import java.util.Locale
import javax.inject.Inject

/** A list loaded from the Radio Browser directory. */
@Immutable
sealed interface RadioLoad<out T> {
    data object Idle : RadioLoad<Nothing>
    data object Loading : RadioLoad<Nothing>
    data class Ready<T>(val value: T) : RadioLoad<T>
    data object Failed : RadioLoad<Nothing>
}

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

    /** ISO country code of the "popular in" section; the device's region until the user picks one. */
    val countryCode: StateFlow<String> = savedStateHandle.getStateFlow(KEY_COUNTRY, defaultCountryCode())

    val selectedTag: StateFlow<String?> = savedStateHandle.getStateFlow<String?>(KEY_TAG, null)

    val query: StateFlow<String> = savedStateHandle.getStateFlow(KEY_QUERY, "")

    val topStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        load(refreshToken) { repository.topStations() }

    val trendingStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        load(refreshToken) { repository.trendingStations() }

    val countryStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        load(combine(refreshToken, countryCode) { _, code -> code }) { code -> repository.stationsInCountry(code) }

    val tags: StateFlow<RadioLoad<ImmutableList<RadioTag>>> =
        load(refreshToken) { repository.popularTags() }

    val tagStations: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        combine(refreshToken, selectedTag) { _, tag -> tag }
            .transformLatest { tag ->
                if (tag == null) emit(RadioLoad.Idle) else emitLoad { repository.stationsWithTag(tag) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RadioLoad.Idle)

    val searchResults: StateFlow<RadioLoad<ImmutableList<RadioStation>>> =
        combine(refreshToken, query.debounce(SEARCH_DEBOUNCE_MS)) { _, text -> text.trim() }
            .distinctUntilChanged()
            .transformLatest { text ->
                if (text.length < MIN_QUERY_LENGTH) emit(RadioLoad.Idle) else emitLoad { repository.search(text) }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RadioLoad.Idle)

    private val _countries = MutableStateFlow<RadioLoad<ImmutableList<RadioCountry>>>(RadioLoad.Idle)
    val countries: StateFlow<RadioLoad<ImmutableList<RadioCountry>>> = _countries

    fun onQueryChange(text: String) {
        savedStateHandle[KEY_QUERY] = text
    }

    fun selectTag(tag: String?) {
        savedStateHandle[KEY_TAG] = tag?.takeIf { it != selectedTag.value }
    }

    fun selectCountry(code: String) {
        savedStateHandle[KEY_COUNTRY] = code
    }

    /** Loads the countries for the picker once; a failed load is tried again. */
    fun loadCountries() {
        if (_countries.value is RadioLoad.Ready || _countries.value is RadioLoad.Loading) return
        _countries.value = RadioLoad.Loading
        viewModelScope.launch {
            _countries.value = try {
                RadioLoad.Ready(repository.countries().toImmutableList())
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.tag(TAG).w(e, "Could not load radio countries")
                RadioLoad.Failed
            }
        }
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

    private fun <K, T> load(
        keys: Flow<K>,
        block: suspend (K) -> List<T>,
    ): StateFlow<RadioLoad<ImmutableList<T>>> =
        keys.transformLatest { key -> emitLoad { block(key) } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MS), RadioLoad.Loading)

    private suspend fun <T> FlowCollector<RadioLoad<ImmutableList<T>>>.emitLoad(block: suspend () -> List<T>) {
        emit(RadioLoad.Loading)
        val result = try {
            RadioLoad.Ready(block().toImmutableList())
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).w(e, "Radio directory request failed")
            RadioLoad.Failed
        }
        emit(result)
    }

    private companion object {
        const val TAG = "RadioViewModel"
        const val KEY_COUNTRY = "radio_country"
        const val KEY_TAG = "radio_tag"
        const val KEY_QUERY = "radio_query"
        const val STOP_TIMEOUT_MS = 5_000L
        const val SEARCH_DEBOUNCE_MS = 350L
        const val MIN_QUERY_LENGTH = 2

        fun defaultCountryCode(): String =
            Locale.getDefault().country.uppercase(Locale.ROOT).takeIf { it.length == 2 } ?: "US"
    }
}
