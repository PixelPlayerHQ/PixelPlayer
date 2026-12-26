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
data class VideoFolder(val id: Long, val name: String, val videos: List<VideoItem>)

@Immutable
data class VideoLibraryUiState(
    /** Newest first. */
    val videos: List<VideoItem>,
    val folders: List<VideoFolder>,
)

/** The videos Android has indexed on the device. */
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
            _uiState.value = withContext(Dispatchers.IO) {
                val videos = try {
                    queryVideos(context)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Timber.e(e, "Could not read the videos on the device")
                    emptyList()
                }
                VideoLibraryUiState(
                    videos = videos,
                    folders = videos.groupBy { it.folderId }
                        .map { (id, items) -> VideoFolder(id, items.first().folderName, items) }
                        .sortedBy { it.name.lowercase() },
                )
            }
        }
    }

    fun clearHistory() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { VideoPositions(context).clearHistory() }
            refresh()
        }
    }
}

internal fun queryVideos(context: Context): List<VideoItem> {
    val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
    val projection = arrayOf(
        MediaStore.Video.Media._ID,
        MediaStore.Video.Media.DISPLAY_NAME,
        MediaStore.Video.Media.DURATION,
        MediaStore.Video.Media.SIZE,
        MediaStore.Video.Media.BUCKET_ID,
        MediaStore.Video.Media.BUCKET_DISPLAY_NAME,
        MediaStore.Video.Media.DATE_ADDED,
        MediaStore.Video.Media.WIDTH,
        MediaStore.Video.Media.HEIGHT,
        MediaStore.Video.Media.ORIENTATION,
    )
    val positions = VideoPositions(context)
    val videos = mutableListOf<VideoItem>()
    context.contentResolver.query(
        collection,
        projection,
        null,
        null,
        "${MediaStore.Video.Media.DATE_ADDED} DESC, ${MediaStore.Video.Media._ID} DESC",
    )?.use { cursor ->
        while (cursor.moveToNext()) {
            val videoId = cursor.getLong(0)
            val uri = ContentUris.withAppendedId(collection, videoId)
            val key = uri.toString()
            val isTurned = cursor.getInt(9) % 180 != 0
            val width = cursor.getInt(7)
            val height = cursor.getInt(8)
            videos += VideoItem(
                id = videoId,
                uri = uri,
                title = cursor.getString(1).orEmpty(),
                durationMs = cursor.getLong(2),
                sizeBytes = cursor.getLong(3),
                folderId = cursor.getLong(4),
                folderName = cursor.getString(5) ?: "/",
                isPortrait = if (isTurned) width > height else height > width,
                addedAtMs = cursor.getLong(6) * 1000L,
                resumePositionMs = positions.get(key),
                openedAtMs = positions.openedAt(key),
                isFinished = positions.isFinished(key),
            )
        }
    }
    return videos
}
