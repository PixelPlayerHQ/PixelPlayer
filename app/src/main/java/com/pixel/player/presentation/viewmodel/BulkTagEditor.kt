package com.pixel.player.presentation.viewmodel

import androidx.compose.runtime.Immutable
import androidx.work.WorkManager
import com.pixel.player.data.media.MetadataEditError
import com.pixel.player.data.media.SongTagChanges
import com.pixel.player.data.model.Song
import com.pixel.player.data.worker.BulkTagEditWorker
import com.pixel.player.di.AppScope
import com.pixel.player.di.DispatcherProvider
import dagger.Lazy
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex

/** A running bulk edit is at song number [current] of [total]. */
@Immutable
data class BulkTagEditProgress(val current: Int, val total: Int)

/** A song as it was [before] and [after] its tags were edited. */
class EditedSong(val before: Song, val after: Song)

class BulkTagEditResult(
    val edited: List<EditedSong>,
    /** A song was not edited because its MediaStore id belongs to another file now. */
    val isLibraryOutdated: Boolean
)

/**
 * Edits the tags of many songs, one bulk edit at a time in the whole app. An edit that has started
 * runs to its end, also when the screen or the window it was started from is closed:
 * [BulkTagEditWorker] keeps the process alive for it.
 */
@Singleton
class BulkTagEditor @Inject constructor(
    private val metadataEditStateHolder: MetadataEditStateHolder,
    private val workManager: Lazy<WorkManager>,
    private val dispatchers: DispatcherProvider,
    @param:AppScope private val appScope: CoroutineScope
) {
    private val oneAtATime = Mutex()
    private val _progress = MutableStateFlow<BulkTagEditProgress?>(null)

    /** Null while no edit is running. */
    val progress: StateFlow<BulkTagEditProgress?> = _progress.asStateFlow()

    /**
     * Writes [changes] to the songs [prepare] returns, which asks the user for access to their
     * files and returns null to call the edit off. [onFinished] is part of the edit. Returns false,
     * without calling either, while another edit is prepared or running.
     */
    suspend fun edit(
        changes: SongTagChanges,
        prepare: suspend () -> List<Song>?,
        onFinished: suspend (BulkTagEditResult) -> Unit
    ): Boolean {
        if (!oneAtATime.tryLock()) return false
        var hasStarted = false
        try {
            val songs = prepare() ?: return true
            hasStarted = true
            appScope.async(dispatchers.main) {
                try {
                    // The worker ends when there is no progress, so this has to come first.
                    _progress.value = BulkTagEditProgress(current = 1, total = songs.size)
                    BulkTagEditWorker.start(workManager.get())
                    onFinished(editAll(songs, changes))
                } finally {
                    _progress.value = null
                    oneAtATime.unlock()
                }
            }.await()
        } finally {
            if (!hasStarted) oneAtATime.unlock()
        }
        return true
    }

    private suspend fun editAll(songs: List<Song>, changes: SongTagChanges): BulkTagEditResult {
        val edited = ArrayList<EditedSong>(songs.size)
        var isLibraryOutdated = false
        songs.forEachIndexed { index, song ->
            _progress.value = BulkTagEditProgress(current = index + 1, total = songs.size)
            val result = metadataEditStateHolder.saveMetadata(song, changes)
            val editedSong = result.updatedSong
            if (result.success && editedSong != null) {
                edited += EditedSong(before = song, after = editedSong)
            } else if (result.error == MetadataEditError.LIBRARY_OUTDATED) {
                isLibraryOutdated = true
            }
        }
        return BulkTagEditResult(edited, isLibraryOutdated)
    }
}
