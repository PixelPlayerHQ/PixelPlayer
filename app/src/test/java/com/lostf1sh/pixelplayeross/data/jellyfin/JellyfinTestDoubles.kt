package com.lostf1sh.pixelplayeross.data.jellyfin

import com.lostf1sh.pixelplayeross.data.jellyfin.playlist.JellyfinPlaylistWriteBack
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf

/** A playlist write-back with nothing queued, which allows every change. */
internal fun idleJellyfinPlaylistWriteBack(): JellyfinPlaylistWriteBack = mockk(relaxed = true) {
    every { hasPendingChanges(any()) } returns false
    every { pendingDeletes() } returns emptySet()
    coEvery { enqueueDelete(any()) } returns true
    coEvery { flush() } returns JellyfinPlaylistWriteBack.FlushResult.DONE
}

/** An artist credit store that has recorded nothing. */
internal fun emptyJellyfinArtistCredits(): JellyfinArtistCreditsStore = mockk(relaxed = true) {
    every { read() } returns emptyMap()
}

/** Stubs the artist parsing settings with the app's defaults. */
internal fun UserPreferencesRepository.stubDefaultArtistParsing() {
    every { artistDelimitersFlow } returns flowOf(UserPreferencesRepository.DEFAULT_ARTIST_DELIMITERS)
    every { artistWordDelimitersFlow } returns flowOf(UserPreferencesRepository.DEFAULT_ARTIST_WORD_DELIMITERS)
    every { extractArtistsFromTitleFlow } returns flowOf(false)
}
