package com.pixel.player.video

import android.app.Activity
import android.content.ContentValues
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_WEAK
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.CancellationSignal
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.compose.runtime.Immutable
import com.pixel.player.R
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

@Immutable
data class VaultVideo(val file: File, val durationMs: Long, val sizeBytes: Long) {
    val uri: Uri get() = Uri.fromFile(file)
}

/**
 * Videos kept in the app's private storage, where neither the gallery nor other apps see them.
 * A video is only removed from one place once its copy in the other is complete.
 */
internal class VideoVault(private val context: Context) {
    private val folder = File(context.filesDir, FOLDER)

    suspend fun videos(): List<VaultVideo> = withContext(Dispatchers.IO) {
        folder.listFiles { file -> file.isFile && !file.name.endsWith(PARTIAL) }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { VaultVideo(it, durationOf(it), it.length()) }
    }

    /** Copies a video in. The original is still there: ask the system to delete it afterwards. */
    suspend fun copyIn(uri: Uri): File = withContext(Dispatchers.IO) {
        folder.mkdirs()
        var name = "video"
        var size = -1L
        context.contentResolver.query(
            uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null
        )?.use {
            if (it.moveToFirst()) {
                name = it.getString(0) ?: name
                size = it.getLong(1)
            }
        }
        if (size > 0 && folder.usableSpace < size + SPACE_MARGIN) throw NoSpaceException()
        val target = freeFile(File(name).name)
        val partial = File(folder, target.name + PARTIAL)
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw IOException("No stream for $uri")
            val copied = input.use { copySynced(it, partial) }
            if (size > 0 && copied != size) throw IOException("Copied $copied of $size bytes")
            if (!partial.renameTo(target)) throw IOException("Could not finish ${target.name}")
        } catch (e: Throwable) {
            partial.delete()
            throw e
        }
        target
    }

    /** Puts a video back in Movies/Pista, for the gallery and every other app. */
    suspend fun moveOut(video: VaultVideo) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val extension = video.file.extension.lowercase()
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, video.file.name)
            put(MediaStore.Video.Media.MIME_TYPE, MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, Environment.DIRECTORY_MOVIES + "/Pista")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        val collection = MediaStore.Video.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val uri = resolver.insert(collection, values) ?: throw IOException("Could not create ${video.file.name}")
        try {
            val copied = resolver.openFileDescriptor(uri, "w").use { descriptor ->
                requireNotNull(descriptor)
                FileOutputStream(descriptor.fileDescriptor).use { output ->
                    val bytes = video.file.inputStream().use { it.copyTo(output, BUFFER) }
                    output.flush()
                    descriptor.fileDescriptor.sync()
                    bytes
                }
            }
            if (copied != video.file.length()) throw IOException("Copied $copied bytes")
            resolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        VideoThumbnails.forget(video.uri)
        video.file.delete()
    }

    private fun copySynced(input: InputStream, target: File): Long = FileOutputStream(target).use { output ->
        val bytes = input.copyTo(output, BUFFER)
        output.flush()
        output.fd.sync()
        bytes
    }

    private fun freeFile(name: String): File {
        val base = name.substringBeforeLast('.', name)
        val extension = name.substringAfterLast('.', "").let { if (it.isEmpty()) "" else ".$it" }
        var file = File(folder, name)
        var number = 1
        while (file.exists()) file = File(folder, "$base (${number++})$extension")
        return file
    }

    private fun durationOf(file: File): Long {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(file.path)
            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L
        } catch (e: Exception) {
            0L
        } finally {
            runCatching { retriever.release() }
        }
    }

    class NoSpaceException : IOException()

    companion object {
        const val FOLDER = "video_vault"
        private const val PARTIAL = ".partial"
        private const val BUFFER = 1 shl 18
        private const val SPACE_MARGIN = 50L * 1024 * 1024

        fun file(context: Context, name: String): File = File(File(context.filesDir, FOLDER), File(name).name)
    }
}

/** Whether the vault is open. It closes whenever the app leaves the screen. */
internal object VaultLock {
    private val _isOpen = MutableStateFlow(false)
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    private const val ALLOWED = BIOMETRIC_WEAK or DEVICE_CREDENTIAL

    fun close() {
        _isOpen.value = false
    }

    /** False when the phone has no screen lock, without which nothing would protect the vault. */
    fun canOpen(context: Context): Boolean =
        context.getSystemService(BiometricManager::class.java)
            ?.canAuthenticate(ALLOWED) == BiometricManager.BIOMETRIC_SUCCESS

    /** Asks for the fingerprint or the phone's own lock. */
    fun open(activity: Activity) {
        BiometricPrompt.Builder(activity)
            .setTitle(activity.getString(R.string.vault_title))
            .setSubtitle(activity.getString(R.string.vault_locked_message))
            .setAllowedAuthenticators(ALLOWED)
            .build()
            .authenticate(
                CancellationSignal(),
                activity.mainExecutor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                        _isOpen.value = true
                    }
                },
            )
    }
}
