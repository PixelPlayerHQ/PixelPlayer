package com.pixel.player.desktop

import androidx.compose.ui.graphics.asSkiaBitmap
import com.pixel.player.desktop.library.Covers
import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.listDirectoryEntries
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import org.jetbrains.skia.impl.use

/** The cover of the playing song as a file, which is how the system wants it for Now Playing. */
internal class SystemCover(private val covers: Covers, private val folder: Path) {

    /** A new name for each song, because the system keeps what it read from an address. */
    suspend fun urlOf(trackId: Long): String? = withContext(Dispatchers.IO) {
        val cover = covers.load(trackId, SIZE_PX) ?: return@withContext null
        val jpeg = Image.makeFromBitmap(cover.asSkiaBitmap()).use { image ->
            image.encodeToData(EncodedImageFormat.JPEG, JPEG_QUALITY)?.use { it.bytes }
        }
        covers.release(cover)
        if (jpeg == null) return@withContext null
        Files.createDirectories(folder)
        val file = folder.resolve("$trackId.jpg")
        Files.write(file, jpeg)
        folder.listDirectoryEntries().filter { it != file }.forEach(Files::deleteIfExists)
        file.toUri().toString()
    }

    private companion object {
        const val SIZE_PX = 400
        const val JPEG_QUALITY = 90
    }
}
