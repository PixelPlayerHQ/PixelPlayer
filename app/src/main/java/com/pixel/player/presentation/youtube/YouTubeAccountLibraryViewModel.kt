package com.pixel.player.presentation.youtube

import androidx.compose.runtime.Immutable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeMusicPreferences
import com.pixel.player.data.youtube.YouTubeProblem
import com.pixel.player.data.youtube.model.YouTubeItem
import dagger.hilt.android.lifecycle.HiltViewModel
import java.util.EnumMap
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** One kind of the account's library, as far as it is loaded. */
@Immutable
data class YouTubeAccountList(
    val items: ImmutableList<YouTubeItem>,
    val continuation: String?,
    /** The next page did not come. It is only asked for again when the user wants it. */
    val hasMoreFailed: Boolean = false,
)

/** The playlists, albums and artists of the account. Each kind loads when it is first looked at. */
@HiltViewModel
class YouTubeAccountLibraryViewModel @Inject constructor(
    private val savedState: SavedStateHandle,
    private val accounts: dagger.Lazy<YouTubeAccounts>,
    private val preferences: YouTubeMusicPreferences,
) : ViewModel() {

    val kind: StateFlow<YouTubeLibraryKind> = savedState.getStateFlow(KEY_KIND, YouTubeLibraryKind.PLAYLISTS)

    /** Null until the account is known. */
    private val isSignedIn = MutableStateFlow<Boolean?>(null)
    private val lists = MutableStateFlow<Map<YouTubeLibraryKind, YouTubeLoad<YouTubeAccountList>>>(emptyMap())
    private val jobs = EnumMap<YouTubeLibraryKind, Job>(YouTubeLibraryKind::class.java)

    /** The chosen [kind]. Without an account that works it is [YouTubeProblem.SIGNED_OUT]. */
    val list: StateFlow<YouTubeLoad<YouTubeAccountList>> = combine(kind, lists, isSignedIn) { kind, lists, isSignedIn ->
        if (isSignedIn == false) {
            YouTubeLoad.Failed(YouTubeProblem.SIGNED_OUT)
        } else {
            lists[kind] ?: YouTubeLoad.Loading
        }
    }.stateIn(viewModelScope, SharingStarted.Eagerly, YouTubeLoad.Loading)

    init {
        viewModelScope.launch {
            accounts.get().account.collect { account ->
                // Nothing of the account before may stay, or arrive late.
                jobs.values.forEach { it.cancel() }
                jobs.clear()
                lists.value = emptyMap()
                isSignedIn.value = account != null && !account.isExpired
                load()
            }
        }
    }

    fun setKind(kind: YouTubeLibraryKind) {
        savedState[KEY_KIND] = kind
        load()
    }

    /** Loads the chosen kind unless it is there, and again after a failure. */
    fun load() {
        val kind = kind.value
        if (isSignedIn.value != true || jobs[kind]?.isActive == true || lists.value[kind] is YouTubeLoad.Ready) return
        jobs[kind] = viewModelScope.launch {
            show(kind, YouTubeLoad.Loading)
            val page = loadFromYouTube { preferences.whileEnabled { accounts.get().library(kind) } }
            show(
                kind,
                when (page) {
                    is YouTubeLoad.Ready -> YouTubeLoad.Ready(
                        YouTubeAccountList(page.value.items.withoutLikedSongs(), page.value.continuation)
                    )
                    is YouTubeLoad.Failed -> page
                    YouTubeLoad.Loading -> YouTubeLoad.Loading
                }
            )
        }
    }

    /** Adds the next page of the chosen kind. */
    fun loadMore() {
        val kind = kind.value
        val shown = (lists.value[kind] as? YouTubeLoad.Ready)?.value ?: return
        val continuation = shown.continuation ?: return
        if (jobs[kind]?.isActive == true) return
        jobs[kind] = viewModelScope.launch {
            show(kind, YouTubeLoad.Ready(shown.copy(hasMoreFailed = false)))
            val page = loadFromYouTube { preferences.whileEnabled { accounts.get().libraryMore(continuation) } }
            show(
                kind,
                YouTubeLoad.Ready(
                    if (page is YouTubeLoad.Ready) shown.withPage(page.value) else shown.copy(hasMoreFailed = true)
                )
            )
        }
    }

    private fun YouTubeAccountList.withPage(page: YouTubeItemPage) = YouTubeAccountList(
        items = (items + page.items).withoutLikedSongs(),
        // The same one again would lead round in circles.
        continuation = page.continuation.takeIf { it != continuation }
    )

    private fun show(kind: YouTubeLibraryKind, load: YouTubeLoad<YouTubeAccountList>) {
        lists.update { it + (kind to load) }
    }

    private companion object {
        const val KEY_KIND = "youtube_library_kind"
    }
}
