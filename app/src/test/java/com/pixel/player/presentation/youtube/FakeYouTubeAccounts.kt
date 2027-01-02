package com.pixel.player.presentation.youtube

import com.pixel.player.data.youtube.YouTubeAccount
import com.pixel.player.data.youtube.YouTubeAccounts
import com.pixel.player.data.youtube.YouTubeChannel
import com.pixel.player.data.youtube.YouTubeItemPage
import com.pixel.player.data.youtube.YouTubeLibraryKind
import com.pixel.player.data.youtube.YouTubeWebSession
import kotlinx.coroutines.flow.MutableStateFlow

/** An account whose library says what a test wants. */
internal class FakeYouTubeAccounts : YouTubeAccounts {
    override val account = MutableStateFlow<YouTubeAccount?>(null)

    /** What was asked for: the name of a kind, or a continuation. */
    val requests = mutableListOf<String>()
    var onLibrary: suspend (YouTubeLibraryKind) -> YouTubeItemPage = { YouTubeItemPage(emptyList()) }
    var onMore: suspend (String) -> YouTubeItemPage = { YouTubeItemPage(emptyList()) }

    override suspend fun library(kind: YouTubeLibraryKind): YouTubeItemPage {
        requests += kind.name
        return onLibrary(kind)
    }

    override suspend fun libraryMore(continuation: String): YouTubeItemPage {
        requests += continuation
        return onMore(continuation)
    }

    override suspend fun channelsOf(session: YouTubeWebSession): List<YouTubeChannel> = emptyList()

    override suspend fun signIn(session: YouTubeWebSession, channel: YouTubeChannel) = Unit

    override suspend fun signOut() {
        account.value = null
    }
}
