package com.pixel.player.presentation.equalizer.advanced

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.equalizer.AdvancedEffectsController
import com.pixel.player.data.equalizer.AutoEqEntry
import com.pixel.player.data.equalizer.AutoEqRepository
import com.pixel.player.data.equalizer.HeadphoneCorrection
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import javax.inject.Inject
import kotlin.coroutines.cancellation.CancellationException

@Immutable
sealed interface HeadphoneSearchState {
    data object Loading : HeadphoneSearchState
    data object Failed : HeadphoneSearchState
    data class Ready(val results: ImmutableList<AutoEqEntry>) : HeadphoneSearchState
}

@HiltViewModel
class HeadphoneCorrectionViewModel @Inject constructor(
    private val controller: AdvancedEffectsController,
    private val repository: AutoEqRepository,
) : ViewModel() {

    private sealed interface Catalog {
        data object Loading : Catalog
        data object Failed : Catalog
        data class Loaded(val entries: List<AutoEqEntry>) : Catalog {
            val searchKeys: List<String> = entries.map { searchKey(it.name) }
        }
    }

    private val catalog = MutableStateFlow<Catalog>(Catalog.Loading)

    private val _query = MutableStateFlow("")
    val query: StateFlow<String> = _query.asStateFlow()

    val correction: StateFlow<HeadphoneCorrection> = controller.settings
        .map { it.headphoneCorrection }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), controller.settings.value.headphoneCorrection)

    fun beginEditing() = controller.beginEditing()

    fun endEditing() = controller.endEditing()

    @OptIn(FlowPreview::class)
    val searchState: StateFlow<HeadphoneSearchState> =
        combine(catalog, _query.debounce { if (it.isEmpty()) 0L else SEARCH_DEBOUNCE_MS }) { catalog, query ->
            when (catalog) {
                Catalog.Loading -> HeadphoneSearchState.Loading
                Catalog.Failed -> HeadphoneSearchState.Failed
                is Catalog.Loaded -> HeadphoneSearchState.Ready(
                    search(catalog.entries, catalog.searchKeys, query).toImmutableList()
                )
            }
        }
            .flowOn(Dispatchers.Default)
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HeadphoneSearchState.Loading)

    init {
        viewModelScope.launch { controller.restore() }
        viewModelScope.launch {
            catalog.value = try {
                withContext(Dispatchers.Default) { Catalog.Loaded(repository.loadEntries()) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Failed to load the AutoEq headphone list")
                Catalog.Failed
            }
        }
    }

    fun setQuery(query: String) {
        _query.value = query
    }

    /** Applies [entry]'s correction and switches headphone correction on. */
    fun select(entry: AutoEqEntry) {
        controller.setHeadphoneCorrection(HeadphoneCorrection(enabled = true, profile = entry.toProfile()))
    }

    fun setEnabled(enabled: Boolean) {
        val current = controller.settings.value.headphoneCorrection
        if (current.profile == null) return
        controller.setHeadphoneCorrection(current.copy(enabled = enabled))
    }

    companion object {
        private const val SEARCH_DEBOUNCE_MS = 150L

        /** Lower-case letters and digits only, so "hd650" finds "Sennheiser HD 650". */
        internal fun searchKey(text: String): String =
            buildString(text.length) { text.forEach { if (it.isLetterOrDigit()) append(it.lowercaseChar()) } }

        /**
         * Entries whose name contains every word of [query], in catalog order. [keys] holds
         * [searchKey] of each entry's name.
         */
        internal fun search(entries: List<AutoEqEntry>, keys: List<String>, query: String): List<AutoEqEntry> {
            val words = query.split(' ').map(::searchKey).filter { it.isNotEmpty() }
            if (words.isEmpty()) return entries
            return entries.filterIndexed { i, _ -> words.all { keys[i].contains(it) } }
        }
    }
}
