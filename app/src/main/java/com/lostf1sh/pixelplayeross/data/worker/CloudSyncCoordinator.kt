package com.lostf1sh.pixelplayeross.data.worker

import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.data.jellyfin.JellyfinRepository
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeAccounts
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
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
        repository.isLoggedIn &&
            System.currentTimeMillis() - repository.lastFullSyncTime >= NavidromeRepository.SYNC_THRESHOLD_MS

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
        navidromeAccounts.awaitDataReady()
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

    private suspend fun syncJellyfinCache() {
        if (!jellyfinRepository.isLoggedIn) return

        try {
            jellyfinRepository.syncUnifiedLibrarySongsFromJellyfinIfChanged()
            jellyfinRepository.syncFavorites()
        } catch (error: Exception) {
            Timber.tag(TAG).e(error, "Failed to sync Jellyfin cached data")
        }
    }

    private companion object {
        private const val TAG = "CloudSyncCoordinator"
    }
}
