package com.pixel.player.presentation.viewmodel

import android.net.Uri
import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pixel.player.R
import com.pixel.player.data.model.Song
import com.pixel.player.data.offline.CloudDownloadExports
import com.pixel.player.data.offline.CloudExportResult
import com.pixel.player.data.offline.CloudOfflineRepository
import com.pixel.player.data.offline.DownloadLocation
import com.pixel.player.data.offline.DownloadLocations
import com.pixel.player.data.offline.DownloadMoveState
import com.pixel.player.data.offline.DownloadMover
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
import java.io.File
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import timber.log.Timber

@Immutable
data class CloudDownloadsUiState(
    val completed: ImmutableList<OfflineDownload> = persistentListOf(),
    val active: ImmutableList<OfflineDownload> = persistentListOf(),
    val failed: ImmutableList<OfflineDownload> = persistentListOf(),
    val usedBytes: Long = 0L,
    /** The queue stands still because the next track doesn't fit on the device. */
    val waitsForSpace: Boolean = false,
    /** The user has paused the queue. */
    val isPaused: Boolean = false,
    /** Some of [active] has not started. */
    val hasQueued: Boolean = false,
    /** True until the downloads are read, so the screen doesn't claim there are none. */
    val isLoading: Boolean = true
) {
    val totalCount: Int get() = completed.size + active.size + failed.size
}

/** How the Downloads screen shows where downloads are saved. */
@Immutable
data class DownloadLocationUiState(
    val options: ImmutableList<Option> = persistentListOf(),
    /** The chosen volume was taken out: new downloads wait for it. */
    val isUnavailable: Boolean = false,
    /** Finished downloads that lie elsewhere and can be moved to the chosen place. */
    val elsewhereCount: Int = 0,
    val move: DownloadMoveState = DownloadMoveState.Idle(null)
) {
    /**
     * @property volumeId null for the internal storage.
     * @property name null for the internal storage and for a volume that is not connected.
     * @property freeBytes null for a volume that is not connected.
     */
    @Immutable
    data class Option(val volumeId: String?, val name: String?, val freeBytes: Long?, val isChosen: Boolean)
}

internal fun DownloadLocation.toUiState(
    downloads: List<OfflineDownload>,
    move: DownloadMoveState,
    freeBytes: (File) -> Long
): DownloadLocationUiState {
    val target = directory
    val options = buildList {
        add(DownloadLocationUiState.Option(null, null, freeBytes(internalDirectory), isChosen = volumeId == null))
        volumes.mapTo(this) { volume ->
            DownloadLocationUiState.Option(volume.id, volume.name, freeBytes(volume.directory), volume.id == volumeId)
        }
        if (target == null) add(DownloadLocationUiState.Option(volumeId, null, null, isChosen = true))
    }
    return DownloadLocationUiState(
        options = options.toImmutableList(),
        isUnavailable = target == null,
        elsewhereCount = if (target == null) {
            0
        } else {
            downloads.count { download ->
                download.isAvailable && download.localPath?.let { File(it).parentFile != target } == true
            }
        },
        move = move
    )
}

internal fun List<OfflineDownload>.toCloudDownloadsUiState(isPaused: Boolean = false): CloudDownloadsUiState =
    CloudDownloadsUiState(
        completed = filter { it.status == OfflineDownloadStatus.COMPLETE }.toImmutableList(),
        active = filter {
            it.status == OfflineDownloadStatus.QUEUED ||
                it.status == OfflineDownloadStatus.DOWNLOADING
        }.toImmutableList(),
        failed = filter { it.status == OfflineDownloadStatus.FAILED }.toImmutableList(),
        // Waiting and failed downloads keep the part they have.
        usedBytes = sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
        waitsForSpace = !isPaused && any {
            it.status == OfflineDownloadStatus.QUEUED && it.error == OfflineDownloadError.NO_SPACE
        },
        isPaused = isPaused,
        hasQueued = any { it.status == OfflineDownloadStatus.QUEUED },
        isLoading = false
    )

@HiltViewModel
class CloudDownloadsViewModel @Inject constructor(
    private val repository: CloudOfflineRepository,
    private val musicRepository: MusicRepository,
    private val exports: CloudDownloadExports,
    private val locations: DownloadLocations,
    private val mover: DownloadMover,
    @AppScope private val appScope: CoroutineScope
) : ViewModel() {
    val exportFolder = exports.folder
    private val _feedback = Channel<CloudDownloadFeedback>(Channel.BUFFERED)

    /** Each message goes to one collector only. */
    val feedback = _feedback.receiveAsFlow()
    private val _queueingAll = MutableStateFlow(false)
    val queueingAll = _queueingAll.asStateFlow()

    val uiState: StateFlow<CloudDownloadsUiState> =
        combine(repository.observeAll(), repository.isPaused, List<OfflineDownload>::toCloudDownloadsUiState)
            .flowOn(Dispatchers.Default)
            .stateIn(
                scope = viewModelScope,
                started = SharingStarted.WhileSubscribed(5_000),
                initialValue = CloudDownloadsUiState()
            )

    val location: StateFlow<DownloadLocationUiState> = combine(
        // Only finished downloads take part: running ones change twice a second.
        repository.observeAll()
            .map { downloads -> downloads.filter { it.status == OfflineDownloadStatus.COMPLETE } }
            .distinctUntilChanged(),
        locations.location,
        mover.state
    ) { downloads, location, move ->
        // The folder itself may not exist yet, but the one it goes into does.
        location.toUiState(downloads, move) { directory -> (directory.parentFile ?: directory).usableSpace }
    }
        .flowOn(Dispatchers.IO)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = DownloadLocationUiState()
        )

    init {
        resumeDownloads()
    }

    fun pauseAll() = changeQueue { repository.pauseAll() }

    fun resumeAll() = changeQueue { repository.resumeAll() }

    fun retryAllFailed() = changeQueue { repository.retryAllFailed() }

    fun cancelQueued() = changeQueue { repository.cancelQueued() }

    fun chooseLocation(volumeId: String?) = changeQueue { repository.chooseLocation(volumeId) }

    fun moveDownloads() = mover.start()

    fun stopMoving() = mover.stop()

    private fun changeQueue(change: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                change()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                Timber.w(error, "Could not change the download queue")
                tell(R.string.download_queue_change_failed)
            }
        }
    }

    /** Starts what is left in the queue, also one that waited for free storage, if it can go on. */
    fun resumeDownloads() {
        viewModelScope.launch {
            try {
                repository.resumePendingDownloads()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep the screen usable; the next download action retries the queue.
            }
        }
    }

    fun remove(download: OfflineDownload) {
        viewModelScope.launch { repository.remove(download.sourceUri) }
    }

    fun retry(download: OfflineDownload) {
        if (download.status != OfflineDownloadStatus.FAILED) return
        viewModelScope.launch { repository.retry(download.sourceUri) }
    }

    /** The user's own request to go on; says so when there still isn't enough free storage. */
    fun retryWaiting() {
        viewModelScope.launch {
            try {
                if (repository.resumePendingDownloads()) tell(R.string.cloud_downloads_waiting_for_space)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tell(R.string.cloud_download_batch_failed)
            }
        }
    }

    fun downloadSelected(songs: List<Song>) {
        val cloudSongs = CloudOfflineRepository.downloadCandidates(songs)
        if (cloudSongs.isEmpty()) return
        viewModelScope.launch {
            try {
                queue(cloudSongs, nothingNew = R.string.cloud_download_already_queued)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tell(R.string.cloud_download_batch_failed)
            }
        }
    }

    private suspend fun queue(tracks: List<Song>, @StringRes nothingNew: Int) {
        val count = repository.enqueueAll(tracks)
        if (count == 0) {
            tell(nothingNew)
        } else {
            _feedback.trySend(CloudDownloadFeedback.Queued(count, isPaused = repository.isPaused.first()))
        }
    }

    private fun tell(@StringRes text: Int) {
        _feedback.trySend(CloudDownloadFeedback.Message(text))
    }

    fun downloadAll() {
        if (!_queueingAll.compareAndSet(expect = false, update = true)) return
        // Reading a large library takes a while; leaving the screen must not drop the request.
        appScope.launch {
            try {
                val tracks = CloudOfflineRepository.downloadCandidates(musicRepository.getAllSongsOnce())
                if (tracks.isEmpty()) {
                    tell(R.string.cloud_download_no_synced_tracks)
                } else {
                    queue(tracks, nothingNew = R.string.cloud_download_nothing_to_queue)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tell(R.string.cloud_download_batch_failed)
            } finally {
                _queueingAll.value = false
            }
        }
    }

    fun selectExportFolder(uri: Uri) = updateExportFolder { exports.selectFolder(uri) }

    fun clearExportFolder() = updateExportFolder { exports.clearFolder() }

    fun export(download: OfflineDownload) {
        viewModelScope.launch {
            val result = exports.export(download.downloadId)
            tell(
                if (result == CloudExportResult.EXPORTED) R.string.cloud_download_export_completed
                else R.string.cloud_download_export_failed
            )
        }
    }

    private fun updateExportFolder(update: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                update()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                tell(R.string.cloud_download_export_folder_failed)
            }
        }
    }
}

sealed interface CloudDownloadFeedback {
    data class Message(@param:StringRes val text: Int) : CloudDownloadFeedback

    /** [count] tracks were not downloaded or queued before. While the queue [isPaused], they wait in it. */
    data class Queued(val count: Int, val isPaused: Boolean = false) : CloudDownloadFeedback
}
