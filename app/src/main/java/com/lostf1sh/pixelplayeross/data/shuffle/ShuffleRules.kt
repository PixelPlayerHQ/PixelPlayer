package com.lostf1sh.pixelplayeross.data.shuffle

import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import timber.log.Timber
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The shuffle rules from Playback settings, with the liked songs [favorLiked] weighs.
 * Inactive rules leave shuffling to the plain uniform Fisher-Yates.
 */
data class ShuffleRules(
    /** Liked songs come up earlier more often: a weighted shuffle. */
    val favorLiked: Boolean = false,
    /** The same artist does not play twice in a row where the queue allows it. */
    val spreadArtists: Boolean = false,
    val likedSongIds: Set<String> = emptySet(),
) {
    val isActive: Boolean get() = (favorLiked && likedSongIds.isNotEmpty()) || spreadArtists

    companion object {
        val NONE = ShuffleRules()
    }
}

/** Loads the current [ShuffleRules]; the liked songs are only read when a rule needs them. */
@Singleton
class ShuffleRulesSource @Inject constructor(
    private val userPreferencesRepository: UserPreferencesRepository,
    private val musicRepository: MusicRepository,
) {
    suspend fun load(): ShuffleRules {
        val favorLiked = userPreferencesRepository.shuffleFavorLikedFlow.first()
        val spreadArtists = userPreferencesRepository.shuffleSpreadArtistsFlow.first()
        if (!favorLiked && !spreadArtists) return ShuffleRules.NONE
        val liked = if (favorLiked) {
            try {
                musicRepository.getFavoriteSongIdsOnce()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.tag(TAG).w(error, "Liked songs unavailable; shuffling without favoring them")
                emptySet()
            }
        } else {
            emptySet()
        }
        return ShuffleRules(favorLiked = favorLiked, spreadArtists = spreadArtists, likedSongIds = liked)
    }

    private companion object {
        const val TAG = "ShuffleRules"
    }
}
