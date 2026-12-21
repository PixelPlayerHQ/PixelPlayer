package com.lostf1sh.pixelplayeross.data.jellyfin

import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf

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
