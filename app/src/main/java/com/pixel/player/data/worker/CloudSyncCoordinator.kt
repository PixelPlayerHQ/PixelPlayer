package com.pixel.player.data.worker

import androidx.work.WorkManager
import com.pixel.player.data.jellyfin.JellyfinRepository
import com.pixel.player.data.navidrome.NavidromeAccounts
import com.pixel.player.data.navidrome.NavidromeRepository
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

@Singleton
class CloudSyncCoordinator @Inject constructor(
    private val navidromeAccounts: NavidromeAccounts,
    private val jellyfinRepository: JellyfinRepository,
    private val workManager: WorkManager
) {
    val needsActiveCloudSync: Boolean
        get() = navidromeAccounts.enabledRepositories.value.any(::needsServerSync)

    private fun needsServerSync(repository: NavidromeRepository): Boolean =
        repository.isLoggedIn && repository.isFullSyncDue

    suspend fun syncUnifiedCloudLibraries() {
        syncNavidromeData()
        syncJellyfinCache()
    }

    /**
     * For every switched-on account: refreshes its part of the unified library from its cached
     * songs when they changed, and queues its unique sync job when a server sync is due. The server
     * sync never runs here: the job is the one entry point, so a local scan can't start a second
     * sync next to it.
     */
    private suspend fun syncNavidromeData() {
        hideSwitchedOffAccounts()
        navidromeAccounts.enabledRepositories.value.forEach { repository ->
            try {
                repository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Timber.tag(TAG).e(error, "Failed to update the unified library from cached Navidrome songs")
            }

            if (needsServerSync(repository)) {
                Timber.tag(TAG).i("Navidrome server sync due; queueing the sync job")
                NavidromeSyncWorker.enqueueAllSync(workManager, repository.accountId)
            } else {
                // The job syncs stars after its rebuild; between jobs, push queued likes and pull stars.
                repository.syncFavorites()
                    .onFailure { Timber.tag(TAG).w(it, "Navidrome favourite sync failed") }
            }
        }
    }

    /** Finishes switching off or removing an account when the process ended in the middle of it. */
    private suspend fun hideSwitchedOffAccounts() {
        navidromeAccounts.repositories.value.filterNot { it.isLoggedIn }.forEach { repository ->
            try {
                navidromeAccounts.hideIfSwitchedOff(repository.accountId)
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                Timber.tag(TAG).e(error, "Failed to hide the songs of a switched-off account")
            }
        }
    }

    private suspend fun syncJellyfinCache() {
        try {
            jellyfinRepository.finishInterruptedRemoval()
            if (!jellyfinRepository.isLoggedIn) return
            jellyfinRepository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
            jellyfinRepository.syncFavorites()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Timber.tag(TAG).e(error, "Failed to sync Jellyfin cached data")
        }
    }

    private companion object {
        private const val TAG = "CloudSyncCoordinator"
    }
}
