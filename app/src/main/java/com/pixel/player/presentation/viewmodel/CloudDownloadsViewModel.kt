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
import com.pixel.player.data.offline.OfflineDownload
import com.pixel.player.data.offline.OfflineDownloadError
import com.pixel.player.data.offline.OfflineDownloadStatus
import com.pixel.player.data.repository.MusicRepository
import com.pixel.player.di.AppScope
import dagger.hilt.android.lifecycle.HiltViewModel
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
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@Immutable
data class CloudDownloadsUiState(
    val completed: ImmutableList<OfflineDownload> = persistentListOf(),
    val active: ImmutableList<OfflineDownload> = persistentListOf(),
    val failed: ImmutableList<OfflineDownload> = persistentListOf(),
    val usedBytes: Long = 0L,
    /** The queue stands still because the next track doesn't fit on the device. */
    val waitsForSpace: Boolean = false,
    /** True until the downloads are read, so the screen doesn't claim there are none. */
    val isLoading: Boolean = true
) {
    val totalCount: Int get() = completed.size + active.size + failed.size
}

internal fun List<OfflineDownload>.toCloudDownloadsUiState(): CloudDownloadsUiState =
    CloudDownloadsUiState(
        completed = filter { it.status == OfflineDownloadStatus.COMPLETE }.toImmutableList(),
        active = filter {
            it.status == OfflineDownloadStatus.QUEUED ||
                it.status == OfflineDownloadStatus.DOWNLOADING
        }.toImmutableList(),
        failed = filter { it.status == OfflineDownloadStatus.FAILED }.toImmutableList(),
        // Waiting and failed downloads keep the part they have.
        usedBytes = sumOf { it.bytesDownloaded.coerceAtLeast(0L) },
        waitsForSpace = any {
            it.status == OfflineDownloadStatus.QUEUED && it.error == OfflineDownloadError.NO_SPACE
        },
        isLoading = false
    )

@HiltViewModel
class CloudDownloadsViewModel @Inject constructor(
    private val repository: CloudOfflineRepository,
    private val musicRepository: MusicRepository,
    private val exports: CloudDownloadExports,
    @AppScope private val appScope: CoroutineScope
) : ViewModel() {
    val exportFolder = exports.folder
    private val _feedback = Channel<CloudDownloadFeedback>(Channel.BUFFERED)

    /** Each message goes to one collector only. */
    val feedback = _feedback.receiveAsFlow()
    private val _queueingAll = MutableStateFlow(false)
    val queueingAll = _queueingAll.asStateFlow()

    val uiState: StateFlow<CloudDownloadsUiState> = repository.observeAll()
        .map(List<OfflineDownload>::toCloudDownloadsUiState)
        .flowOn(Dispatchers.Default)
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = CloudDownloadsUiState()
        )

    init {
        resumeDownloads()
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
        if (count == 0) tell(nothingNew) else _feedback.trySend(CloudDownloadFeedback.Queued(count))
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

    /** [count] tracks were not downloaded or queued before. */
    data class Queued(val count: Int) : CloudDownloadFeedback
}
