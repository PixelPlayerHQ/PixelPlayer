package com.pixel.player.video

import android.content.ContentUris
import android.content.Context
import android.provider.MediaStore
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber

@Immutable
data class VideoFolder(val id: Long, val name: String)

@Immutable
data class VideoLibraryUiState(
    val videos: ImmutableList<VideoItem>,
    val folders: ImmutableList<VideoFolder>,
)

/** The videos Android has indexed on the device, newest first. */
@HiltViewModel
class VideoLibraryViewModel @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : ViewModel() {

    private val _uiState = MutableStateFlow<VideoLibraryUiState?>(null)

    /** Null until the first load ends. */
    val uiState: StateFlow<VideoLibraryUiState?> = _uiState.asStateFlow()

    private var loadJob: Job? = null

    fun refresh() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val videos = try {
                withContext(Dispatchers.IO) { queryVideos() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Timber.e(e, "Could not read the videos on the device")
                emptyList()
            }
            _uiState.value = VideoLibraryUiState(
                videos = videos.toImmutableList(),
                folders = videos.map { VideoFolder(it.folderId, it.folderName) }
                    .distinctBy { it.id }
                    .sortedBy { it.name.lowercase() }
                    .toImmutableList(),
            )
        }
    }

    private fun queryVideos(): List<VideoItem> {
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Video.Media._ID,
            MediaStore.Video.Media.DISPLAY_NAME,
            MediaStore.Video.Media.DURATION,
            MediaStore.Video.Media.SIZE,
            MediaStore.Video.Media.BUCKET_ID,
            MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        )
        val positions = VideoPositions(context)
        val videos = mutableListOf<VideoItem>()
        context.contentResolver.query(
            collection,
            projection,
            null,
            null,
            "${MediaStore.Video.Media.DATE_ADDED} DESC",
        )?.use { cursor ->
            val id = cursor.getColumnIndexOrThrow(MediaStore.Video.Media._ID)
            val name = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DISPLAY_NAME)
            val duration = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.DURATION)
            val size = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.SIZE)
            val folderId = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_ID)
            val folderName = cursor.getColumnIndexOrThrow(MediaStore.Video.Media.BUCKET_DISPLAY_NAME)
            while (cursor.moveToNext()) {
                val videoId = cursor.getLong(id)
                val uri = ContentUris.withAppendedId(collection, videoId)
                videos += VideoItem(
                    id = videoId,
                    uri = uri,
                    title = cursor.getString(name).orEmpty().substringBeforeLast('.'),
                    durationMs = cursor.getLong(duration),
                    sizeBytes = cursor.getLong(size),
                    folderId = cursor.getLong(folderId),
                    folderName = cursor.getString(folderName) ?: "/",
                    resumePositionMs = positions.get(uri.toString()),
                )
            }
        }
        return videos
    }
}
