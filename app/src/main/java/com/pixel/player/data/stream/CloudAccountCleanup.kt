package com.pixel.player.data.stream

import com.pixel.player.data.model.without
import com.pixel.player.data.navidrome.NavidromeSongUri
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.preferences.UserPreferencesRepository
import dagger.Lazy
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import timber.log.Timber

/** A server account, as far as the URIs of its songs tell. */
sealed interface CloudAccountRef {
    /** Whether [songUri] is a song of this account. */
    fun owns(songUri: String): Boolean

    /** The one Jellyfin account; its song URIs name no account. */
    data object Jellyfin : CloudAccountRef {
        override fun owns(songUri: String): Boolean = songUri.startsWith("jellyfin://")
    }

    /** @property ownsLegacyUris Whether `navidrome://<songId>` URIs, which name no account, are this account's. */
    data class Navidrome(val accountId: String, val ownsLegacyUris: Boolean) : CloudAccountRef {
        override fun owns(songUri: String): Boolean {
            val song = NavidromeSongUri.parse(songUri) ?: return false
            return if (song.accountId == null) ownsLegacyUris else song.accountId == accountId
        }
    }
}

/**
 * Clears what a server account leaves behind outside its own tables: downloads, waiting downloads
 * and queue entries. Called by the account's repository once the account's songs are out of the
 * library, while it still holds back a new sign-in, whose songs may have the same URIs.
 */
@Singleton
class CloudAccountCleanup @Inject constructor(
    private val offlineRepository: Lazy<CloudOfflineRepository>,
    private val userPreferencesRepository: UserPreferencesRepository
) {
    private val _removals = MutableSharedFlow<Unit>()

    /** Songs of a server account left the library; for the mixes, which hold songs in memory. */
    val removals: SharedFlow<Unit> = _removals.asSharedFlow()

    /**
     * Takes an account's songs out of the playing queue and returns once they are out. Set by the
     * playback service while it runs.
     */
    @Volatile
    var playingQueueCleaner: (suspend (CloudAccountRef) -> Unit)? = null

    /**
     * Deletes the downloads and queue entries of the removed [account]. When it returns, nothing
     * that is still running can touch the songs of a new sign-in to the same account.
     *
     * Every step runs even if another one fails; the first failure is thrown afterwards. The
     * caller must then keep the account's removal open, and running this again finishes it.
     */
    suspend fun onAccountRemoved(account: CloudAccountRef) {
        _removals.emit(Unit)
        val failures = listOfNotNull(
            failureOf("playing queue") { playingQueueCleaner?.invoke(account) },
            failureOf("saved queue") {
                userPreferencesRepository.updatePlaybackQueueSnapshot { it.without(account::owns) }
            },
            // Again, for a playback service that started meanwhile and read the saved queue before.
            failureOf("restored queue") { playingQueueCleaner?.invoke(account) },
            failureOf("downloads") { offlineRepository.get().removeAll(account::owns) }
        )
        failures.firstOrNull()?.let { throw it }
    }

    /** The songs of a switched-off account are out of the library; its downloads and queue stay. */
    suspend fun onAccountSwitchedOff() {
        _removals.emit(Unit)
    }

    private suspend fun failureOf(name: String, step: suspend () -> Unit): Exception? =
        try {
            step()
            null
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Timber.e(error, "Could not clear the %s of a removed server account", name)
            error
        }
}
