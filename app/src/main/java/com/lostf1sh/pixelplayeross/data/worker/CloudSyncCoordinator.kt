package com.lostf1sh.pixelplayeross.data.worker

import androidx.work.WorkManager
import com.lostf1sh.pixelplayeross.data.jellyfin.JellyfinRepository
import com.lostf1sh.pixelplayeross.data.navidrome.NavidromeRepository
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton
import timber.log.Timber

@Singleton
class CloudSyncCoordinator @Inject constructor(
    private val navidromeRepository: NavidromeRepository,
    private val jellyfinRepository: JellyfinRepository,
    private val workManager: WorkManager
) {
    val needsActiveCloudSync: Boolean
        get() = navidromeRepository.isLoggedIn &&
            (System.currentTimeMillis() - navidromeRepository.lastFullSyncTime >= NavidromeRepository.SYNC_THRESHOLD_MS)

    suspend fun syncUnifiedCloudLibraries() {
        syncNavidromeData()
        syncJellyfinCache()
    }

    /**
     * Refreshes the unified library from the cached Navidrome songs when they changed, and queues
     * the unique Navidrome sync job when a server sync is due. The server sync never runs here: the
     * job is the one entry point, so a local scan can't start a second sync next to it.
     */
    private suspend fun syncNavidromeData() {
        if (!navidromeRepository.isLoggedIn) return

        try {
            navidromeRepository.syncUnifiedLibrarySongsFromNavidromeIfChanged()
        } catch (error: Exception) {
            if (error is CancellationException) throw error
            Timber.tag(TAG).e(error, "Failed to update the unified library from cached Navidrome songs")
        }

        if (needsActiveCloudSync) {
            Timber.tag(TAG).i("Navidrome server sync due; queueing the sync job")
            NavidromeSyncWorker.enqueueAllSync(workManager)
        } else {
            // The job syncs stars after its rebuild; between jobs, push queued likes and pull stars.
            navidromeRepository.syncFavorites()
                .onFailure { Timber.tag(TAG).w(it, "Navidrome favourite sync failed") }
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
