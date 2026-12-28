package com.pixel.player.data.offline

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Environment
import android.os.storage.StorageManager
import androidx.core.content.ContextCompat
import com.pixel.player.data.preferences.DownloadPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart

/** A connected memory card or USB drive; [directory] is the app's own download folder on it. */
data class DownloadVolume(val id: String, val name: String, val directory: File)

/** The places that downloads can be read from at the moment. All of them lie directly in one of [directories]. */
data class DownloadDirectories(val directories: List<File>) {
    /** The download saved as [path], also when it lies in another of the places by now. */
    fun find(path: String): File? {
        val file = File(path)
        return (sequenceOf(file) + directories.asSequence().map { File(it, file.name) })
            .firstOrNull { it.isFile && it.length() > 0L }
    }

    /** Whether [path] lies on a volume that is not connected. Nothing is known about the file then. */
    fun isOnMissingVolume(path: String): Boolean = File(path).parentFile !in directories
}

/** @property directory where new downloads go, null while the chosen volume is not connected. */
data class DownloadLocation(
    val internalDirectory: File,
    val volumes: List<DownloadVolume>,
    val volumeId: String?
) {
    val directory: File?
        get() = if (volumeId == null) internalDirectory else volumes.firstOrNull { it.id == volumeId }?.directory
}

/**
 * Where downloads are saved: in the app's internal storage or, if the user chose so, in the app's
 * own folder on a removable volume, which needs no permission. The path of a volume holds its id,
 * so a card that was taken out has the same paths again when it returns.
 */
@Singleton
class DownloadLocations internal constructor(
    private val internalDirectory: () -> File,
    private val connectedVolumes: () -> List<DownloadVolume>,
    private val chosenVolumeId: Flow<String?>,
    volumeChanges: Flow<Unit>
) {
    @Inject
    constructor(@ApplicationContext context: Context, preferences: DownloadPreferencesRepository) : this(
        internalDirectory = { File(context.filesDir, DIRECTORY_NAME) },
        connectedVolumes = { findVolumes(context) },
        chosenVolumeId = preferences.volumeId,
        volumeChanges = volumeChanges(context)
    )

    private val volumes: Flow<List<DownloadVolume>> = volumeChanges
        .onStart { emit(Unit) }
        .map { connectedVolumes() }
        .distinctUntilChanged()
        .flowOn(Dispatchers.IO)

    /** Follows the user's choice and the volumes that come and go. */
    val location: Flow<DownloadLocation> = combine(volumes, chosenVolumeId) { volumes, volumeId ->
        DownloadLocation(internalDirectory(), volumes, volumeId)
    }.distinctUntilChanged()

    /** Follows the volumes that come and go. */
    val connected: Flow<DownloadDirectories> = volumes.map(::directoriesWith).distinctUntilChanged()

    fun connectedNow(): DownloadDirectories = directoriesWith(connectedVolumes())

    /** Where new downloads go, null while the chosen volume is not connected. */
    suspend fun target(): File? {
        val volumeId = chosenVolumeId.first()
        val volumes = if (volumeId == null) emptyList() else connectedVolumes()
        return DownloadLocation(internalDirectory(), volumes, volumeId).directory
            ?.takeIf { it.isDirectory || it.mkdirs() }
    }

    private fun directoriesWith(volumes: List<DownloadVolume>) =
        DownloadDirectories(listOf(internalDirectory()) + volumes.map(DownloadVolume::directory))

    private companion object {
        const val DIRECTORY_NAME = "cloud_downloads"

        fun findVolumes(context: Context): List<DownloadVolume> {
            val storageManager = context.getSystemService(StorageManager::class.java)
            // An entry is null while its volume is not available.
            return context.getExternalFilesDirs(null).filterNotNull().mapNotNull { filesDir ->
                val volume = storageManager.getStorageVolume(filesDir) ?: return@mapNotNull null
                if (!volume.isRemovable || volume.state != Environment.MEDIA_MOUNTED) return@mapNotNull null
                val id = volume.uuid ?: return@mapNotNull null
                DownloadVolume(id, volume.getDescription(context), File(filesDir, DIRECTORY_NAME))
            }
        }

        fun volumeChanges(context: Context): Flow<Unit> = callbackFlow {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) {
                    trySend(Unit)
                }
            }
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_MEDIA_MOUNTED)
                addAction(Intent.ACTION_MEDIA_EJECT)
                addAction(Intent.ACTION_MEDIA_UNMOUNTED)
                addAction(Intent.ACTION_MEDIA_REMOVED)
                addAction(Intent.ACTION_MEDIA_BAD_REMOVAL)
                addDataScheme("file")
            }
            ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
            // One that changed before the receiver was there.
            trySend(Unit)
            awaitClose { context.unregisterReceiver(receiver) }
        }.conflate()
    }
}
