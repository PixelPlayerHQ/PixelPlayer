package com.pixel.player.data.image

import android.net.Uri
import coil.ImageLoader
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import com.pixel.player.utils.AlbumArtUtils
import com.pixel.player.utils.KeyedMutex
import com.pixel.player.utils.LocalArtworkUri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Path.Companion.toPath
import java.io.File
import javax.inject.Inject

class LocalArtworkCoilFetcher(
    private val uri: Uri,
    private val options: Options
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        val songId = LocalArtworkUri.parseSongId(uri.toString()) ?: return null
        val cachedFile = withContext(Dispatchers.IO) {
            if (AlbumArtUtils.isAlbumArtResolved(options.context, songId)) {
                AlbumArtUtils.ensureAlbumArtCachedFile(options.context, songId)
            } else {
                extractCover(songId)
            }
        } ?: return null

        return SourceResult(
            source = coil.decode.ImageSource(
                file = cachedFile.absolutePath.toPath(),
                fileSystem = okio.FileSystem.SYSTEM
            ),
            mimeType = null,
            dataSource = coil.decode.DataSource.DISK
        )
    }

    /**
     * Requests for the same cover wait for each other before they take a turn, so they never hold up
     * other covers. One that is cancelled while it waits extracts nothing.
     */
    private suspend fun extractCover(songId: Long): File? = extractionLocks.withLock(songId) {
        if (AlbumArtUtils.isAlbumArtResolved(options.context, songId)) {
            AlbumArtUtils.ensureAlbumArtCachedFile(options.context, songId)
        } else {
            withContext(extractionDispatcher) {
                AlbumArtUtils.ensureAlbumArtCachedFile(options.context, songId)
            }
        }
    }

    private companion object {
        val extractionLocks = KeyedMutex<Long>()

        /**
         * Extracting a cover can decode and re-encode a full-size scan. Fast scrolling asks for
         * dozens at once, which would compete for memory and CPU with the frames being drawn.
         * With three at a time the player's own cover still gets a turn quickly.
         */
        val extractionDispatcher = Dispatchers.IO.limitedParallelism(3)
    }

    class Factory @Inject constructor() : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            return if (LocalArtworkUri.isLocalArtworkUri(data)) {
                LocalArtworkCoilFetcher(data, options)
            } else {
                null
            }
        }
    }
}
